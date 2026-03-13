package qqbot.sdk.outbound;

/**
 * 发送结果。包含 messageId、timestamp 及错误信息。
 */
public class OutboundResult {
    private String channel = "qqbot";
    private String messageId;
    private Object timestamp; // number | string
    private String error;

    public String getChannel() {
        return channel;
    }

    public void setChannel(String channel) {
        this.channel = channel;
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

    public static OutboundResult error(String err) {
        OutboundResult r = new OutboundResult();
        r.setError(err);
        return r;
    }
}
