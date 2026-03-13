package qqbot.sdk.utils;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.UUID;

/**
 * 简单的 HTTP 文件下载工具：从给定 URL 下载到本地目录，返回本地路径。
 * <p>
 * 主要用于 Gateway 入站消息附件下载（图片、语音等），供后续 STT、分析或转发使用。
 */
public final class FileDownloadUtil {

    private FileDownloadUtil() {
    }

    /**
     * 修正 QQ 返回的 // 前缀为 https:
     */
    public static String fixUrl(String url) {
        if (url == null) return null;
        return url.startsWith("//") ? "https:" + url : url;
    }

    /**
     * 从 URL 下载文件到指定目录。
     *
     * @param url               远程 URL（若以 // 开头会自动补 https:）
     * @param destDir           目标目录，不存在会创建
     * @param originalFilename  原始文件名（可选），用于保留扩展名；会加时间戳避免冲突
     * @return 本地绝对路径，失败返回 null
     */
    public static String downloadFile(String url, String destDir, String originalFilename) {
        if (url == null || url.isEmpty()) return null;
        String resolvedUrl = fixUrl(url);
        Path dir = destDir != null ? Paths.get(destDir) : Paths.get(Platform.getTempDir());
        try {
            Files.createDirectories(dir);
        } catch (Exception ignored) {
        }

        String finalFilename;
        if (originalFilename != null && !originalFilename.isEmpty()) {
            int dot = originalFilename.lastIndexOf('.');
            String base = dot > 0 ? originalFilename.substring(0, dot) : originalFilename;
            String ext = dot > 0 && dot < originalFilename.length() - 1 ? originalFilename.substring(dot) : "";
            finalFilename = Platform.sanitizeFileName(base) + "_" + System.currentTimeMillis() + ext;
        } else {
            finalFilename = UUID.randomUUID().toString().replace("-", "") + ".bin";
        }

        Path filePath = dir.resolve(finalFilename);
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(resolvedUrl))
                    .timeout(Duration.ofSeconds(60))
                    .GET()
                    .build();
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(15))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) return null;
            Files.copy(response.body(), filePath);
            return filePath.toAbsolutePath().toString();
        } catch (Exception e) {
            try {
                Files.deleteIfExists(filePath);
            } catch (Exception ignored) {
            }
            return null;
        }
    }
}
