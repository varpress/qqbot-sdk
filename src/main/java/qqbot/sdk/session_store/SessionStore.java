package qqbot.sdk.session_store;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.*;

/**
 * Session 持久化存储。将 WebSocket 连接状态（sessionId、lastSeq）持久化到文件，支持节流写入与过期清理；数据目录通过 setSessionDir 配置。
 */
public class SessionStore {
    private static String sessionDir = System.getProperty("user.home") + "/.qqbot-sdk/sessions";
    private static final long SESSION_EXPIRE_TIME_MS = 5 * 60 * 1000;
    private static final long SAVE_THROTTLE_MS = 1000;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static class ThrottleState {
        SessionState pendingState;
        long lastSaveTime;
        ScheduledFuture<?> throttleTimer;
    }

    private static final Map<String, ThrottleState> throttleState = new ConcurrentHashMap<>();
    private static ScheduledExecutorService scheduler;

    public static void setSessionDir(String dir) {
        sessionDir = dir;
    }

    private static void ensureDir() throws IOException {
        Files.createDirectories(Paths.get(sessionDir));
    }

    private static Path getSessionPath(String accountId) {
        String safeId = accountId.replaceAll("[^a-zA-Z0-9_-]", "_");
        return Paths.get(sessionDir, "session-" + safeId + ".json");
    }

    public static SessionState loadSession(String accountId, String expectedAppId) {
        Path path = getSessionPath(accountId);
        try {
            if (!Files.exists(path)) return null;
            String data = new String(Files.readAllBytes(path));
            SessionState state = MAPPER.readValue(data, SessionState.class);
            long now = System.currentTimeMillis();
            if (now - state.getSavedAt() > SESSION_EXPIRE_TIME_MS) {
                Files.deleteIfExists(path);
                return null;
            }
            if (expectedAppId != null && state.getAppId() != null && !expectedAppId.equals(state.getAppId())) {
                Files.deleteIfExists(path);
                return null;
            }
            if (state.getSessionId() == null || state.getLastSeq() == null) return null;
            return state;
        } catch (Exception e) {
            System.err.println("[session-store] Failed to load session for " + accountId + ": " + e.getMessage());
            return null;
        }
    }

    public static void saveSession(SessionState state) {
        String accountId = state.getAccountId();
        ThrottleState throttle = throttleState.computeIfAbsent(accountId, k -> new ThrottleState());
        long now = System.currentTimeMillis();
        long timeSinceLastSave = now - throttle.lastSaveTime;

        if (timeSinceLastSave >= SAVE_THROTTLE_MS) {
            doSaveSession(state);
            throttle.lastSaveTime = now;
            throttle.pendingState = null;
            if (throttle.throttleTimer != null) {
                throttle.throttleTimer.cancel(false);
                throttle.throttleTimer = null;
            }
        } else {
            throttle.pendingState = state;
            if (throttle.throttleTimer == null) {
                if (scheduler == null) scheduler = Executors.newSingleThreadScheduledExecutor();
                long delay = SAVE_THROTTLE_MS - timeSinceLastSave;
                throttle.throttleTimer = scheduler.schedule(() -> {
                    ThrottleState t = throttleState.get(accountId);
                    if (t != null && t.pendingState != null) {
                        doSaveSession(t.pendingState);
                        t.lastSaveTime = System.currentTimeMillis();
                        t.pendingState = null;
                    }
                    if (t != null) t.throttleTimer = null;
                }, delay, TimeUnit.MILLISECONDS);
            }
        }
    }

    private static void doSaveSession(SessionState state) {
        try {
            ensureDir();
            state.setSavedAt(System.currentTimeMillis());
            Path path = getSessionPath(state.getAccountId());
            String json = MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(state);
            Files.write(path, json.getBytes());
        } catch (Exception e) {
            System.err.println("[session-store] Failed to save session for " + state.getAccountId() + ": " + e.getMessage());
        }
    }

    public static void clearSession(String accountId) {
        ThrottleState t = throttleState.remove(accountId);
        if (t != null && t.throttleTimer != null) t.throttleTimer.cancel(false);
        try {
            Path path = getSessionPath(accountId);
            if (Files.exists(path)) {
                Files.delete(path);
                System.out.println("[session-store] Cleared session for " + accountId);
            }
        } catch (IOException e) {
            System.err.println("[session-store] Failed to clear session: " + e.getMessage());
        }
    }

    public static void updateLastSeq(String accountId, long lastSeq) {
        SessionState existing = loadSession(accountId, null);
        if (existing != null && existing.getSessionId() != null) {
            existing.setLastSeq(lastSeq);
            saveSession(existing);
        }
    }

    public static List<SessionState> getAllSessions() {
        List<SessionState> sessions = new ArrayList<>();
        try {
            ensureDir();
            Path dir = Paths.get(sessionDir);
            for (Path p : Files.newDirectoryStream(dir, "session-*.json")) {
                try {
                    String data = new String(Files.readAllBytes(p));
                    sessions.add(MAPPER.readValue(data, SessionState.class));
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
        return sessions;
    }

    public static int cleanupExpiredSessions() {
        int cleaned = 0;
        try {
            ensureDir();
            long now = System.currentTimeMillis();
            Path dir = Paths.get(sessionDir);
            for (Path p : Files.newDirectoryStream(dir, "session-*.json")) {
                try {
                    String data = new String(Files.readAllBytes(p));
                    SessionState state = MAPPER.readValue(data, SessionState.class);
                    if (now - state.getSavedAt() > SESSION_EXPIRE_TIME_MS) {
                        Files.delete(p);
                        cleaned++;
                    }
                } catch (Exception e) {
                    try {
                        Files.delete(p);
                        cleaned++;
                    } catch (IOException ignored) {
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return cleaned;
    }
}
