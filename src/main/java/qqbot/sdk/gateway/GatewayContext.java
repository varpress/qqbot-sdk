package qqbot.sdk.gateway;

import qqbot.sdk.types.ResolvedQQBotAccount;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 启动 Gateway 时传入的只读式上下文：账号、停止信号、配置、日志与回调、入站消息处理器。
 * <p>
 * 建议 abortSignal 使用 {@link AtomicBoolean}，需要停止连接循环时 {@code set(true)}，{@link Gateway} 会在下一次 wait 醒来后退出并清理。
 */
public class GatewayContext {
    private ResolvedQQBotAccount account;
    /**
     * 停止信号。推荐 {@link AtomicBoolean}，置为 true 后连接循环会退出。{@link #isAborted()} 仅识别 AtomicBoolean。
     */
    private Object abortSignal;
    private Object cfg;
    private GatewayContextCallbacks callbacks;
    private GatewayLog log;
    private GatewayMessageHandler messageHandler;
    /**
     * 消息队列配置，null 表示使用默认（同用户串行、跨用户并行）。仅当 messageHandler 非空时生效。
     */
    private GatewayQueueConfig queueConfig;
    /**
     * 是否在投递给 handler 前执行附件下载与语音转写，并注入 resolvedContent / attachmentLocalPaths。
     * 置为 true 时，{@link InboundMessageProcessor} 会在进入业务回调前先完成文件下载、语音 STT 或 asr_refer_text 兜底，
     * handler 看到的 {@link InboundMessageEvent#getContent()} 即为「原文 + 语音转写 + 附件说明」的富化结果。
     */
    private boolean enableAttachmentDownloadAndStt;

    public ResolvedQQBotAccount getAccount() {
        return account;
    }

    public void setAccount(ResolvedQQBotAccount account) {
        this.account = account;
    }

    public Object getAbortSignal() {
        return abortSignal;
    }

    public void setAbortSignal(Object abortSignal) {
        this.abortSignal = abortSignal;
    }

    /**
     * 是否已请求停止。仅当 abortSignal 为 {@link AtomicBoolean} 时读取其值，否则恒为 false。
     * 心跳与收包逻辑会据此提前退出，避免在已停止后仍发心跳或写状态。
     */
    public boolean isAborted() {
        if (abortSignal instanceof AtomicBoolean) return ((AtomicBoolean) abortSignal).get();
        return false;
    }

    public Object getCfg() {
        return cfg;
    }

    public void setCfg(Object cfg) {
        this.cfg = cfg;
    }

    public GatewayContextCallbacks getCallbacks() {
        return callbacks;
    }

    public void setCallbacks(GatewayContextCallbacks callbacks) {
        this.callbacks = callbacks;
    }

    public GatewayLog getLog() {
        return log;
    }

    public void setLog(GatewayLog log) {
        this.log = log;
    }

    public GatewayMessageHandler getMessageHandler() {
        return messageHandler;
    }

    public void setMessageHandler(GatewayMessageHandler messageHandler) {
        this.messageHandler = messageHandler;
    }

    public GatewayQueueConfig getQueueConfig() {
        return queueConfig;
    }

    public void setQueueConfig(GatewayQueueConfig queueConfig) {
        this.queueConfig = queueConfig;
    }

    public boolean isEnableAttachmentDownloadAndStt() {
        return enableAttachmentDownloadAndStt;
    }

    public void setEnableAttachmentDownloadAndStt(boolean enableAttachmentDownloadAndStt) {
        this.enableAttachmentDownloadAndStt = enableAttachmentDownloadAndStt;
    }

    /**
     * READY 时传入服务端下发的 data；仅取 URL 的轻量用法时可能传入包含 url 的 Map。
     */
    public interface GatewayContextCallbacks {
        void onReady(Object data);

        void onError(Throwable error);
    }

    /**
     * 可选日志接口，避免强依赖具体日志实现。
     */
    public interface GatewayLog {
        void info(String msg);

        void error(String msg);

        void debug(String msg);
    }

    /**
     * 消息队列配置：单用户队列长度、全局队列上限、最大并发处理用户数。不设则使用默认值。
     */
    public static class GatewayQueueConfig {
        private int perUserQueueSize = 20;
        private int messageQueueSize = 1000;
        private int maxConcurrentUsers = 10;

        public int getPerUserQueueSize() {
            return perUserQueueSize;
        }

        public void setPerUserQueueSize(int perUserQueueSize) {
            this.perUserQueueSize = perUserQueueSize;
        }

        public int getMessageQueueSize() {
            return messageQueueSize;
        }

        public void setMessageQueueSize(int messageQueueSize) {
            this.messageQueueSize = messageQueueSize;
        }

        public int getMaxConcurrentUsers() {
            return maxConcurrentUsers;
        }

        public void setMaxConcurrentUsers(int maxConcurrentUsers) {
            this.maxConcurrentUsers = maxConcurrentUsers;
        }
    }
}
