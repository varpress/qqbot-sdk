package qqbot.sdk.session_store;

/**
 * WebSocket 会话持久化状态。保存 sessionId、lastSeq、intentLevelIndex 等，用于进程重启后通过 Resume 恢复连接。
 */
public class SessionState {
    private String sessionId;
    private Long lastSeq;
    private long lastConnectedAt;
    private int intentLevelIndex;
    private String accountId;
    private long savedAt;
    private String appId;

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public Long getLastSeq() {
        return lastSeq;
    }

    public void setLastSeq(Long lastSeq) {
        this.lastSeq = lastSeq;
    }

    public long getLastConnectedAt() {
        return lastConnectedAt;
    }

    public void setLastConnectedAt(long lastConnectedAt) {
        this.lastConnectedAt = lastConnectedAt;
    }

    public int getIntentLevelIndex() {
        return intentLevelIndex;
    }

    public void setIntentLevelIndex(int intentLevelIndex) {
        this.intentLevelIndex = intentLevelIndex;
    }

    public String getAccountId() {
        return accountId;
    }

    public void setAccountId(String accountId) {
        this.accountId = accountId;
    }

    public long getSavedAt() {
        return savedAt;
    }

    public void setSavedAt(long savedAt) {
        this.savedAt = savedAt;
    }

    public String getAppId() {
        return appId;
    }

    public void setAppId(String appId) {
        this.appId = appId;
    }
}
