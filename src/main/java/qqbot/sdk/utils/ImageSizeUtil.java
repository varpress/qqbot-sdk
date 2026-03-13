package qqbot.sdk.utils;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.regex.Pattern;

/**
 * 图片尺寸工具。从 DataURL/URL/文件解析宽高，支持 QQBot Markdown 图片格式 ![#宽px #高px](url)。
 */
public class ImageSizeUtil {
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private static final Pattern DATA_URL_IMAGE = Pattern.compile("^data:image/[^;]+;base64,(.+)$");
    private static final Pattern QQBOT_IMAGE_SIZE = Pattern.compile("!\\[#(\\d+)px\\s+#(\\d+)px\\]");

    private static ImageSize parsePngSize(byte[] buffer) {
        if (buffer.length < 24) return null;
        if (buffer[0] != (byte) 0x89 || buffer[1] != 0x50 || buffer[2] != 0x4E || buffer[3] != 0x47) return null;
        int width = ((buffer[16] & 0xFF) << 24) | ((buffer[17] & 0xFF) << 16) | ((buffer[18] & 0xFF) << 8) | (buffer[19] & 0xFF);
        int height = ((buffer[20] & 0xFF) << 24) | ((buffer[21] & 0xFF) << 16) | ((buffer[22] & 0xFF) << 8) | (buffer[23] & 0xFF);
        return new ImageSize(width, height);
    }

    private static ImageSize parseJpegSize(byte[] buffer) {
        if (buffer.length < 4) return null;
        if (buffer[0] != (byte) 0xFF || buffer[1] != (byte) 0xD8) return null;
        int offset = 2;
        while (offset < buffer.length - 9) {
            if (buffer[offset] != (byte) 0xFF) { offset++; continue; }
            int marker = buffer[offset + 1] & 0xFF;
            if (marker == 0xC0 || marker == 0xC2) {
                int height = ((buffer[offset + 5] & 0xFF) << 8) | (buffer[offset + 6] & 0xFF);
                int width = ((buffer[offset + 7] & 0xFF) << 8) | (buffer[offset + 8] & 0xFF);
                return new ImageSize(width, height);
            }
            if (offset + 3 < buffer.length) {
                int blockLength = ((buffer[offset + 2] & 0xFF) << 8) | (buffer[offset + 3] & 0xFF);
                offset += 2 + blockLength;
            } else break;
        }
        return null;
    }

    private static ImageSize parseGifSize(byte[] buffer) {
        if (buffer.length < 10) return null;
        String sig = new String(buffer, 0, 6, StandardCharsets.US_ASCII);
        if (!"GIF87a".equals(sig) && !"GIF89a".equals(sig)) return null;
        int width = (buffer[6] & 0xFF) | ((buffer[7] & 0xFF) << 8);
        int height = (buffer[8] & 0xFF) | ((buffer[9] & 0xFF) << 8);
        return new ImageSize(width, height);
    }

    private static ImageSize parseWebpSize(byte[] buffer) {
        if (buffer.length < 30) return null;
        String riff = new String(buffer, 0, 4, StandardCharsets.US_ASCII);
        String webp = new String(buffer, 8, 4, StandardCharsets.US_ASCII);
        if (!"RIFF".equals(riff) || !"WEBP".equals(webp)) return null;
        String chunkType = new String(buffer, 12, 4, StandardCharsets.US_ASCII);
        if ("VP8 ".equals(chunkType) && buffer.length >= 30 && buffer[23] == (byte) 0x9D && buffer[24] == 0x01 && buffer[25] == 0x2A) {
            int width = (((buffer[26] & 0xFF) | ((buffer[27] & 0xFF) << 8)) & 0x3FFF);
            int height = (((buffer[28] & 0xFF) | ((buffer[29] & 0xFF) << 8)) & 0x3FFF);
            return new ImageSize(width, height);
        }
        if ("VP8L".equals(chunkType) && buffer.length >= 25 && buffer[20] == 0x2F) {
            int bits = (buffer[21] & 0xFF) | ((buffer[22] & 0xFF) << 8) | ((buffer[23] & 0xFF) << 16) | ((buffer[24] & 0xFF) << 24);
            int width = (bits & 0x3FFF) + 1;
            int height = ((bits >> 14) & 0x3FFF) + 1;
            return new ImageSize(width, height);
        }
        if ("VP8X".equals(chunkType) && buffer.length >= 30) {
            int width = (buffer[24] & 0xFF) | ((buffer[25] & 0xFF) << 8) | ((buffer[26] & 0xFF) << 16);
            int height = (buffer[27] & 0xFF) | ((buffer[28] & 0xFF) << 8) | ((buffer[29] & 0xFF) << 16);
            return new ImageSize(width + 1, height + 1);
        }
        return null;
    }

    /** 从图片字节解析尺寸 */
    public static ImageSize parseImageSize(byte[] buffer) {
        ImageSize s = parsePngSize(buffer);
        if (s != null) return s;
        s = parseJpegSize(buffer);
        if (s != null) return s;
        s = parseGifSize(buffer);
        if (s != null) return s;
        return parseWebpSize(buffer);
    }

    /** 从 Base64 Data URL 获取图片尺寸 */
    public static ImageSize getImageSizeFromDataUrl(String dataUrl) {
        if (dataUrl == null) return null;
        var m = DATA_URL_IMAGE.matcher(dataUrl);
        if (!m.find()) return null;
        try {
            byte[] decoded = Base64.getDecoder().decode(m.group(1));
            return parseImageSize(decoded);
        } catch (Exception e) {
            return null;
        }
    }

    /** 从 URL 获取图片尺寸（Range 请求前 64KB） */
    public static ImageSize getImageSizeFromUrl(String url, int timeoutMs) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Range", "bytes=0-65535")
                    .header("User-Agent", "QQBot-Image-Size-Detector/1.0")
                    .timeout(Duration.ofMillis(timeoutMs))
                    .GET()
                    .build();
            HttpResponse<byte[]> res = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (res.body().length > 0 && (res.statusCode() == 200 || res.statusCode() == 206)) {
                return parseImageSize(res.body());
            }
        } catch (Exception ignored) {}
        return null;
    }

    public static ImageSize getImageSizeFromUrl(String url) {
        return getImageSizeFromUrl(url, 5000);
    }

    /** 自动判断来源并获取尺寸 */
    public static ImageSize getImageSize(String source) {
        if (source == null) return null;
        if (source.startsWith("data:")) return getImageSizeFromDataUrl(source);
        if (source.startsWith("http://") || source.startsWith("https://")) return getImageSizeFromUrl(source);
        return null;
    }

    /** 生成 QQBot markdown 图片格式 ![#宽px #高px](url) */
    public static String formatQQBotMarkdownImage(String url, ImageSize size) {
        ImageSize s = size != null ? size : ImageSize.DEFAULT_IMAGE_SIZE;
        return "![#" + s.getWidth() + "px #" + s.getHeight() + "px](" + url + ")";
    }

    /** 是否已包含 QQBot 尺寸格式 */
    public static boolean hasQQBotImageSize(String markdownImage) {
        return markdownImage != null && QQBOT_IMAGE_SIZE.matcher(markdownImage).find();
    }

    /** 从 markdown 中提取尺寸 */
    public static ImageSize extractQQBotImageSize(String markdownImage) {
        if (markdownImage == null) return null;
        var m = QQBOT_IMAGE_SIZE.matcher(markdownImage);
        if (m.find()) {
            return new ImageSize(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
        }
        return null;
    }


    /**
     * 图片尺寸。宽高与是否有效。
     */
    public static class ImageSize {
        private int width;
        private int height;

        public static final ImageSize DEFAULT_IMAGE_SIZE = new ImageSize(512, 512);

        public ImageSize() {}
        public ImageSize(int width, int height) {
            this.width = width;
            this.height = height;
        }

        public int getWidth() { return width; }
        public void setWidth(int width) { this.width = width; }
        public int getHeight() { return height; }
        public void setHeight(int height) { this.height = height; }
    }

}
