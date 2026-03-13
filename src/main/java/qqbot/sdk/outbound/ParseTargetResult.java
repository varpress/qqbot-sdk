package qqbot.sdk.outbound;

/**
 * 解析目标地址结果。包含 type（c2c/group/channel）与 id（openid/channelId）。
 */
public class ParseTargetResult {
    private String type; // "c2c" | "group" | "channel"
    private String id;

    public ParseTargetResult(String type, String id) {
        this.type = type;
        this.id = id;
    }

    public String getType() {
        return type;
    }

    public String getId() {
        return id;
    }
}
