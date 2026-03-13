package qqbot.sdk.gateway;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 封装发给 Agent 的完整上下文载荷。
 * <p>
 * 内部使用一个 Map 保存字段，包含 Body、BodyForAgent、From/To、SessionKey、AccountId/AgentId、
 * MessageSid、媒体路径等，方便上游以统一结构传递给自有 Agent 或兼容层。
 */
public class InboundContextPayload {

    private final Map<String, Object> payload;

    public InboundContextPayload(Map<String, Object> payload) {
        this.payload = payload != null ? new HashMap<>(payload) : new HashMap<>();
    }

    public Map<String, Object> getPayload() {
        return payload;
    }

    public String getBody() {
        return (String) payload.get("Body");
    }

    public String getBodyForAgent() {
        return (String) payload.get("BodyForAgent");
    }

    public String getFrom() {
        return (String) payload.get("From");
    }

    public String getTo() {
        return (String) payload.get("To");
    }

    public String getSessionKey() {
        return (String) payload.get("SessionKey");
    }

    public String getAccountId() {
        return (String) payload.get("AccountId");
    }

    public String getAgentId() {
        return (String) payload.get("AgentId");
    }

    public String getMessageSid() {
        return (String) payload.get("MessageSid");
    }

    @SuppressWarnings("unchecked")
    public List<String> getMediaPaths() {
        return (List<String>) payload.get("MediaPaths");
    }

    @SuppressWarnings("unchecked")
    public List<String> getMediaUrls() {
        return (List<String>) payload.get("MediaUrls");
    }
}
