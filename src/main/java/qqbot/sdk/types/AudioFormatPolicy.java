package qqbot.sdk.types;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * 音频格式策略：控制哪些格式可跳过转换
 */
public class AudioFormatPolicy {
    /**
     * STT 模型直接支持的音频格式（入站：跳过 SILK→WAV 转换）
     */
    @JsonProperty("sttDirectFormats")
    private List<String> sttDirectFormats;
    /**
     * QQ 平台支持直传的音频格式（出站：跳过→SILK 转换）
     */
    @JsonProperty("uploadDirectFormats")
    private List<String> uploadDirectFormats;

    public List<String> getSttDirectFormats() {
        return sttDirectFormats;
    }

    public void setSttDirectFormats(List<String> sttDirectFormats) {
        this.sttDirectFormats = sttDirectFormats;
    }

    public List<String> getUploadDirectFormats() {
        return uploadDirectFormats;
    }

    public void setUploadDirectFormats(List<String> uploadDirectFormats) {
        this.uploadDirectFormats = uploadDirectFormats;
    }
}
