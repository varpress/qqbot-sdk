package qqbot.sdk.scripts;

import com.fasterxml.jackson.databind.ObjectMapper;
import qqbot.sdk.config.Config;
import qqbot.sdk.openclaw.OpenClawConfigImpl;
import qqbot.sdk.openclaw.OpenClawConfig;
import qqbot.sdk.proactive.Proactive;
import qqbot.sdk.proactive.ProactiveSendResult;
import qqbot.sdk.types.ResolvedQQBotAccount;
import qqbot.sdk.known_users.KnownUser;
import qqbot.sdk.known_users.KnownUsers;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

/**
 * 主动消息 CLI 入口。
 * <p>示例：{@code --to <openid> --text "你好"} 发送私聊；
 * {@code --to <groupOpenid> --type group --text "群公告"} 发送群消息；
 * {@code --list} 列出已知用户；{@code --broadcast --text "公告" --limit 10} 广播。
 */
public class SendProactive {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static void main(String[] args) throws Exception {
        Map<String, String> opts = parseArgs(args);
        OpenClawConfig cfg = loadConfig();
        if (cfg == null) {
            System.err.println("未找到配置文件，请设置 QQBOT_APP_ID 与 QQBOT_CLIENT_SECRET 或放置配置文件");
            return;
        }
        String accountId = opts.getOrDefault("accountId", "default");
        ResolvedQQBotAccount account = Config.resolveQQBotAccount(cfg, accountId);
        if (account.getAppId() == null || account.getAppId().isEmpty()) {
            System.err.println("QQBot 未配置 appId");
            return;
        }

        if (Boolean.parseBoolean(opts.get("list"))) {
            String type = opts.get("type");
            Integer limit = opts.containsKey("limit") ? Integer.parseInt(opts.get("limit")) : null;
            List<KnownUser> users = KnownUsers.listKnownUsers(accountId, type, null, limit, "lastSeenAt", "desc");
            System.out.println("已知用户数: " + users.size());
            for (KnownUser u : users) {
                System.out.println("  " + u.getType() + " " + u.getOpenid() + " " + (u.getNickname() != null ? u.getNickname() : ""));
            }
            return;
        }

        if (Boolean.parseBoolean(opts.get("broadcast"))) {
            String text = opts.get("text");
            if (text == null || text.isEmpty()) {
                System.err.println("--broadcast 需要 --text");
                return;
            }
            Integer limit = opts.containsKey("limit") ? Integer.parseInt(opts.get("limit")) : null;
            Proactive.BroadcastResult br = Proactive.broadcastMessage(text, cfg, opts.get("type"), accountId, limit);
            System.out.println("广播: total=" + br.getTotal() + ", success=" + br.getSuccess() + ", failed=" + br.getFailed());
            return;
        }

        String to = opts.get("to");
        String text = opts.get("text");
        if (to == null || to.isEmpty() || text == null) {
            System.err.println("用法: --to <openid> --text <内容> [--type c2c|group]");
            return;
        }
        String type = opts.getOrDefault("type", "c2c");
        ProactiveSendResult r = Proactive.sendProactiveMessageDirect(account, to, text, type);
        if (r.isSuccess()) {
            System.out.println("发送成功, messageId=" + r.getMessageId());
        } else {
            System.err.println("发送失败: " + r.getError());
        }
    }

    private static Map<String, String> parseArgs(String[] args) {
        java.util.Map<String, String> m = new java.util.HashMap<>();
        for (int i = 0; i < args.length; i++) {
            if (args[i].startsWith("--")) {
                String key = args[i].substring(2);
                if (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                    m.put(key, args[i + 1]);
                    i++;
                } else {
                    m.put(key, "true");
                }
            }
        }
        return m;
    }

    private static OpenClawConfig loadConfig() {
        String appId = System.getenv("QQBOT_APP_ID");
        String secret = System.getenv("QQBOT_CLIENT_SECRET");
        if (appId != null && secret != null) {
            OpenClawConfigImpl cfg = new OpenClawConfigImpl();
            java.util.Map<String, Object> qqbot = new java.util.HashMap<>();
            qqbot.put("appId", appId);
            qqbot.put("clientSecret", secret);
            cfg.getChannels().put("qqbot", qqbot);
            return cfg;
        }
        String home = System.getProperty("user.home", "");

        for (String app : new String[]{"nanobot"}) {
            java.nio.file.Path p = Paths.get(home, "." + app, "config.json");
            if (Files.exists(p)) {
                try {
                    String json = new String(Files.readAllBytes(p));
                    @SuppressWarnings("unchecked")
                    java.util.Map<String, Object> map = MAPPER.readValue(json, java.util.Map.class);
                    OpenClawConfigImpl cfg = new OpenClawConfigImpl();
                    cfg.setChannels((java.util.Map) map.get("channels"));
                    return cfg;
                } catch (Exception e) {
                    return null;
                }
            }
        }

        for (String app : new String[]{"openclaw", "clawdbot", "moltbot"}) {
            java.nio.file.Path p = Paths.get(home, "." + app, app + ".json");
            if (Files.exists(p)) {
                try {
                    String json = new String(Files.readAllBytes(p));
                    @SuppressWarnings("unchecked")
                    java.util.Map<String, Object> map = MAPPER.readValue(json, java.util.Map.class);
                    OpenClawConfigImpl cfg = new OpenClawConfigImpl();
                    cfg.setChannels((java.util.Map) map.get("channels"));
                    return cfg;
                } catch (Exception e) {
                    return null;
                }
            }
        }
        return null;
    }
}
