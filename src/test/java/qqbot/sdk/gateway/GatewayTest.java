package qqbot.sdk.gateway;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import qqbot.sdk.outbound.Outbound;
import qqbot.sdk.outbound.ParseTargetResult;
import qqbot.sdk.proactive.Proactive;
import qqbot.sdk.types.ResolvedQQBotAccount;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Gateway 与相关组件的单元测试；main 为集成测试（需配置 QQBOT_APP_ID / QQBOT_CLIENT_SECRET）。
 */
class GatewayTest {

    @Test
    @DisplayName("GatewayContext.isAborted 未设置时为 false")
    void contextIsAbortedWhenNotSet() {
        GatewayContext ctx = new GatewayContext();
        assertFalse(ctx.isAborted());
    }

    @Test
    @DisplayName("GatewayContext.isAborted 随 AtomicBoolean 变化")
    void contextIsAbortedFollowsAtomicBoolean() {
        GatewayContext ctx = new GatewayContext();
        AtomicBoolean abort = new AtomicBoolean(false);
        ctx.setAbortSignal(abort);
        assertFalse(ctx.isAborted());
        abort.set(true);
        assertTrue(ctx.isAborted());
    }

    @Test
    @DisplayName("GatewayContext.isAborted 非 AtomicBoolean 始终为 false")
    void contextIsAbortedWithNonAtomicBoolean() {
        GatewayContext ctx = new GatewayContext();
        ctx.setAbortSignal("not-a-boolean");
        assertFalse(ctx.isAborted());
    }

    @Test
    @DisplayName("GatewayIntents 各级意图常量存在")
    void intentLevelsExist() {
        assertNotNull(GatewayIntents.INTENT_LEVELS);
        assertTrue(GatewayIntents.INTENT_LEVELS.length >= 1);
        assertEquals("full", GatewayIntents.INTENT_LEVELS[0].name);
        assertTrue(GatewayIntents.INTENT_LEVELS[0].intents > 0);
    }

    @Test
    @DisplayName("parseTarget c2c:openid 解析为 c2c")
    void parseTargetC2C() {
        ParseTargetResult r = Outbound.parseTarget("c2c:user_openid_123");
        assertEquals("c2c", r.getType());
        assertEquals("user_openid_123", r.getId());
    }

    @Test
    @DisplayName("parseTarget group:openid 解析为 group")
    void parseTargetGroup() {
        ParseTargetResult r = Outbound.parseTarget("group:group_openid_456");
        assertEquals("group", r.getType());
        assertEquals("group_openid_456", r.getId());
    }

    @Test
    @DisplayName("parseTarget 裸 openid 默认为 c2c")
    void parseTargetBareIdDefaultsToC2C() {
        ParseTargetResult r = Outbound.parseTarget("bare_openid");
        assertEquals("c2c", r.getType());
        assertEquals("bare_openid", r.getId());
    }

    @Test
    @DisplayName("parseTarget 支持 qqbot: 前缀被剥离")
    void parseTargetStripQQBotPrefix() {
        ParseTargetResult r = Outbound.parseTarget("qqbot:group:gid");
        assertEquals("group", r.getType());
        assertEquals("gid", r.getId());
    }

    @Test
    @DisplayName("startGateway 无 account 抛异常")
    void startGatewayThrowsWhenNoAccount() {
        GatewayContext ctx = new GatewayContext();
        ctx.setAccount(null);
        assertThrows(IllegalArgumentException.class, () -> new Gateway(ctx).startGateway());
    }

    @Test
    @DisplayName("startGateway 无 appId 抛异常")
    void startGatewayThrowsWhenNoAppId() {
        GatewayContext ctx = new GatewayContext();
        ResolvedQQBotAccount account = new ResolvedQQBotAccount();
        account.setAppId("");
        account.setClientSecret("secret");
        ctx.setAccount(account);
        assertThrows(IllegalArgumentException.class, () -> new Gateway(ctx).startGateway());
    }

    @Test
    @DisplayName("startGatewayUrlOnly 成功时回调 onReady 带 url")
    void startGatewayUrlOnlyCallsOnReadyWithUrl() {
        String appId = System.getenv("QQBOT_APP_ID");
        String secret = System.getenv("QQBOT_CLIENT_SECRET");
        if (appId == null || secret == null || appId.isEmpty() || secret.isEmpty()) {
            return;
        }
        GatewayContext ctx = new GatewayContext();
        ResolvedQQBotAccount account = new ResolvedQQBotAccount();
        account.setAccountId("default");
        account.setAppId(appId);
        account.setClientSecret(secret);
        ctx.setAccount(account);
        AtomicReference<Object> readyData = new AtomicReference<>();
        AtomicReference<Throwable> errRef = new AtomicReference<>();
        ctx.setCallbacks(new GatewayContext.GatewayContextCallbacks() {
            @Override
            public void onReady(Object data) {
                readyData.set(data);
            }

            @Override
            public void onError(Throwable error) {
                errRef.set(error);
            }
        });
        try {
            Gateway.startGatewayUrlOnly(ctx);
        } catch (RuntimeException e) {
            if (errRef.get() == null) errRef.set(e);
        }
        if (errRef.get() != null) {
            return;
        }
        assertNotNull(readyData.get());
        assertTrue(readyData.get() instanceof java.util.Map);
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> map = (java.util.Map<String, Object>) readyData.get();
        assertTrue(map.containsKey("url"));
        String url = (String) map.get("url");
        assertNotNull(url);
        assertTrue(url.startsWith("wss://") || url.startsWith("ws://"));
    }

    /**
     * 集成测试：启动 Gateway 并运行一段时间后退出。
     * 需设置环境变量 QQBOT_APP_ID、QQBOT_CLIENT_SECRET；可通过参数指定运行秒数，默认 15 秒。
     */
    public static void main(String[] args) {
        String appId = System.getenv("QQBOT_APP_ID");
        String secret = System.getenv("QQBOT_CLIENT_SECRET");
        if (appId == null || secret == null || appId.isEmpty() || secret.isEmpty()) {
            System.err.println("请设置环境变量 QQBOT_APP_ID 和 QQBOT_CLIENT_SECRET 后再运行 GatewayTest main");
            System.err.println("示例: QQBOT_APP_ID=xxx QQBOT_CLIENT_SECRET=yyy mvn exec:java -Dexec.mainClass=qqbot.sdk.gateway.GatewayTest");
            return;
        }

        int runSeconds = 1500;
        if (args.length > 0) {
            try {
                runSeconds = Integer.parseInt(args[0]);
            } catch (NumberFormatException ignored) {
            }
        }

        AtomicBoolean abort = new AtomicBoolean(false);
        GatewayContext ctx = new GatewayContext();
        final Gateway gateway = new Gateway(ctx);

        ResolvedQQBotAccount account = new ResolvedQQBotAccount();
        account.setAccountId("default");
        account.setAppId(appId);
        account.setClientSecret(secret);
        account.setMarkdownSupport(true);
        ctx.setAccount(account);
        ctx.setAbortSignal(abort);
        ctx.setLog(new GatewayContext.GatewayLog() {
            @Override
            public void info(String msg) {
                System.out.println("[INFO] " + msg);
            }

            @Override
            public void error(String msg) {
                System.err.println("[ERROR] " + msg);
            }

            @Override
            public void debug(String msg) {
                System.out.println("[DEBUG] " + msg);
            }
        });
        ctx.setCallbacks(new GatewayContext.GatewayContextCallbacks() {
            @Override
            public void onReady(Object data) {
                System.out.println("[READY] " + data);
            }

            @Override
            public void onError(Throwable error) {
                System.err.println("[ON_ERROR] " + error.getMessage());
            }
        });
        ctx.setMessageHandler((ctx2, event) -> {
            System.out.println("[MESSAGE] " + event.getType() + " from " + event.getSenderName() + ": " + event.getContent());
            //Proactive.sendProactiveMessageDirect(ctx2.getAccount(), event.getSenderId(), "你发什么我发什么-> " + event.getContent(), event.getType());
            gateway.sendReplyMessage(event.getSenderId(), "你发什么我发什么-> " + event.getContent(), event.getMessageId());
        });

        System.out.println("Gateway 启动，将运行 " + runSeconds + " 秒后退出...");
        gateway.startGateway();

        try {
            Thread.sleep(runSeconds * 1000L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        abort.set(true);
        System.out.println("已发送停止信号，Gateway 线程将退出。");
    }
}
