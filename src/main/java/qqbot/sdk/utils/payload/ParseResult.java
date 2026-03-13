package qqbot.sdk.utils.payload;

/**
 * 解析结果
 */
public class ParseResult {
    private boolean isPayload;
    private Object payload; // CronReminderPayload | MediaPayload
    private String text;
    private String error;

    public boolean isPayload() {
        return isPayload;
    }

    public void setPayloadFlag(boolean payload) {
        this.isPayload = payload;
    }

    public Object getPayload() {
        return payload;
    }

    public void setPayloadData(Object payload) {
        this.payload = payload;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }
}
