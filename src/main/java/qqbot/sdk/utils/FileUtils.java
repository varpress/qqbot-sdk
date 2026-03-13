package qqbot.sdk.utils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;

/**
 * 文件操作工具 — 异步读取 + 大小校验 + 进度提示
 */
public class FileUtils {
    /**
     * QQ Bot API 最大上传文件大小：20MB
     */
    public static final long MAX_UPLOAD_SIZE = 20L * 1024 * 1024;
    /**
     * 大文件阈值（超过此值发送进度提示）：5MB
     */
    public static final long LARGE_FILE_THRESHOLD = 5L * 1024 * 1024;

    private static final Map<String, String> MIME_TYPES = new HashMap<>();

    static {
        MIME_TYPES.put(".jpg", "image/jpeg");
        MIME_TYPES.put(".jpeg", "image/jpeg");
        MIME_TYPES.put(".png", "image/png");
        MIME_TYPES.put(".gif", "image/gif");
        MIME_TYPES.put(".webp", "image/webp");
        MIME_TYPES.put(".bmp", "image/bmp");
        MIME_TYPES.put(".mp4", "video/mp4");
        MIME_TYPES.put(".mov", "video/quicktime");
        MIME_TYPES.put(".avi", "video/x-msvideo");
        MIME_TYPES.put(".mkv", "video/x-matroska");
        MIME_TYPES.put(".webm", "video/webm");
        MIME_TYPES.put(".pdf", "application/pdf");
        MIME_TYPES.put(".doc", "application/msword");
        MIME_TYPES.put(".docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        MIME_TYPES.put(".xls", "application/vnd.ms-excel");
        MIME_TYPES.put(".xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        MIME_TYPES.put(".zip", "application/zip");
        MIME_TYPES.put(".tar", "application/x-tar");
        MIME_TYPES.put(".gz", "application/gzip");
        MIME_TYPES.put(".txt", "text/plain");
    }

    /**
     * 校验文件大小是否在上传限制内
     */
    public static FileSizeCheckResult checkFileSize(String filePath, long maxSize) {
        try {
            Path path = Paths.get(filePath);
            long size = Files.size(path);
            if (size > maxSize) {
                double sizeMB = size / (1024.0 * 1024.0);
                double limitMB = maxSize / (1024.0 * 1024.0);
                return new FileSizeCheckResult(false, size,
                        String.format("文件过大 (%.1fMB)，QQ Bot API 上传限制为 %.0fMB", sizeMB, limitMB));
            }
            return new FileSizeCheckResult(true, size, null);
        } catch (Exception e) {
            return new FileSizeCheckResult(false, 0, "无法读取文件信息: " + e.getMessage());
        }
    }

    public static FileSizeCheckResult checkFileSize(String filePath) {
        return checkFileSize(filePath, MAX_UPLOAD_SIZE);
    }

    /**
     * 异步读取文件内容
     */
    public static byte[] readFileAsync(String filePath) throws java.io.IOException {
        return Files.readAllBytes(Paths.get(filePath));
    }

    /**
     * 异步检查文件是否存在
     */
    public static boolean fileExistsAsync(String filePath) {
        return Files.exists(Paths.get(filePath));
    }

    /**
     * 异步获取文件大小
     */
    public static long getFileSizeAsync(String filePath) throws java.io.IOException {
        return Files.size(Paths.get(filePath));
    }

    /**
     * 判断文件是否为"大文件"
     */
    public static boolean isLargeFile(long sizeBytes) {
        return sizeBytes >= LARGE_FILE_THRESHOLD;
    }

    /**
     * 格式化文件大小为人类可读的字符串
     */
    public static String formatFileSize(long bytes) {
        if (bytes < 1024) return bytes + "B";
        if (bytes < 1024 * 1024) return String.format("%.1fKB", bytes / 1024.0);
        return String.format("%.1fMB", bytes / (1024.0 * 1024.0));
    }

    /**
     * 根据文件扩展名获取 MIME 类型
     */
    public static String getMimeType(String filePath) {
        if (filePath == null) return "application/octet-stream";
        int i = filePath.lastIndexOf('.');
        if (i < 0) return "application/octet-stream";
        String ext = filePath.substring(i).toLowerCase();
        return MIME_TYPES.getOrDefault(ext, "application/octet-stream");
    }

    public static class FileSizeCheckResult {
        private final boolean ok;
        private final long size;
        private final String error;

        public FileSizeCheckResult(boolean ok, long size, String error) {
            this.ok = ok;
            this.size = size;
            this.error = error;
        }

        public boolean isOk() {
            return ok;
        }

        public long getSize() {
            return size;
        }

        public String getError() {
            return error;
        }
    }
}
