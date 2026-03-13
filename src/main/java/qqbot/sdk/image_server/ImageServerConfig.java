package qqbot.sdk.image_server;

import java.util.Arrays;
import java.util.List;

/**
 * 图床服务器配置。包含端口、存储目录、公网 baseUrl、TTL 等。
 */
public class ImageServerConfig {
    private int port = 18765;
    private String storageDir = "./qqbot-images";
    private String baseUrl = "";
    private int ttlSeconds = 3600;
    private List<String> allowedFormats = Arrays.asList("png", "jpg", "jpeg", "gif", "webp");

    public int getPort() {
        return port;
    }

    public void setPort(int port) {
        this.port = port;
    }

    public String getStorageDir() {
        return storageDir;
    }

    public void setStorageDir(String storageDir) {
        this.storageDir = storageDir;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public int getTtlSeconds() {
        return ttlSeconds;
    }

    public void setTtlSeconds(int ttlSeconds) {
        this.ttlSeconds = ttlSeconds;
    }

    public List<String> getAllowedFormats() {
        return allowedFormats;
    }

    public void setAllowedFormats(List<String> allowedFormats) {
        this.allowedFormats = allowedFormats;
    }
}
