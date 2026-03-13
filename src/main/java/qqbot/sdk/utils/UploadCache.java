package qqbot.sdk.utils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * file_info 缓存 — 借鉴 Telegram file_id 机制
 * 缓存 key = md5(fileContent) + targetType(c2c/group) + targetId + fileType
 */
public class UploadCache {
    private static final Map<String, CacheEntry> CACHE = new ConcurrentHashMap<>();
    private static final int MAX_CACHE_SIZE = 500;
    private static final int SAFETY_MARGIN = 60;

    static class CacheEntry {
        String fileInfo;
        String fileUuid;
        long expiresAt;

        CacheEntry(String fileInfo, String fileUuid, long expiresAt) {
            this.fileInfo = fileInfo;
            this.fileUuid = fileUuid;
            this.expiresAt = expiresAt;
        }
    }

    /**
     * 计算文件内容的 MD5 hash（用于缓存 key）
     */
    public static String computeFileHash(String data) {
        return computeFileHash(data.getBytes(StandardCharsets.UTF_8));
    }

    public static String computeFileHash(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("MD5 not available", e);
        }
    }

    private static String buildCacheKey(String contentHash, String scope, String targetId, int fileType) {
        return contentHash + ":" + scope + ":" + targetId + ":" + fileType;
    }

    /**
     * 从缓存获取 file_info
     */
    public static String getCachedFileInfo(String contentHash, String scope, String targetId, int fileType) {
        String key = buildCacheKey(contentHash, scope, targetId, fileType);
        CacheEntry entry = CACHE.get(key);
        if (entry == null) return null;
        if (System.currentTimeMillis() >= entry.expiresAt) {
            CACHE.remove(key);
            return null;
        }
        System.out.println("[upload-cache] Cache HIT: key=" + key.substring(0, Math.min(40, key.length())) + "..., fileUuid=" + entry.fileUuid);
        return entry.fileInfo;
    }

    /**
     * 将上传结果写入缓存
     *
     * @param ttl API 返回的 TTL（秒），缓存会提前 60 秒失效
     */
    public static void setCachedFileInfo(String contentHash, String scope, String targetId, int fileType,
                                         String fileInfo, String fileUuid, int ttl) {
        if (CACHE.size() >= MAX_CACHE_SIZE) {
            long now = System.currentTimeMillis();
            List<String> toRemove = new ArrayList<>();
            for (Map.Entry<String, CacheEntry> e : CACHE.entrySet()) {
                if (now >= e.getValue().expiresAt) toRemove.add(e.getKey());
            }
            for (String k : toRemove) CACHE.remove(k);
            if (CACHE.size() >= MAX_CACHE_SIZE) {
                List<String> keys = new ArrayList<>(CACHE.keySet());
                for (int i = 0; i < keys.size() / 2; i++) {
                    CACHE.remove(keys.get(i));
                }
            }
        }
        String key = buildCacheKey(contentHash, scope, targetId, fileType);
        int effectiveTtl = Math.max(ttl - SAFETY_MARGIN, 10);
        long expiresAt = System.currentTimeMillis() + effectiveTtl * 1000L;
        CACHE.put(key, new CacheEntry(fileInfo, fileUuid, expiresAt));
        System.out.println("[upload-cache] Cache SET: key=" + key.substring(0, Math.min(40, key.length())) + "..., ttl=" + effectiveTtl + "s, uuid=" + fileUuid);
    }

    public static CacheStats getUploadCacheStats() {
        return new CacheStats(CACHE.size(), MAX_CACHE_SIZE);
    }

    public static void clearUploadCache() {
        CACHE.clear();
        System.out.println("[upload-cache] Cache cleared");
    }

    public static class CacheStats {
        private final int size;
        private final int maxSize;

        public CacheStats(int size, int maxSize) {
            this.size = size;
            this.maxSize = maxSize;
        }

        public int getSize() {
            return size;
        }

        public int getMaxSize() {
            return maxSize;
        }
    }
}
