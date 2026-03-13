package qqbot.sdk.outbound;

/**
 * 发送富媒体上下文。包含媒体 URL/路径、发送目标、账户等。
 */
public class MediaOutboundContext extends OutboundContext {
    private String mediaUrl;

    public String getMediaUrl() {
        return mediaUrl;
    }

    public void setMediaUrl(String mediaUrl) {
        this.mediaUrl = mediaUrl;
    }
}
