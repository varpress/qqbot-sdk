package qqbot.sdk.types;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 富媒体附件。含 content_type、url、filename；语音消息可有 voice_wav_url（WAV 直链）、asr_refer_text（平台 ASR 兜底文本）。
 */
public class MessageAttachment {
    @JsonProperty("content_type")
    private String contentType;
    private String filename;
    private Integer height;
    private Integer width;
    private Long size;
    private String url;
    @JsonProperty("voice_wav_url")
    private String voiceWavUrl;
    @JsonProperty("asr_refer_text")
    private String asrReferText;

    public String getContentType() {
        return contentType;
    }

    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    public String getFilename() {
        return filename;
    }

    public void setFilename(String filename) {
        this.filename = filename;
    }

    public Integer getHeight() {
        return height;
    }

    public void setHeight(Integer height) {
        this.height = height;
    }

    public Integer getWidth() {
        return width;
    }

    public void setWidth(Integer width) {
        this.width = width;
    }

    public Long getSize() {
        return size;
    }

    public void setSize(Long size) {
        this.size = size;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getVoiceWavUrl() {
        return voiceWavUrl;
    }

    public void setVoiceWavUrl(String voiceWavUrl) {
        this.voiceWavUrl = voiceWavUrl;
    }

    public String getAsrReferText() {
        return asrReferText;
    }

    public void setAsrReferText(String asrReferText) {
        this.asrReferText = asrReferText;
    }
}
