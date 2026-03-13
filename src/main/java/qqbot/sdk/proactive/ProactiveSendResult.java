package qqbot.sdk.proactive;

/**
 * 主动发送消息结果。包含是否成功、消息 ID、时间戳及错误信息。
 */
public class ProactiveSendResult {
    private boolean success;
    private String messageId;
    private Object timestamp;
    private String error;

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    public Object getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(Object timestamp) {
        this.timestamp = timestamp;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }
}
