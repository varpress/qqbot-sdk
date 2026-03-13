package qqbot.sdk.outbound;

/**
 * 消息回复限流检查结果。同一 msg_id 在有效期内最多回复次数及剩余次数。
 */
public class ReplyLimitResult {
    private boolean allowed;
    private int remaining;
    private boolean shouldFallbackToProactive;
    private String fallbackReason; // "expired" | "limit_exceeded"
    private String message;

    public boolean isAllowed() {
        return allowed;
    }

    public void setAllowed(boolean allowed) {
        this.allowed = allowed;
    }

    public int getRemaining() {
        return remaining;
    }

    public void setRemaining(int remaining) {
        this.remaining = remaining;
    }

    public boolean isShouldFallbackToProactive() {
        return shouldFallbackToProactive;
    }

    public void setShouldFallbackToProactive(boolean shouldFallbackToProactive) {
        this.shouldFallbackToProactive = shouldFallbackToProactive;
    }

    public String getFallbackReason() {
        return fallbackReason;
    }

    public void setFallbackReason(String fallbackReason) {
        this.fallbackReason = fallbackReason;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}
