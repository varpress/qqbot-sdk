package qqbot.sdk.scripts;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import qqbot.sdk.config.Config;
import qqbot.sdk.openclaw.OpenClawConfig;
import qqbot.sdk.openclaw.OpenClawConfigImpl;
import qqbot.sdk.proactive.Proactive;
import qqbot.sdk.proactive.ProactiveSendOptions;
import qqbot.sdk.proactive.ProactiveSendResult;
import qqbot.sdk.known_users.KnownUsers;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 主动消息 HTTP API 服务。提供 POST /send、GET /users、GET /users/stats、POST /broadcast；默认端口 3721，支持 --port。
 */
public class ProactiveApiServer {

    private static final int DEFAULT_PORT = 3721;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static void main(String[] args) throws IOException {
        int port = DEFAULT_PORT;
        for (int i = 0; i < args.length; i++) {
            if ("--port".equals(args[i]) && i + 1 < args.length) {
                port = Integer.parseInt(args[i + 1]);
                break;
            }
        }
        OpenClawConfig cfg = loadConfig();
        if (cfg == null) {
            System.err.println("Config not found. Set QQBOT_APP_ID/QQBOT_CLIENT_SECRET or config file.");
            return;
        }

        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/send", exchange -> {
            if (!"POST".equals(exchange.getRequestMethod())) {
                send(exchange, 405, "Method Not Allowed");
                return;
            }
            try {
                Map<String, Object> body = MAPPER.readValue(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8), Map.class);
                String to = (String) body.get("to");
                String text = (String) body.get("text");
                String type = (String) body.get("type");
                String accountId = (String) body.get("accountId");
                ProactiveSendOptions opts = new ProactiveSendOptions();
                opts.setTo(to);
                opts.setText(text);
                opts.setType(type != null ? type : "c2c");
                opts.setAccountId(accountId != null ? accountId : "default");
                ProactiveSendResult r = Proactive.sendProactive(opts, cfg);
                sendJson(exchange, 200, Map.of("success", r.isSuccess(), "messageId", r.getMessageId() != null ? r.getMessageId() : "", "error", r.getError() != null ? r.getError() : ""));
            } catch (Exception e) {
                sendJson(exchange, 500, Map.of("success", false, "error", e.getMessage()));
            }
        });
        server.createContext("/users", exchange -> {
            if ("GET".equals(exchange.getRequestMethod())) {
                String type = query(exchange, "type");
                String accountId = query(exchange, "accountId");
                Integer limit = query(exchange, "limit") != null ? Integer.parseInt(query(exchange, "limit")) : null;
                String aid = accountId != null ? accountId : "default";
                List<Map<String, Object>> users = KnownUsers.listKnownUsers(aid, type, null, limit, "lastSeenAt", "desc")
                        .stream().map(u -> {
                            Map<String, Object> m = new HashMap<>();
                            m.put("openid", u.getOpenid());
                            m.put("type", u.getType());
                            m.put("accountId", u.getAccountId());
                            m.put("nickname", u.getNickname());
                            m.put("lastSeenAt", u.getLastSeenAt());
                            return m;
                        }).collect(Collectors.toList());
                sendJson(exchange, 200, Map.of("users", users));
            } else {
                send(exchange, 405, "Method Not Allowed");
            }
        });
        server.createContext("/users/stats", exchange -> {
            if ("GET".equals(exchange.getRequestMethod())) {
                String accountId = query(exchange, "accountId");
                sendJson(exchange, 200, Proactive.getKnownUsersStats(accountId != null ? accountId : "default"));
            } else {
                send(exchange, 405, "Method Not Allowed");
            }
        });
        server.createContext("/broadcast", exchange -> {
            if (!"POST".equals(exchange.getRequestMethod())) {
                send(exchange, 405, "Method Not Allowed");
                return;
            }
            try {
                Map<String, Object> body = MAPPER.readValue(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8), Map.class);
                String text = (String) body.get("text");
                String type = (String) body.get("type");
                String accountId = (String) body.get("accountId");
                Integer limit = body.get("limit") != null ? ((Number) body.get("limit")).intValue() : null;
                OpenClawConfig c = loadConfig();
                Proactive.BroadcastResult br = Proactive.broadcastMessage(text, c, type, accountId, limit);
                sendJson(exchange, 200, Map.of("total", br.getTotal(), "success", br.getSuccess(), "failed", br.getFailed()));
            } catch (Exception e) {
                sendJson(exchange, 500, Map.of("error", e.getMessage()));
            }
        });
        server.setExecutor(null);
        server.start();
        System.out.println("Proactive API server listening on port " + port);
    }

    private static String query(HttpExchange ex, String key) {
        String q = ex.getRequestURI().getQuery();
        if (q == null) return null;
        for (String part : q.split("&")) {
            int eq = part.indexOf('=');
            if (eq > 0 && key.equals(part.substring(0, eq))) {
                return part.substring(eq + 1);
            }
        }
        return null;
    }

    private static void send(HttpExchange ex, int code, String body) throws IOException {
        ex.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(code, b.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(b);
        }
    }

    private static void sendJson(HttpExchange ex, int code, Object obj) throws IOException {
        String json = MAPPER.writeValueAsString(obj);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(code, b.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(b);
        }
    }

    private static OpenClawConfig loadConfig() {
        String appId = System.getenv("QQBOT_APP_ID");
        String secret = System.getenv("QQBOT_CLIENT_SECRET");
        if (appId != null && secret != null) {
            OpenClawConfigImpl cfg = new OpenClawConfigImpl();
            Map<String, Object> qqbot = new HashMap<>();
            qqbot.put("appId", appId);
            qqbot.put("clientSecret", secret);
            cfg.getChannels().put("qqbot", qqbot);
            return cfg;
        }
        try {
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
                java.nio.file.Path p = java.nio.file.Paths.get(home, "." + app, app + ".json");
                if (java.nio.file.Files.exists(p)) {
                    String json = new String(java.nio.file.Files.readAllBytes(p));
                    @SuppressWarnings("unchecked")
                    Map<String, Object> map = MAPPER.readValue(json, Map.class);
                    OpenClawConfigImpl cfg = new OpenClawConfigImpl();
                    cfg.setChannels((Map<String, Object>) map.get("channels"));
                    return cfg;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }
}
