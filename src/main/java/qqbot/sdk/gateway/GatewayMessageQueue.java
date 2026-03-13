package qqbot.sdk.gateway;

import qqbot.sdk.api.Api;
import qqbot.sdk.types.ResolvedQQBotAccount;

import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 按用户并发的消息队列：同用户串行、跨用户并行，带单用户/全局容量上限与溢出丢弃。
 * 处理前对 C2C 消息发送「正在输入」提示（sendC2CInputNotify），再调用 {@link GatewayMessageHandler#onMessage}。
 */
public class GatewayMessageQueue {

    private static final int DEFAULT_PER_USER_QUEUE_SIZE = 20;
    private static final int DEFAULT_MESSAGE_QUEUE_SIZE = 1000;
    private static final int DEFAULT_MAX_CONCURRENT_USERS = 10;
    private static final int INPUT_NOTIFY_SECONDS = 60;

    private final GatewayContext ctx;
    private final int perUserQueueSize;
    private final int messageQueueSize;
    private final int maxConcurrentUsers;

    private final ConcurrentHashMap<String, BlockingQueue<InboundMessageEvent>> userQueues = new ConcurrentHashMap<>();
    private final Set<String> activeUsers = ConcurrentHashMap.newKeySet();
    private final AtomicLong totalEnqueued = new AtomicLong(0);
    private volatile ExecutorService executor;
    private volatile boolean shutdown;

    public GatewayMessageQueue(GatewayContext ctx) {
        this(ctx, DEFAULT_PER_USER_QUEUE_SIZE, DEFAULT_MESSAGE_QUEUE_SIZE, DEFAULT_MAX_CONCURRENT_USERS);
    }

    public GatewayMessageQueue(GatewayContext ctx, int perUserQueueSize, int messageQueueSize, int maxConcurrentUsers) {
        this.ctx = ctx;
        this.perUserQueueSize = Math.max(1, perUserQueueSize);
        this.messageQueueSize = Math.max(1, messageQueueSize);
        this.maxConcurrentUsers = Math.max(1, maxConcurrentUsers);
        this.executor = Executors.newFixedThreadPool(this.maxConcurrentUsers, r -> {
            Thread t = new Thread(r, "qqbot-msg-" + System.identityHashCode(this));
            t.setDaemon(true);
            return t;
        });
    }

    /**
     * 将消息入队；若该用户未在处理则提交消费任务。单用户队列满时丢弃最旧一条并打日志。
     */
    public void enqueue(InboundMessageEvent event) {
        if (event == null || shutdown) return;
        GatewayMessageHandler handler = ctx.getMessageHandler();
        if (handler == null) return;

        String peerId = getPeerId(event);
        BlockingQueue<InboundMessageEvent> queue = userQueues.computeIfAbsent(peerId, k -> new LinkedBlockingQueue<>());

        if (queue.size() >= perUserQueueSize) {
            InboundMessageEvent dropped = queue.poll();
            if (ctx.getLog() != null)
                ctx.getLog().error("[qqbot:" + ctx.getAccount().getAccountId() + "] Per-user queue full for " + peerId + ", dropping oldest message " + (dropped != null ? dropped.getMessageId() : ""));
        }
        queue.offer(event);
        long total = totalEnqueued.incrementAndGet();
        if (total > messageQueueSize && ctx.getLog() != null)
            ctx.getLog().error("[qqbot:" + ctx.getAccount().getAccountId() + "] Global queue limit reached (" + total + "), message from " + peerId + " may be delayed");

        if (activeUsers.add(peerId)) {
            try {
                executor.submit(() -> drainUserQueue(peerId));
            } catch (RejectedExecutionException e) {
                activeUsers.remove(peerId);
                if (ctx.getLog() != null) ctx.getLog().error("[qqbot] Message queue rejected: " + e.getMessage());
            }
        }
    }

    private static String getPeerId(InboundMessageEvent event) {
        if (event == null) return "unknown";
        if ("guild".equals(event.getType()))
            return "guild:" + (event.getChannelId() != null ? event.getChannelId() : "unknown");
        if ("group".equals(event.getType()))
            return "group:" + (event.getGroupOpenid() != null ? event.getGroupOpenid() : "unknown");
        return "dm:" + (event.getSenderId() != null ? event.getSenderId() : "unknown");
    }

    /**
     * 处理指定用户队列中的消息（串行）
     *
     * @param peerId
     */
    private void drainUserQueue(String peerId) {
        BlockingQueue<InboundMessageEvent> queue = userQueues.get(peerId);
        if (queue == null) {
            activeUsers.remove(peerId);
            return;
        }
        try {
            ResolvedQQBotAccount account = ctx.getAccount();
            GatewayMessageHandler handler = ctx.getMessageHandler();
            if (handler == null) return;
            while (!shutdown && !ctx.isAborted()) {
                InboundMessageEvent event = queue.poll();
                if (event == null) break;
                totalEnqueued.decrementAndGet();
                try {
                    if ("c2c".equals(event.getType()) && event.getSenderId() != null) {
                        sendInputNotifyOnce(account, event.getSenderId(), event.getMessageId());
                    }
                    InboundMessageEvent toDispatch = event;
                    if (ctx.isEnableAttachmentDownloadAndStt()) {
                        ProcessedInboundContent processed = new InboundMessageProcessor().process(ctx, event);
                        toDispatch = new InboundMessageEvent(
                                event.getType(), event.getSenderId(), event.getSenderName(), event.getRawContent(),
                                event.getMessageId(), event.getTimestamp(), event.getChannelId(), event.getGuildId(),
                                event.getGroupOpenid(), event.getAttachments(),
                                processed.getResolvedContent(), processed.getAttachmentLocalPaths(),
                                event.getRefMsgIdx(), event.getMsgIdx());
                    }
                    handler.onMessage(ctx, toDispatch);
                } catch (Exception e) {
                    if (ctx.getLog() != null) ctx.getLog().error("[qqbot] Message handler error: " + e.getMessage());
                }
            }
        } finally {
            userQueues.remove(peerId);
            activeUsers.remove(peerId);
            scheduleNextDrain();
        }
    }

    private void sendInputNotifyOnce(ResolvedQQBotAccount account, String openid, String msgId) {
        try {
            String token = Api.getAccessToken(account.getAppId(), account.getClientSecret());
            Api.sendC2CInputNotify(token, openid, msgId, INPUT_NOTIFY_SECONDS);
            if (ctx.getLog() != null)
                ctx.getLog().debug("[qqbot:" + account.getAccountId() + "] Sent input notify to " + openid);
        } catch (Exception e) {
            String msg = e.getMessage() != null ? e.getMessage() : "";
            if (msg.contains("token") || msg.contains("401") || msg.contains("11244")) {
                try {
                    Api.clearTokenCache(account.getAppId());
                    String token = Api.getAccessToken(account.getAppId(), account.getClientSecret());
                    Api.sendC2CInputNotify(token, openid, msgId, INPUT_NOTIFY_SECONDS);
                } catch (Exception e2) {
                    if (ctx.getLog() != null)
                        ctx.getLog().error("[qqbot] sendC2CInputNotify retry error: " + e2.getMessage());
                }
            } else if (ctx.getLog() != null) {
                ctx.getLog().error("[qqbot] sendC2CInputNotify error: " + msg);
            }
        }
    }

    private void scheduleNextDrain() {
        if (shutdown || ctx.isAborted()) return;
        for (ConcurrentHashMap.Entry<String, BlockingQueue<InboundMessageEvent>> e : userQueues.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            String peerId = e.getKey();
            if (activeUsers.add(peerId)) {
                try {
                    executor.submit(() -> drainUserQueue(peerId));
                } catch (RejectedExecutionException ignored) {
                    activeUsers.remove(peerId);
                }
                break;
            }
        }
    }

    /**
     * 关闭队列：不再接受新任务，已提交的 drain 会执行完。
     */
    public void shutdown() {
        shutdown = true;
        if (executor != null) {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS))
                    executor.shutdownNow();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                executor.shutdownNow();
            }
            executor = null;
        }
    }
}
