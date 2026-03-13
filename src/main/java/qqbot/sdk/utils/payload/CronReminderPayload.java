package qqbot.sdk.utils.payload;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 定时提醒载荷
 */
public class CronReminderPayload {
    private String type = "cron_reminder";
    private String content;
    private String targetType; // "c2c" | "group"
    private String targetAddress;
    private String originalMessageId;

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getTargetType() {
        return targetType;
    }

    public void setTargetType(String targetType) {
        this.targetType = targetType;
    }

    public String getTargetAddress() {
        return targetAddress;
    }

    public void setTargetAddress(String targetAddress) {
        this.targetAddress = targetAddress;
    }

    public String getOriginalMessageId() {
        return originalMessageId;
    }

    public void setOriginalMessageId(String originalMessageId) {
        this.originalMessageId = originalMessageId;
    }
}
