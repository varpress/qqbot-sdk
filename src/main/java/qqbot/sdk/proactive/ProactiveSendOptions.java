package qqbot.sdk.proactive;

/**
 * 主动发送消息选项。支持 to、text、type（c2c/group/channel）、imageUrl、accountId。
 */
public class ProactiveSendOptions {
    private String to;
    private String text;
    private String type; // "c2c" | "group" | "channel"
    private String imageUrl;
    private String accountId;

    public String getTo() {
        return to;
    }

    public void setTo(String to) {
        this.to = to;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public void setImageUrl(String imageUrl) {
        this.imageUrl = imageUrl;
    }

    public String getAccountId() {
        return accountId;
    }

    public void setAccountId(String accountId) {
        this.accountId = accountId;
    }
}
