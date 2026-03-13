package qqbot.sdk.gateway;

/**
 * Gateway 单次连接/重连过程中共享的可变状态。
 * <p>
 * 由 {@link Gateway} 创建并传入 {@link QQGatewayClient}，在 Hello/Identify/Resume、READY、Invalid Session 等流程中被读写。
 * sessionId 与 lastSeq 会持久化到 {@link qqbot.sdk.session_store.SessionStore}，下次启动时用于 Resume。
 */
public class GatewayConnectionState {

    /**
     * 服务端下发的会话 ID，READY 时写入；Invalid Session 且不可 Resume 时清空。用于 op=6 Resume。
     */
    public volatile String sessionId;

    /**
     * 最近一次收到的事件序号（payload.s）。每次带 s 的消息都会更新；Resume 时作为 op=6 的 seq 发送。必须 volatile 保证心跳线程与收包线程可见。
     */
    public volatile Long lastSeq;

    /**
     * 当前尝试的权限级别下标，对应 {@link GatewayIntents#INTENT_LEVELS}。Invalid Session 且不可 Resume 时会递增以尝试降级权限。
     */
    public int intentLevelIndex;

    /**
     * 最近一次 Identify 成功的权限级别下标，READY 时更新。恢复会话或下次 Identify 时优先使用该级别。
     */
    public int lastSuccessfulIntentLevel = -1;
}
