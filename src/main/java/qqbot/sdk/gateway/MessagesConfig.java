package qqbot.sdk.gateway;

/**
 * 消息回复相关的配置项，比如统一的前缀 responsePrefix 等。
 * <p>
 * 由上层根据配置和 agentId 解析后传入，供 {@link ChannelReply} 在分发回复时使用。
 */
public class MessagesConfig {

    private String responsePrefix;

    public String getResponsePrefix() {
        return responsePrefix;
    }

    public void setResponsePrefix(String responsePrefix) {
        this.responsePrefix = responsePrefix;
    }
}
