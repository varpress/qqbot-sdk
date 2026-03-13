package qqbot.sdk.types;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 解析后的 QQ Bot 账户。包含 accountId、appId、clientSecret、markdownSupport、systemPrompt、imageServerBaseUrl 等，供 API 与 Gateway 使用。
 */
public class ResolvedQQBotAccount {
    private String accountId;
    private String name;
    private boolean enabled;
    private String appId;
    private String clientSecret;
    /**
     * "config" | "file" | "env" | "none"
     */
    private String secretSource;
    private String systemPrompt;
    @JsonProperty("imageServerBaseUrl")
    private String imageServerBaseUrl;
    @JsonProperty("markdownSupport")
    private boolean markdownSupport = true;
    private QQBotAccountConfig config;

    public String getAccountId() {
        return accountId;
    }

    public void setAccountId(String accountId) {
        this.accountId = accountId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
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

    public String getSecretSource() {
        return secretSource;
    }

    public void setSecretSource(String secretSource) {
        this.secretSource = secretSource;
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

    public boolean isMarkdownSupport() {
        return markdownSupport;
    }

    public void setMarkdownSupport(boolean markdownSupport) {
        this.markdownSupport = markdownSupport;
    }

    public QQBotAccountConfig getConfig() {
        return config;
    }

    public void setConfig(QQBotAccountConfig config) {
        this.config = config;
    }
}
