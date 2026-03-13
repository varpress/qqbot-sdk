package qqbot.sdk.gateway;

import qqbot.sdk.api.Api;
import qqbot.sdk.known_users.KnownUsers;
import qqbot.sdk.outbound.*;
import qqbot.sdk.session_store.SessionState;
import qqbot.sdk.session_store.SessionStore;
import qqbot.sdk.types.ResolvedQQBotAccount;

import java.net.URI;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * QQ Bot SDK 统一对外入口：连接（Gateway 连接与重连）、发送（回复/主动/媒体/定时）、工具（限流检查、目标解析）。
 * <p>
 * 连接：{@link #startGateway} 启动 WebSocket 连接循环并自动重连；{@link #startGatewayUrlOnly} 仅取 Gateway URL。
 * 发送：{@link #sendReplyMessage} 被动回复（受 1 小时/4 次限流）；{@link #sendProactiveMessage} 主动消息；
 * {@link #sendMedia} 图片/语音/视频/文件；{@link #sendCronMessage} 定时/提醒投递。
 * 工具：{@link #checkMessageReplyLimit} 检查是否可回复或需降级主动消息；{@link #parseTarget} 解析 c2c:/group: 目标。
 * <p>
 * 若仅调用发送接口而不启动 Gateway，建议先调用 {@link #initApiConfig} 初始化 API（如 markdown 开关）。
 * <p>
 * {@link #startGateway} 启动时会自动将 ctx 中的 account 设为默认账号。
 */
public class Gateway {

    /**
     * 递增重连延迟（毫秒），第 n 次重连取 RECONNECT_DELAYS[min(n-1, length-1)]
     */
    private static final int[] RECONNECT_DELAYS = {1000, 2000, 5000, 10000, 30000, 60000};
    /**
     * 收到 4008 限流或连续快速断开过多时使用的重连延迟
     */
    private static final int RATE_LIMIT_DELAY_MS = 60000;
    private static final int MAX_RECONNECT_ATTEMPTS = 100;
    /**
     * 连接建立后在此时间内断开视为「快速断开」，连续次数过多会改用 RATE_LIMIT_DELAY_MS
     */
    private static final int QUICK_DISCONNECT_THRESHOLD_MS = 5000;
    private static final int MAX_QUICK_DISCONNECT_COUNT = 3;

    /**
     * 用于 wait/notify 的锁对象，与「连接循环」语义绑定，仅作同步用
     */
    private static final Object runGatewayLoop = new Object();

    private GatewayContext context;

    // ---------- API 初始化（仅发消息不建连时建议先调用） ----------

    /**
     * 初始化 API 配置（如 markdown 支持）。仅使用发送接口而不启动 Gateway 时建议先调用。
     *
     * @param markdownSupport 是否在接口中启用 markdown
     */
    public static void initApiConfig(boolean markdownSupport) {
        Api.initApiConfig(markdownSupport);
    }

    /**
     * @param context 上下文：account（必填 appId/clientSecret）、abortSignal（建议 AtomicBoolean）、cfg、callbacks、log、messageHandler
     */
    public Gateway(GatewayContext context) {
        this.context = context;
    }

    /**
     * 在后台线程中启动 Gateway 连接循环（自动重连）。线程名为 qqbot-gateway，非守护线程，便于主进程不退出。
     */
    public void startGateway() {
        ResolvedQQBotAccount account = context.getAccount();
        if (account == null || account.getAppId() == null || account.getAppId().isEmpty()
                || account.getClientSecret() == null || account.getClientSecret().isEmpty()) {
            throw new IllegalArgumentException("QQBot not configured (missing appId or clientSecret)");
        }
        Api.initApiConfig(account.isMarkdownSupport());
        Thread t = new Thread(() -> runGatewayLoop(context), "qqbot-gateway");
        t.setDaemon(false);
        t.start();
    }

    private static void runGatewayLoop(GatewayContext ctx) {
        ResolvedQQBotAccount account = ctx.getAccount();
        GatewayConnectionState state = new GatewayConnectionState();
        // 尝试从持久化恢复 session，便于下次连接直接 Resume 而非重新 Identify
        SessionState saved = SessionStore.loadSession(account.getAccountId(), account.getAppId());
        if (saved != null) {
            state.sessionId = saved.getSessionId();
            state.lastSeq = saved.getLastSeq();
            state.intentLevelIndex = saved.getIntentLevelIndex();
            state.lastSuccessfulIntentLevel = saved.getIntentLevelIndex();
            if (ctx.getLog() != null) {
                ctx.getLog().info("[qqbot:" + account.getAccountId() + "] Restored session: sessionId=" + state.sessionId + ", lastSeq=" + state.lastSeq + ", intentLevel=" + state.intentLevelIndex);
            }
        }

        final java.util.concurrent.atomic.AtomicLong lastConnectTime = new java.util.concurrent.atomic.AtomicLong(0);
        final int[] quickDisconnectCount = {0};
        final AtomicBoolean shouldRefreshToken = new AtomicBoolean(false);
        int reconnectAttempts = 0;
        // 若 >0，下一轮重连前 sleep 使用该值而非 RECONNECT_DELAYS；由 ReconnectScheduler（如 4008/op9）设置
        final long[] nextReconnectDelayMs = {-1};
        final AtomicBoolean doNotReconnect = new AtomicBoolean(false);
        QQGatewayClient client = null;
        final Object saveLock = new Object();
        final long[] lastSaveTime = {0};
        final int SAVE_THROTTLE_MS = 1000;

        // 节流写入 SessionStore，避免每次收包都写盘；仅在 sessionId 非空且距上次保存超过 SAVE_THROTTLE_MS 时保存
        Runnable onSeqUpdate = () -> {
            if (state.sessionId == null) return;
            synchronized (saveLock) {
                long now = System.currentTimeMillis();
                if (now - lastSaveTime[0] < SAVE_THROTTLE_MS) return;
                lastSaveTime[0] = now;
            }
            SessionState toSave = new SessionState();
            toSave.setSessionId(state.sessionId);
            toSave.setLastSeq(state.lastSeq);
            toSave.setLastConnectedAt(lastConnectTime.get());
            toSave.setIntentLevelIndex(state.lastSuccessfulIntentLevel >= 0 ? state.lastSuccessfulIntentLevel : state.intentLevelIndex);
            toSave.setAccountId(account.getAccountId());
            toSave.setSavedAt(System.currentTimeMillis());
            toSave.setAppId(account.getAppId());
            SessionStore.saveSession(toSave);
        };

        QQGatewayClient.OnCloseCallback onClose = (code, reason) -> {
            // 4914 下架 / 4915 封禁：不再重连，唤醒主循环退出
            if (code == 4914 || code == 4915) {
                if (ctx.getLog() != null)
                    ctx.getLog().error("[qqbot:" + account.getAccountId() + "] Bot is " + (code == 4914 ? "offline/sandbox-only" : "banned").replace("_", " ") + ". Stop reconnecting.");
                doNotReconnect.set(true);
                synchronized (runGatewayLoop) {
                    runGatewayLoop.notifyAll();
                }
                return;
            }
            if (code == 4004) {
                shouldRefreshToken.set(true);
                if (ctx.getLog() != null)
                    ctx.getLog().info("[qqbot:" + account.getAccountId() + "] Invalid token (4004), will refresh and reconnect");
                return;
            }
            if (code == 4008) {
                if (ctx.getLog() != null)
                    ctx.getLog().info("[qqbot:" + account.getAccountId() + "] Rate limited (4008), will reconnect after " + RATE_LIMIT_DELAY_MS + "ms");
                return;
            }
            // 4006/4007/4009 或 4900–4913：会话失效或内部错误，清空 session 并强制下次重连前刷新 token
            if (code == 4006 || code == 4007 || code == 4009) {
                state.sessionId = null;
                state.lastSeq = null;
                SessionStore.clearSession(account.getAccountId());
                shouldRefreshToken.set(true);
                if (ctx.getLog() != null)
                    ctx.getLog().info("[qqbot:" + account.getAccountId() + "] Error " + code + ", will re-identify");
            } else if (code >= 4900 && code <= 4913) {
                state.sessionId = null;
                state.lastSeq = null;
                SessionStore.clearSession(account.getAccountId());
                shouldRefreshToken.set(true);
                if (ctx.getLog() != null)
                    ctx.getLog().info("[qqbot:" + account.getAccountId() + "] Internal error " + code + ", will re-identify");
            }

            // 快速断开检测：连接存活时间过短则累计次数，超过阈值则下一轮用 RATE_LIMIT_DELAY_MS 避免频繁重连
            long connTime = lastConnectTime.get();
            long duration = connTime > 0 ? System.currentTimeMillis() - connTime : 0;
            if (duration < QUICK_DISCONNECT_THRESHOLD_MS && connTime > 0) {
                quickDisconnectCount[0]++;
                if (ctx.getLog() != null)
                    ctx.getLog().info("[qqbot:" + account.getAccountId() + "] Quick disconnect (" + duration + "ms), count: " + quickDisconnectCount[0]);
                if (quickDisconnectCount[0] >= MAX_QUICK_DISCONNECT_COUNT) {
                    if (ctx.getLog() != null)
                        ctx.getLog().error("[qqbot:" + account.getAccountId() + "] Too many quick disconnects. Check AppID/Secret and bot permissions.");
                    quickDisconnectCount[0] = 0;
                    nextReconnectDelayMs[0] = RATE_LIMIT_DELAY_MS;
                }
            } else {
                quickDisconnectCount[0] = 0;
            }
        };

        while (!ctx.isAborted()) {
            try {
                if (shouldRefreshToken.get()) {
                    if (ctx.getLog() != null)
                        ctx.getLog().info("[qqbot:" + account.getAccountId() + "] Refreshing token...");
                    Api.clearTokenCache(account.getAppId());
                    shouldRefreshToken.set(false);
                }

                String token = Api.getAccessToken(account.getAppId(), account.getClientSecret());
                if (ctx.getLog() != null)
                    ctx.getLog().info("[qqbot:" + account.getAccountId() + "] Access token obtained");
                String gatewayUrl = Api.getGatewayUrl(token);
                if (ctx.getLog() != null)
                    ctx.getLog().info("[qqbot:" + account.getAccountId() + "] Connecting to " + gatewayUrl);

                client = new QQGatewayClient(URI.create(gatewayUrl), ctx, token, state, onSeqUpdate, null);
                // onClose 里需要唤醒主循环，因此包装一层再 notify
                client.setOnCloseCallback((code, reason) -> {
                    onClose.onClose(code, reason);
                    synchronized (runGatewayLoop) {
                        runGatewayLoop.notifyAll();
                    }
                });
                client.setReconnectScheduler(delayMs -> nextReconnectDelayMs[0] = delayMs);
                client.connectBlocking();
                lastConnectTime.set(System.currentTimeMillis());
                reconnectAttempts = 0;

                Api.startBackgroundTokenRefresh(account.getAppId(), account.getClientSecret(), null);

                // 连接存活期间在此等待；onClose 会 notify，避免忙等
                synchronized (runGatewayLoop) {
                    while (client.isOpen() && !ctx.isAborted()) {
                        try {
                            runGatewayLoop.wait(5000);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                }

                if (client != null) {
                    client.closeBlocking();
                    client = null;
                }
                Api.stopBackgroundTokenRefresh(account.getAppId());
                KnownUsers.flushKnownUsers();

            } catch (Exception e) {
                if (ctx.getLog() != null)
                    ctx.getLog().error("[qqbot:" + account.getAccountId() + "] Connection failed: " + e.getMessage());
                if (ctx.getCallbacks() != null) ctx.getCallbacks().onError(e);
            }

            if (ctx.isAborted() || doNotReconnect.get()) break;

            reconnectAttempts++;
            if (reconnectAttempts >= MAX_RECONNECT_ATTEMPTS) {
                if (ctx.getLog() != null)
                    ctx.getLog().error("[qqbot:" + account.getAccountId() + "] Max reconnect attempts reached");
                break;
            }

            // 优先使用 ReconnectScheduler 建议的延迟（如 4008 的 60s、op9 的 3s），否则用递增表
            int delay = nextReconnectDelayMs[0] > 0 ? (int) nextReconnectDelayMs[0] : RECONNECT_DELAYS[Math.min(reconnectAttempts - 1, RECONNECT_DELAYS.length - 1)];
            nextReconnectDelayMs[0] = -1;
            if (ctx.getLog() != null)
                ctx.getLog().info("[qqbot:" + account.getAccountId() + "] Reconnecting in " + delay + "ms (attempt " + reconnectAttempts + ")");
            try {
                Thread.sleep(delay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        if (client != null) client.closeBlocking();
        Api.stopBackgroundTokenRefresh(account.getAppId());
        KnownUsers.flushKnownUsers();
    }

    /**
     * 仅鉴权并获取 Gateway URL，不建立 WebSocket。成功后通过 callbacks.onReady 传入包含 url 的 Map，适用于只需 URL 的场景。
     */
    public static void startGatewayUrlOnly(GatewayContext ctx) {
        ResolvedQQBotAccount account = ctx.getAccount();
        if (account == null || account.getAppId() == null || account.getAppId().isEmpty()
                || account.getClientSecret() == null || account.getClientSecret().isEmpty()) {
            throw new IllegalArgumentException("QQBot not configured (missing appId or clientSecret)");
        }
        try {
            String token = Api.getAccessToken(account.getAppId(), account.getClientSecret());
            String gatewayUrl = Api.getGatewayUrl(token);
            if (ctx.getLog() != null)
                ctx.getLog().info("[qqbot:" + account.getAccountId() + "] Gateway URL: " + gatewayUrl);
            if (ctx.getCallbacks() != null) ctx.getCallbacks().onReady(java.util.Map.of("url", gatewayUrl));
        } catch (Exception e) {
            if (ctx.getCallbacks() != null) ctx.getCallbacks().onError(e);
            else if (ctx.getLog() != null) ctx.getLog().error("[qqbot] startGatewayUrlOnly error: " + e.getMessage());
            throw new RuntimeException("startGatewayUrlOnly failed", e);
        }
    }

    // ---------- 发送：回复 / 媒体 / 定时 ----------

    /**
     * 主动发送消息（使用默认账号）。未设置默认账号时返回错误。
     */
    public OutboundResult sendProactiveMessage(String to, String text) {
        ResolvedQQBotAccount account = context.getAccount();
        if (account == null)
            return OutboundResult.error("No default account. Call Gateway.setDefaultAccount(account) or use sendProactiveMessage(account, to, text).");
        return Outbound.sendProactiveMessage(account, to, text);
    }

    /**
     * @param to        被动回复消息（使用默认账号）。未设置默认账号时返回错误。
     * @param replyToId 需 replyToId，同一消息 1 小时内最多回复 4 次，超限或超期会降级为主动消息。
     */
    public OutboundResult sendReplyMessage(String to, String text, String replyToId) {
        OutboundContext ctx = new OutboundContext();
        ctx.setAccount(context.getAccount());
        ctx.setTo(to);
        ctx.setText(text != null ? text : "");
        ctx.setReplyToId(replyToId);
        return Outbound.sendText(ctx);
    }

    /**
     * 发送富媒体（指定账号）（图片/语音/视频/文件）。根据 mediaUrl 类型自动选择接口。
     */
    public OutboundResult sendMedia(String to, String mediaUrl, String replyToId, String caption) {
        MediaOutboundContext ctx = new MediaOutboundContext();
        ctx.setAccount(context.getAccount());
        ctx.setTo(to);
        ctx.setMediaUrl(mediaUrl);
        ctx.setReplyToId(replyToId);
        ctx.setText(caption != null ? caption : "");
        return Outbound.sendMedia(ctx);
    }

    /**
     * 发送定时/提醒消息（使用默认账号）。未设置默认账号时返回错误。
     */
    public OutboundResult sendCronMessage(String to, String message) {
        return Outbound.sendCronMessage(context.getAccount(), to, message);
    }
}
