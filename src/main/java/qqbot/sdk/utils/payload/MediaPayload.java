package qqbot.sdk.utils.payload;

/**
 * 媒体消息载荷
 */
public class MediaPayload {
    private String type = "media";
    private String mediaType; // "image" | "audio" | "video" | "file"
    private String source;    // "url" | "file"
    private String path;
    private String caption;

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getMediaType() {
        return mediaType;
    }

    public void setMediaType(String mediaType) {
        this.mediaType = mediaType;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public String getCaption() {
        return caption;
    }

    public void setCaption(String caption) {
        this.caption = caption;
    }
}
