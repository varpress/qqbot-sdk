package qqbot.sdk.api;

/**
 * 后台 Token 刷新配置
 */
public class BackgroundTokenRefreshOptions {
    private Long refreshAheadMs;
    private Long randomOffsetMs;
    private Long minRefreshIntervalMs;
    private Long retryDelayMs;
    private BackgroundTokenRefreshLog log;

    public Long getRefreshAheadMs() {
        return refreshAheadMs;
    }

    public void setRefreshAheadMs(Long refreshAheadMs) {
        this.refreshAheadMs = refreshAheadMs;
    }

    public Long getRandomOffsetMs() {
        return randomOffsetMs;
    }

    public void setRandomOffsetMs(Long randomOffsetMs) {
        this.randomOffsetMs = randomOffsetMs;
    }

    public Long getMinRefreshIntervalMs() {
        return minRefreshIntervalMs;
    }

    public void setMinRefreshIntervalMs(Long minRefreshIntervalMs) {
        this.minRefreshIntervalMs = minRefreshIntervalMs;
    }

    public Long getRetryDelayMs() {
        return retryDelayMs;
    }

    public void setRetryDelayMs(Long retryDelayMs) {
        this.retryDelayMs = retryDelayMs;
    }

    public BackgroundTokenRefreshLog getLog() {
        return log;
    }

    public void setLog(BackgroundTokenRefreshLog log) {
        this.log = log;
    }

    public interface BackgroundTokenRefreshLog {
        void info(String msg);

        void error(String msg);

        default void debug(String msg) {
        }
    }
}
