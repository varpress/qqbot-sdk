package qqbot.sdk.api;

/**
 * 消息发送接口响应
 */
public class MessageResponse {
    private String id;
    private Object timestamp; // number | string

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public Object getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(Object timestamp) {
        this.timestamp = timestamp;
    }
}
