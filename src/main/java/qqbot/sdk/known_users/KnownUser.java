package qqbot.sdk.known_users;

/**
 * 曾与机器人交互过的用户/群信息，用于主动消息与广播。
 */
public class KnownUser {
    private String openid;
    /**
     * "c2c" | "group"
     */
    private String type;
    private String nickname;
    private String groupOpenid;
    private String accountId;
    private long firstSeenAt;
    private long lastSeenAt;
    private int interactionCount;

    public String getOpenid() {
        return openid;
    }

    public void setOpenid(String openid) {
        this.openid = openid;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getNickname() {
        return nickname;
    }

    public void setNickname(String nickname) {
        this.nickname = nickname;
    }

    public String getGroupOpenid() {
        return groupOpenid;
    }

    public void setGroupOpenid(String groupOpenid) {
        this.groupOpenid = groupOpenid;
    }

    public String getAccountId() {
        return accountId;
    }

    public void setAccountId(String accountId) {
        this.accountId = accountId;
    }

    public long getFirstSeenAt() {
        return firstSeenAt;
    }

    public void setFirstSeenAt(long firstSeenAt) {
        this.firstSeenAt = firstSeenAt;
    }

    public long getLastSeenAt() {
        return lastSeenAt;
    }

    public void setLastSeenAt(long lastSeenAt) {
        this.lastSeenAt = lastSeenAt;
    }

    public int getInteractionCount() {
        return interactionCount;
    }

    public void setInteractionCount(int interactionCount) {
        this.interactionCount = interactionCount;
    }
}
