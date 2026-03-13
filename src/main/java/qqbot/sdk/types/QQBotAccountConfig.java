package qqbot.sdk.types;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * QQ Bot 账户配置
 */
public class QQBotAccountConfig {
    private Boolean enabled;
    private String name;
    private String appId;
    private String clientSecret;
    private String clientSecretFile;
    /**
     * dmPolicy: "open" | "pairing" | "allowlist"
     */
    private String dmPolicy;
    private List<String> allowFrom;
    private String systemPrompt;
    @JsonProperty("imageServerBaseUrl")
    private String imageServerBaseUrl;
    @JsonProperty("markdownSupport")
    private Boolean markdownSupport;
    @JsonProperty("voiceDirectUploadFormats")
    private List<String> voiceDirectUploadFormats;
    @JsonProperty("audioFormatPolicy")
    private AudioFormatPolicy audioFormatPolicy;

    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getAppId() {
        return appId;
    }

    public void setAppId(String appId) {
        this.appId = appId;
    }

    public String getClientSecret() {
        return clientSecret;
    }

    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    public String getClientSecretFile() {
        return clientSecretFile;
    }

    public void setClientSecretFile(String clientSecretFile) {
        this.clientSecretFile = clientSecretFile;
    }

    public String getDmPolicy() {
        return dmPolicy;
    }

    public void setDmPolicy(String dmPolicy) {
        this.dmPolicy = dmPolicy;
    }

    public List<String> getAllowFrom() {
        return allowFrom;
    }

    public void setAllowFrom(List<String> allowFrom) {
        this.allowFrom = allowFrom;
    }

    public String getSystemPrompt() {
        return systemPrompt;
    }

    public void setSystemPrompt(String systemPrompt) {
        this.systemPrompt = systemPrompt;
    }

    public String getImageServerBaseUrl() {
        return imageServerBaseUrl;
    }

    public void setImageServerBaseUrl(String imageServerBaseUrl) {
        this.imageServerBaseUrl = imageServerBaseUrl;
    }

    public Boolean getMarkdownSupport() {
        return markdownSupport;
    }

    public void setMarkdownSupport(Boolean markdownSupport) {
        this.markdownSupport = markdownSupport;
    }

    public List<String> getVoiceDirectUploadFormats() {
        return voiceDirectUploadFormats;
    }

    public void setVoiceDirectUploadFormats(List<String> voiceDirectUploadFormats) {
        this.voiceDirectUploadFormats = voiceDirectUploadFormats;
    }

    public AudioFormatPolicy getAudioFormatPolicy() {
        return audioFormatPolicy;
    }

    public void setAudioFormatPolicy(AudioFormatPolicy audioFormatPolicy) {
        this.audioFormatPolicy = audioFormatPolicy;
    }
}
