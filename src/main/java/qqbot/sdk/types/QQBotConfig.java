package qqbot.sdk.types;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * QQ Bot 配置类型
 */
public class QQBotConfig {
    private String appId;
    private String clientSecret;
    private String clientSecretFile;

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

    @JsonProperty("clientSecretFile")
    public String getClientSecretFile() {
        return clientSecretFile;
    }

    public void setClientSecretFile(String clientSecretFile) {
        this.clientSecretFile = clientSecretFile;
    }
}
