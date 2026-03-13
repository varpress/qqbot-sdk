package qqbot.sdk.image_server;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * 本地图床服务器。提供图片存储与 HTTP 访问，供 QQ 拉取图片/文件，支持过期清理。
 */
public class ImageServer {
    private static HttpServer serverInstance;
    private static ImageServerConfig currentConfig = new ImageServerConfig();
    private static final Map<String, StoredImage> imageIndex = new HashMap<>();
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final SecureRandom RND = new SecureRandom();
    private static final Pattern IMAGE_PATH_PATTERN = Pattern.compile("^/images/([a-f0-9]{32})\\.(\\w+)$");

    private static class StoredImage {
        String id;
        String filename;
        String mimeType;
        long createdAt;
        int ttl;
    }

    private static String generateImageId() {
        byte[] b = new byte[16];
        RND.nextBytes(b);
        StringBuilder sb = new StringBuilder(32);
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    private static boolean isPathSafe(String requestPath, String baseDir) {
        Path base = Paths.get(baseDir).normalize().toAbsolutePath();
        Path resolved = base.resolve(requestPath).normalize().toAbsolutePath();
        return resolved.startsWith(base);
    }

    private static String getMimeType(String ext) {
        switch (ext.toLowerCase()) {
            case "png":
                return "image/png";
            case "jpg":
            case "jpeg":
                return "image/jpeg";
            case "gif":
                return "image/gif";
            case "webp":
                return "image/webp";
            default:
                return "application/octet-stream";
        }
    }

    private static String getExtFromMime(String mimeType) {
        switch (mimeType) {
            case "image/png":
                return "png";
            case "image/jpeg":
                return "jpg";
            case "image/gif":
                return "gif";
            case "image/webp":
                return "webp";
            default:
                return null;
        }
    }

    private static void loadImageIndex() {
        Path indexPath = Paths.get(currentConfig.getStorageDir(), ".index.json");
        imageIndex.clear();
        try {
            if (Files.exists(indexPath)) {
                String data = new String(Files.readAllBytes(indexPath));
                @SuppressWarnings("unchecked")
                Map<String, Map<String, Object>> raw = MAPPER.readValue(data, Map.class);
                for (Map.Entry<String, Map<String, Object>> e : raw.entrySet()) {
                    StoredImage si = new StoredImage();
                    si.id = e.getKey();
                    si.filename = (String) e.getValue().get("filename");
                    si.mimeType = (String) e.getValue().get("mimeType");
                    si.createdAt = ((Number) e.getValue().get("createdAt")).longValue();
                    si.ttl = ((Number) e.getValue().get("ttl")).intValue();
                    imageIndex.put(si.id, si);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static void saveImageIndex() {
        Path indexPath = Paths.get(currentConfig.getStorageDir(), ".index.json");
        try {
            Map<String, Map<String, Object>> raw = new HashMap<>();
            for (Map.Entry<String, StoredImage> e : imageIndex.entrySet()) {
                StoredImage si = e.getValue();
                Map<String, Object> m = new HashMap<>();
                m.put("filename", si.filename);
                m.put("mimeType", si.mimeType);
                m.put("createdAt", si.createdAt);
                m.put("ttl", si.ttl);
                raw.put(e.getKey(), m);
            }
            Files.createDirectories(indexPath.getParent());
            Files.write(indexPath, MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(raw).getBytes());
        } catch (Exception ignored) {
        }
    }

    private static void cleanupExpiredImages() {
        long now = System.currentTimeMillis();
        List<String> expired = new ArrayList<>();
        for (Map.Entry<String, StoredImage> e : imageIndex.entrySet()) {
            StoredImage si = e.getValue();
            if (si.ttl > 0 && now - si.createdAt > si.ttl * 1000L) expired.add(e.getKey());
        }
        for (String id : expired) {
            StoredImage si = imageIndex.remove(id);
            if (si != null) {
                try {
                    Files.deleteIfExists(Paths.get(currentConfig.getStorageDir(), si.filename));
                } catch (IOException ignored) {
                }
            }
        }
    }

    /**
     * 启动图床服务器
     */
    public static String startImageServer(ImageServerConfig config) throws IOException {
        if (serverInstance != null) {
            return currentConfig.getBaseUrl().isEmpty() ? "http://localhost:" + currentConfig.getPort() : currentConfig.getBaseUrl();
        }
        if (config != null) {
            if (config.getPort() > 0) currentConfig.setPort(config.getPort());
            if (config.getStorageDir() != null) currentConfig.setStorageDir(config.getStorageDir());
            if (config.getBaseUrl() != null) currentConfig.setBaseUrl(config.getBaseUrl());
            if (config.getTtlSeconds() >= 0) currentConfig.setTtlSeconds(config.getTtlSeconds());
            if (config.getAllowedFormats() != null) currentConfig.setAllowedFormats(config.getAllowedFormats());
        }
        Files.createDirectories(Paths.get(currentConfig.getStorageDir()));
        loadImageIndex();

        serverInstance = HttpServer.create(new InetSocketAddress(currentConfig.getPort()), 0);
        serverInstance.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        serverInstance.createContext("/", exchange -> {
            exchange.getResponseHeaders().add("Access-Control-Allow-Origin", "*");
            exchange.getResponseHeaders().add("Access-Control-Allow-Methods", "GET, OPTIONS");
            if ("OPTIONS".equals(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            if (!"GET".equals(exchange.getRequestMethod())) {
                send(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }
            String path = exchange.getRequestURI().getPath();
            var m = IMAGE_PATH_PATTERN.matcher(path);
            if (!m.find()) {
                send(exchange, 404, "text/plain", "Not Found");
                return;
            }
            String imageId = m.group(1);
            StoredImage image = imageIndex.get(imageId);
            if (image == null) {
                send(exchange, 404, "text/plain", "Image Not Found");
                return;
            }
            if (image.ttl > 0 && System.currentTimeMillis() - image.createdAt > image.ttl * 1000L) {
                send(exchange, 410, "text/plain", "Image Expired");
                return;
            }
            Path filePath = Paths.get(currentConfig.getStorageDir(), image.filename);
            if (!isPathSafe(image.filename, currentConfig.getStorageDir()) || !Files.exists(filePath)) {
                send(exchange, 404, "text/plain", "File Not Found");
                return;
            }
            byte[] data = Files.readAllBytes(filePath);
            String cacheControl = image.ttl > 0 ? "max-age=" + image.ttl : "max-age=31536000";
            exchange.getResponseHeaders().set("Content-Type", image.mimeType);
            exchange.getResponseHeaders().set("Content-Length", String.valueOf(data.length));
            exchange.getResponseHeaders().set("Cache-Control", cacheControl);
            exchange.sendResponseHeaders(200, data.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(data);
            }
        });
        serverInstance.start();
        String baseUrl = currentConfig.getBaseUrl().isEmpty() ? "http://localhost:" + currentConfig.getPort() : currentConfig.getBaseUrl();
        Executors.newSingleThreadScheduledExecutor().scheduleAtFixedRate(ImageServer::cleanupExpiredImages, 60, 60, java.util.concurrent.TimeUnit.SECONDS);
        return baseUrl;
    }

    private static void send(HttpExchange exchange, int code, String contentType, String body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        byte[] b = body.getBytes();
        exchange.sendResponseHeaders(code, b.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(b);
        }
    }

    /**
     * 停止图床服务器
     */
    public static void stopImageServer() {
        if (serverInstance != null) {
            serverInstance.stop(0);
            serverInstance = null;
            saveImageIndex();
        }
    }

    /**
     * 保存图片并返回访问 URL
     */
    public static String saveImage(byte[] imageData, String mimeType, Integer ttlSeconds) {
        if (mimeType == null) mimeType = "image/png";
        String imageId = generateImageId();
        String ext = getExtFromMime(mimeType);
        if (ext == null) ext = "png";
        String filename = imageId + "." + ext;
        int ttl = ttlSeconds != null ? ttlSeconds : currentConfig.getTtlSeconds();
        try {
            Files.createDirectories(Paths.get(currentConfig.getStorageDir()));
            Files.write(Paths.get(currentConfig.getStorageDir(), filename), imageData);
            StoredImage si = new StoredImage();
            si.id = imageId;
            si.filename = filename;
            si.mimeType = mimeType;
            si.createdAt = System.currentTimeMillis();
            si.ttl = ttl;
            imageIndex.put(imageId, si);
            saveImageIndex();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        String baseUrl = currentConfig.getBaseUrl().isEmpty() ? "http://localhost:" + currentConfig.getPort() : currentConfig.getBaseUrl();
        return baseUrl + "/images/" + imageId + "." + ext;
    }

    /**
     * 从 Base64 或 data URL 保存
     */
    public static String saveImage(String imageData, String mimeType, Integer ttlSeconds) {
        byte[] bytes;
        if (imageData != null && imageData.startsWith("data:")) {
            int comma = imageData.indexOf(',');
            if (comma > 0) {
                mimeType = imageData.substring(5, imageData.indexOf(';'));
                imageData = imageData.substring(comma + 1);
            }
            bytes = Base64.getDecoder().decode(imageData);
        } else {
            bytes = Base64.getDecoder().decode(imageData);
        }
        return saveImage(bytes, mimeType, ttlSeconds);
    }

    /**
     * 从本地路径保存图片
     */
    public static String saveImageFromPath(String filePath, Integer ttlSeconds) {
        try {
            Path p = Paths.get(filePath);
            if (!Files.exists(p)) return null;
            byte[] buffer = Files.readAllBytes(p);
            String ext = filePath.contains(".") ? filePath.substring(filePath.lastIndexOf('.') + 1).toLowerCase() : "";
            String mime = getMimeType(ext);
            if (!mime.startsWith("image/")) return null;
            return saveImage(buffer, mime, ttlSeconds);
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean isImageServerRunning() {
        return serverInstance != null;
    }

    /**
     * 下载远程文件到本地
     */
    public static String downloadFile(String url, String destDir, String originalFilename) {
        try {
            java.net.http.HttpClient client = java.net.http.HttpClient.newHttpClient();
            java.net.http.HttpRequest req = java.net.http.HttpRequest.newBuilder().uri(URI.create(url)).GET().build();
            java.net.http.HttpResponse<byte[]> res = client.send(req, java.net.http.HttpResponse.BodyHandlers.ofByteArray());
            if (res.statusCode() != 200) return null;
            Files.createDirectories(Paths.get(destDir));
            String finalFilename = originalFilename != null ? originalFilename.replaceAll("\\.[^.]+$", "") + "_" + System.currentTimeMillis() + (originalFilename.contains(".") ? originalFilename.substring(originalFilename.lastIndexOf('.')) : "") : generateImageId() + ".bin";
            Path out = Paths.get(destDir, finalFilename);
            Files.write(out, res.body());
            return out.toString();
        } catch (Exception e) {
            return null;
        }
    }

    public static ImageServerConfig getImageServerConfig() {
        ImageServerConfig c = new ImageServerConfig();
        c.setPort(currentConfig.getPort());
        c.setStorageDir(currentConfig.getStorageDir());
        c.setBaseUrl(currentConfig.getBaseUrl());
        c.setTtlSeconds(currentConfig.getTtlSeconds());
        c.setAllowedFormats(new ArrayList<>(currentConfig.getAllowedFormats()));
        return c;
    }
}
