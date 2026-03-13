package qqbot.sdk.gateway;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;
import qqbot.sdk.known_users.KnownUsers;
import qqbot.sdk.types.C2CMessageEvent;
import qqbot.sdk.types.GroupMessageEvent;
import qqbot.sdk.types.GuildMessageEvent;
import qqbot.sdk.types.WSPayload;
import qqbot.sdk.utils.QQFaceTags;

import java.net.URI;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * QQ 机器人 Gateway WebSocket 客户端。
 * <p>
 * 负责实现与 QQ Gateway 的完整协议：Hello（op=10）、Identify/Resume、心跳（op=1/11）、事件分发（op=0）、会话失效（op=9）等，
 * 并在上层 {@link GatewayContext} 的基础上，将事件转换为 {@link InboundMessageEvent} 提交给 {@link GatewayMessageHandler}。
 * <p>
 * 若在 {@link GatewayContext} 上开启附件下载与语音转写（{@link GatewayContext#setEnableAttachmentDownloadAndStt(boolean)}），
 * 则在消息进入 handler 之前会通过 {@link InboundMessageProcessor#process} 先富化内容，使 handler 看到的内容是「原文 + 语音转写 + 附件说明」。
 */
public class QQGatewayClient extends WebSocketClient {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(SerializationFeature.FAIL_ON_EMPTY_BEANS, false)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    /**
     * 连接上下文：账号、日志、回调、消息处理器、abort 标记等
     */
    private final GatewayContext ctx;
    /**
     * 当前使用的 access_token，Identify/Resume 时以 "QQBot " 前缀发送
     */
    private final String accessToken;
    /**
     * 连接状态：sessionId、lastSeq、intentLevelIndex、lastSuccessfulIntentLevel，由外部与 onSeqUpdate 持久化
     */
    private final GatewayConnectionState state;
    /**
     * 每次收到带 s 的消息或 READY/RESUMED 时调用，用于持久化 lastSeq
     */
    private final Runnable onSeqUpdate;
    private final HeartbeatAck heartbeatAck;
    private ScheduledExecutorService heartbeatExecutor;
    private ScheduledFuture<?> heartbeatTask;
    /**
     * 若设置了 messageHandler 则使用队列异步处理（同用户串行、跨用户并行），否则直接同步派发
     */
    private final GatewayMessageQueue messageQueue;

    public QQGatewayClient(URI serverUri, GatewayContext ctx, String accessToken,
                           GatewayConnectionState state, Runnable onSeqUpdate,
                           HeartbeatAck heartbeatAck) {
        super(serverUri);
        this.ctx = ctx;
        this.accessToken = accessToken;
        this.state = state;
        this.onSeqUpdate = onSeqUpdate;
        this.heartbeatAck = heartbeatAck;
        if (ctx.getMessageHandler() != null) {
            GatewayContext.GatewayQueueConfig qc = ctx.getQueueConfig();
            this.messageQueue = qc != null
                    ? new GatewayMessageQueue(ctx, qc.getPerUserQueueSize(), qc.getMessageQueueSize(), qc.getMaxConcurrentUsers())
                    : new GatewayMessageQueue(ctx);
        } else {
            this.messageQueue = null;
        }
    }

    /**
     * 心跳 ACK 回调（op=11 时触发），可用于统计或调试
     */
    public interface HeartbeatAck {
        void onHeartbeatAck();
    }

    /**
     * 连接关闭时回调，参数为关闭码与原因
     */
    public interface OnCloseCallback {
        void onClose(int code, String reason);
    }

    /**
     * 建议下次重连延迟。用于限流（4008 建议 60s）或 Invalid Session（op=9 建议 3s）后由外部重连循环延长等待时间。
     */
    public interface ReconnectScheduler {
        void suggestReconnectDelayMs(int delayMs);
    }

    private OnCloseCallback onCloseCallback;
    private ReconnectScheduler reconnectScheduler;

    public void setOnCloseCallback(OnCloseCallback onCloseCallback) {
        this.onCloseCallback = onCloseCallback;
    }

    public void setReconnectScheduler(ReconnectScheduler reconnectScheduler) {
        this.reconnectScheduler = reconnectScheduler;
    }

    @Override
    public void onOpen(ServerHandshake handshake) {
        if (ctx.getLog() != null) {
            ctx.getLog().info("[qqbot:" + ctx.getAccount().getAccountId() + "] WebSocket connected");
        }
    }

    /**
     * 收到服务端一条 WebSocket 文本消息。解析为 WSPayload（op, d, s, t），先更新 lastSeq 并触发 onSeqUpdate，再按 op 分发。
     */
    @Override
    public void onMessage(String message) {
        try {
            WSPayload payload = MAPPER.readValue(message, WSPayload.class);
            int op = payload.getOp();
            Object d = payload.getD();
            Integer s = payload.getS();
            String t = payload.getT();

            // 任意带 s 的消息都更新 lastSeq，便于 Resume 时使用
            if (s != null) {
                state.lastSeq = s.longValue();
                if (onSeqUpdate != null) onSeqUpdate.run();
            }

            if (ctx.getLog() != null) {
                ctx.getLog().debug("[qqbot:" + ctx.getAccount().getAccountId() + "] Received op=" + op + " t=" + t);
            }

            switch (op) {
                case 10: // Hello：服务端通知连接就绪，携带 heartbeat_interval
                    handleHello(d);
                    break;
                case 0: // Dispatch：事件推送（READY / RESUMED / C2C_MESSAGE_CREATE / AT_MESSAGE_CREATE / DIRECT_MESSAGE_CREATE / GROUP_AT_MESSAGE_CREATE）
                    handleDispatch(t, d);
                    break;
                case 11: // Heartbeat ACK：心跳应答
                    if (ctx.getLog() != null) {
                        ctx.getLog().info("[qqbot:" + ctx.getAccount().getAccountId() + "] Heartbeat ACK");
                    }
                    if (heartbeatAck != null) heartbeatAck.onHeartbeatAck();
                    break;
                case 7: // Reconnect：服务端要求客户端断开并重新连接
                    if (ctx.getLog() != null) {
                        ctx.getLog().info("[qqbot:" + ctx.getAccount().getAccountId() + "] Server requested reconnect");
                    }
                    closeBlocking();
                    break;
                case 9: // Invalid Session：会话无效，d 为 boolean 表示是否可 Resume；不可用时需清 session、可选降级 intents、建议 3s 后重连
                    handleInvalidSession(d);
                    break;
                default:
                    break;
            }
        } catch (Exception e) {
            if (ctx.getLog() != null)
                ctx.getLog().error("[qqbot:" + ctx.getAccount().getAccountId() + "] Message parse error: " + e.getMessage());
        }
    }

    /**
     * 处理 op=10 Hello。从 d.heartbeat_interval 读取心跳间隔（毫秒），若有 session_id 与 lastSeq 则发送 Resume，否则发送 Identify；然后启动定时心跳。
     */
    @SuppressWarnings("unchecked")
    private void handleHello(Object d) {
        if (ctx.getLog() != null) ctx.getLog().info("[qqbot:" + ctx.getAccount().getAccountId() + "] Hello received");
        int interval = 30000;
        if (d instanceof Map) {
            Object v = ((Map<?, ?>) d).get("heartbeat_interval");
            if (v instanceof Number) interval = ((Number) v).intValue();
        }

        if (state.sessionId != null && state.lastSeq != null) {
            if (ctx.getLog() != null)
                ctx.getLog().info("[qqbot:" + ctx.getAccount().getAccountId() + "] Attempting to resume session " + state.sessionId);
            sendResume();
        } else {
            GatewayIntents.IntentLevel level = GatewayIntents.INTENT_LEVELS[Math.min(state.intentLevelIndex, GatewayIntents.INTENT_LEVELS.length - 1)];
            if (ctx.getLog() != null)
                ctx.getLog().info("[qqbot:" + ctx.getAccount().getAccountId() + "] Sending identify with intents: " + level.intents + " (" + level.description + ")");
            sendIdentify();
        }

        startHeartbeat(interval);
    }

    /**
     * 发送 op=2 Identify。payload：token（QQBot + accessToken）、intents（当前权限级别）、shard [0,1]。
     */
    private void sendIdentify() {
        GatewayIntents.IntentLevel level = GatewayIntents.INTENT_LEVELS[Math.min(state.intentLevelIndex, GatewayIntents.INTENT_LEVELS.length - 1)];
        ObjectNode root = MAPPER.createObjectNode();
        root.put("op", 2);
        ObjectNode data = MAPPER.createObjectNode();
        data.put("token", "QQBot " + accessToken);
        data.put("intents", level.intents);
        data.putArray("shard").add(0).add(1);
        root.set("d", data);
        try {
            send(MAPPER.writeValueAsString(root));
        } catch (JsonProcessingException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * 发送 op=6 Resume。payload：token、session_id、seq（lastSeq，用于断线重连后恢复事件流）。
     */
    private void sendResume() {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("op", 6);
        ObjectNode data = MAPPER.createObjectNode();
        data.put("token", "QQBot " + accessToken);
        data.put("session_id", state.sessionId);
        data.put("seq", state.lastSeq != null ? state.lastSeq : 0);
        root.set("d", data);
        try {
            send(MAPPER.writeValueAsString(root));
        } catch (JsonProcessingException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * 按给定间隔（毫秒）启动定时心跳：固定周期发送 op=1，d 为当前 lastSeq（或 0）。连接关闭或 abort 时由 stopHeartbeat 停止。
     */
    private void startHeartbeat(int intervalMs) {
        stopHeartbeat();
        heartbeatExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "qqbot-heartbeat");
            t.setDaemon(true);
            return t;
        });
        heartbeatTask = heartbeatExecutor.scheduleAtFixedRate(() -> {
            if (!isOpen() || ctx.isAborted()) return;
            try {
                ObjectNode msg = MAPPER.createObjectNode();
                msg.put("op", 1);
                msg.put("d", state.lastSeq != null ? state.lastSeq : 0);
                send(MAPPER.writeValueAsString(msg));
                if (ctx.getLog() != null) {
                    ctx.getLog().debug("[qqbot:" + ctx.getAccount().getAccountId() + "] Heartbeat sent");
                }
            } catch (Exception e) {
                if (ctx.getLog() != null) ctx.getLog().error("[qqbot] Heartbeat error: " + e.getMessage());
            }
        }, intervalMs, intervalMs, TimeUnit.MILLISECONDS);
    }

    private void stopHeartbeat() {
        if (heartbeatTask != null) {
            heartbeatTask.cancel(false);
            heartbeatTask = null;
        }
        if (heartbeatExecutor != null) {
            heartbeatExecutor.shutdown();
            heartbeatExecutor = null;
        }
    }

    /**
     * 处理 op=0 Dispatch。根据事件名 t 分支：READY（保存 session_id、记录成功 intent、onReady、onSeqUpdate）、RESUMED（onSeqUpdate）、
     * C2C_MESSAGE_CREATE / AT_MESSAGE_CREATE / DIRECT_MESSAGE_CREATE / GROUP_AT_MESSAGE_CREATE 转为 InboundMessageEvent 并交付消息处理器。
     */
    @SuppressWarnings("unchecked")
    private void handleDispatch(String t, Object d) {
        if (t == null) return;
        if ("READY".equals(t)) {
            if (d instanceof Map) {
                Object sid = ((Map<?, ?>) d).get("session_id");
                if (sid != null) state.sessionId = sid.toString();
            }
            state.lastSuccessfulIntentLevel = state.intentLevelIndex;
            if (ctx.getLog() != null) {
                GatewayIntents.IntentLevel level = GatewayIntents.INTENT_LEVELS[Math.min(state.intentLevelIndex, GatewayIntents.INTENT_LEVELS.length - 1)];
                ctx.getLog().info("[qqbot:" + ctx.getAccount().getAccountId() + "] Ready with " + level.description + ", session: " + state.sessionId);
            }
            if (onSeqUpdate != null) onSeqUpdate.run();
            if (ctx.getCallbacks() != null) ctx.getCallbacks().onReady(d);
        } else if ("RESUMED".equals(t)) {
            if (ctx.getLog() != null)
                ctx.getLog().info("[qqbot:" + ctx.getAccount().getAccountId() + "] Session resumed");
            if (onSeqUpdate != null) onSeqUpdate.run();
        } else if ("C2C_MESSAGE_CREATE".equals(t) && d != null) {
            enqueueC2C(d);
        } else if ("AT_MESSAGE_CREATE".equals(t) && d != null) {
            enqueueGuild(d);
        } else if ("DIRECT_MESSAGE_CREATE".equals(t) && d != null) {
            enqueueDirect(d);
        } else if ("GROUP_AT_MESSAGE_CREATE".equals(t) && d != null) {
            enqueueGroup(d);
        }
    }

    /**
     * 处理 C2C 私聊消息（事件名 C2C_MESSAGE_CREATE）。解析为 C2CMessageEvent，记录已知用户（P1-3），构造 InboundMessageEvent 并交付消息处理器。
     */
    private void enqueueC2C(Object d) {
        try {
            C2CMessageEvent ev = MAPPER.convertValue(d, C2CMessageEvent.class);
            if (ev.getAuthor() == null) return;
            String openid = ev.getAuthor().getUserOpenid();
            if (openid == null) openid = ev.getAuthor().getId();
            KnownUsers.recordKnownUser(openid, "c2c", null, null, ctx.getAccount().getAccountId());
            String content = QQFaceTags.parseFaceTags(ev.getContent());
            String refMsgIdx = null;
            String msgIdx = null;
            if (ev.getMessageScene() != null && ev.getMessageScene().getExt() != null) {
                RefIndices ri = parseRefIndices(ev.getMessageScene().getExt());
                refMsgIdx = ri.refMsgIdx;
                msgIdx = ri.msgIdx;
            }
            InboundMessageEvent event = new InboundMessageEvent("c2c", openid, null, content, ev.getId(), ev.getTimestamp(), null, null, null, ev.getAttachments(), null, null, refMsgIdx, msgIdx);
            enqueueOrDispatch(event);
        } catch (Exception e) {
            if (ctx.getLog() != null) ctx.getLog().error("[qqbot] C2C parse error: " + e.getMessage());
        }
    }

    /**
     * 处理频道 @ 消息（事件名 AT_MESSAGE_CREATE）。解析为 GuildMessageEvent，记录已知用户，构造 InboundMessageEvent（type=guild，带 channelId/guildId）并交付。
     */
    private void enqueueGuild(Object d) {
        try {
            GuildMessageEvent ev = MAPPER.convertValue(d, GuildMessageEvent.class);
            String authorId = ev.getAuthor() != null ? ev.getAuthor().getId() : null;
            String username = ev.getAuthor() != null ? ev.getAuthor().getUsername() : null;
            if (authorId != null) {
                KnownUsers.recordKnownUser(authorId, "c2c", username, null, ctx.getAccount().getAccountId());
            }
            String content = QQFaceTags.parseFaceTags(ev.getContent());
            String refMsgIdx = null;
            String msgIdx = null;
            if (ev.getMessageScene() != null && ev.getMessageScene().getExt() != null) {
                RefIndices ri = parseRefIndices(ev.getMessageScene().getExt());
                refMsgIdx = ri.refMsgIdx;
                msgIdx = ri.msgIdx;
            }
            InboundMessageEvent event = new InboundMessageEvent("guild", authorId, username, content, ev.getId(), ev.getTimestamp(), ev.getChannelId(), ev.getGuildId(), null, ev.getAttachments(), null, null, refMsgIdx, msgIdx);
            enqueueOrDispatch(event);
        } catch (Exception e) {
            if (ctx.getLog() != null) ctx.getLog().error("[qqbot] Guild parse error: " + e.getMessage());
        }
    }

    /**
     * 处理频道私信（事件名 DIRECT_MESSAGE_CREATE）。解析为 GuildMessageEvent，记录已知用户，构造 InboundMessageEvent（type=dm，带 guildId）并交付。
     */
    private void enqueueDirect(Object d) {
        try {
            GuildMessageEvent ev = MAPPER.convertValue(d, GuildMessageEvent.class);
            String authorId = ev.getAuthor() != null ? ev.getAuthor().getId() : null;
            String username = ev.getAuthor() != null ? ev.getAuthor().getUsername() : null;
            if (authorId != null) {
                KnownUsers.recordKnownUser(authorId, "c2c", username, null, ctx.getAccount().getAccountId());
            }
            String content = QQFaceTags.parseFaceTags(ev.getContent());
            String refMsgIdx = null;
            String msgIdx = null;
            if (ev.getMessageScene() != null && ev.getMessageScene().getExt() != null) {
                RefIndices ri = parseRefIndices(ev.getMessageScene().getExt());
                refMsgIdx = ri.refMsgIdx;
                msgIdx = ri.msgIdx;
            }
            InboundMessageEvent event = new InboundMessageEvent("dm", authorId, username, content, ev.getId(), ev.getTimestamp(), null, ev.getGuildId(), null, ev.getAttachments(), null, null, refMsgIdx, msgIdx);
            enqueueOrDispatch(event);
        } catch (Exception e) {
            if (ctx.getLog() != null) ctx.getLog().error("[qqbot] Direct parse error: " + e.getMessage());
        }
    }

    /**
     * 处理群 @ 消息（事件名 GROUP_AT_MESSAGE_CREATE）。解析为 GroupMessageEvent，以 member_openid + group_openid 记录已知用户，构造 InboundMessageEvent（type=group，带 groupOpenid）并交付。
     */
    private void enqueueGroup(Object d) {
        try {
            GroupMessageEvent ev = MAPPER.convertValue(d, GroupMessageEvent.class);
            String memberOpenid = ev.getAuthor() != null ? ev.getAuthor().getMemberOpenid() : null;
            if (memberOpenid != null && ev.getGroupOpenid() != null) {
                KnownUsers.recordKnownUser(memberOpenid, "group", null, ev.getGroupOpenid(), ctx.getAccount().getAccountId());
            }
            String content = QQFaceTags.parseFaceTags(ev.getContent());
            String refMsgIdx = null;
            String msgIdx = null;
            if (ev.getMessageScene() != null && ev.getMessageScene().getExt() != null) {
                RefIndices ri = parseRefIndices(ev.getMessageScene().getExt());
                refMsgIdx = ri.refMsgIdx;
                msgIdx = ri.msgIdx;
            }
            InboundMessageEvent event = new InboundMessageEvent("group", memberOpenid, null, content, ev.getId(), ev.getTimestamp(), null, null, ev.getGroupOpenid(), ev.getAttachments(), null, null, refMsgIdx, msgIdx);
            enqueueOrDispatch(event);
        } catch (Exception e) {
            if (ctx.getLog() != null) ctx.getLog().error("[qqbot] Group parse error: " + e.getMessage());
        }
    }

    /**
     * 有队列则入队异步处理（含 InputNotify），否则同步派发。
     */
    private void enqueueOrDispatch(InboundMessageEvent event) {
        if (messageQueue != null) {
            messageQueue.enqueue(event);
        } else {
            dispatchMessage(event);
        }
    }

    /**
     * 将已构造的 InboundMessageEvent 交给 ctx 中的 GatewayMessageHandler 处理。
     */
    private void dispatchMessage(InboundMessageEvent event) {
        GatewayMessageHandler handler = ctx.getMessageHandler();
        if (handler != null) {
            try {
                handler.onMessage(ctx, event);
            } catch (Exception e) {
                if (ctx.getLog() != null) ctx.getLog().error("[qqbot] Message handler error: " + e.getMessage());
            }
        }
    }

    private static final class RefIndices {
        final String refMsgIdx;
        final String msgIdx;

        RefIndices(String refMsgIdx, String msgIdx) {
            this.refMsgIdx = refMsgIdx;
            this.msgIdx = msgIdx;
        }
    }

    /**
     * 从 message_scene.ext 数组中解析引用索引。
     * ext 示例: ["", "ref_msg_idx=REFIDX_xxx", "msg_idx=REFIDX_yyy"]
     */
    private static RefIndices parseRefIndices(java.util.List<String> ext) {
        if (ext == null || ext.isEmpty()) return new RefIndices(null, null);
        String refMsgIdx = null;
        String msgIdx = null;
        for (String item : ext) {
            if (item == null) continue;
            if (item.startsWith("ref_msg_idx=")) {
                refMsgIdx = item.substring("ref_msg_idx=".length());
            } else if (item.startsWith("msg_idx=")) {
                msgIdx = item.substring("msg_idx=".length());
            }
        }
        return new RefIndices(refMsgIdx, msgIdx);
    }

    /**
     * 处理 op=9 Invalid Session。d 为 boolean：true 表示可尝试 Resume，false 表示需清空 session（并清除持久化）、可选升级 intentLevelIndex 降级权限后重新 Identify。无论何种情况均建议 3s 后重连并关闭当前连接。
     */
    @SuppressWarnings("unchecked")
    private void handleInvalidSession(Object d) {
        boolean canResume = Boolean.TRUE.equals(d);
        GatewayIntents.IntentLevel level = GatewayIntents.INTENT_LEVELS[Math.min(state.intentLevelIndex, GatewayIntents.INTENT_LEVELS.length - 1)];
        if (ctx.getLog() != null)
            ctx.getLog().error("[qqbot:" + ctx.getAccount().getAccountId() + "] Invalid session (" + level.description + "), can resume: " + canResume);
        if (!canResume) {
            state.sessionId = null;
            state.lastSeq = null;
            qqbot.sdk.session_store.SessionStore.clearSession(ctx.getAccount().getAccountId());
            if (state.intentLevelIndex < GatewayIntents.INTENT_LEVELS.length - 1) {
                state.intentLevelIndex++;
                GatewayIntents.IntentLevel next = GatewayIntents.INTENT_LEVELS[state.intentLevelIndex];
                if (ctx.getLog() != null)
                    ctx.getLog().info("[qqbot:" + ctx.getAccount().getAccountId() + "] Downgrading intents to: " + next.description);
            }
        }
        if (reconnectScheduler != null) reconnectScheduler.suggestReconnectDelayMs(3000);
        closeBlocking();
    }

    /**
     * 关闭连接并停止心跳（Reconnect 或 Invalid Session 后由外部重连循环重新建连）。
     */
    @Override
    public void closeBlocking() {
        stopHeartbeat();
        if (messageQueue != null) messageQueue.shutdown();
        close();
    }

    /**
     * WebSocket 关闭时调用。停止心跳；若关闭码为 4008（限流）则建议 60 秒后再重连；最后触发 onCloseCallback。
     */
    @Override
    public void onClose(int code, String reason, boolean remote) {
        stopHeartbeat();
        if (ctx.getLog() != null)
            ctx.getLog().info("[qqbot:" + ctx.getAccount().getAccountId() + "] WebSocket closed: " + code + " " + reason);
        if (code == 4008 && reconnectScheduler != null) reconnectScheduler.suggestReconnectDelayMs(60000);
        if (onCloseCallback != null) onCloseCallback.onClose(code, reason);
    }

    @Override
    public void onError(Exception ex) {
        if (ctx.getLog() != null)
            ctx.getLog().error("[qqbot:" + ctx.getAccount().getAccountId() + "] WebSocket error: " + ex.getMessage());
        if (ctx.getCallbacks() != null) ctx.getCallbacks().onError(ex);
    }
}
