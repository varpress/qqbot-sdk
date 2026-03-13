package qqbot.sdk.api;

/**
 * Token 缓存状态（用于监控）
 */
public class TokenStatus {
    /**
     * "valid" | "expired" | "refreshing" | "none"
     */
    private final String status;
    private final Long expiresAt;

    public TokenStatus(String status, Long expiresAt) {
        this.status = status;
        this.expiresAt = expiresAt;
    }

    public String getStatus() {
        return status;
    }

    public Long getExpiresAt() {
        return expiresAt;
    }
}
