package qqbot.sdk.known_users;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.*;

/**
 * 已知用户存储。持久化曾与机器人交互的用户与群，支持按类型/账户查询、节流保存；数据目录通过 setDataDir 配置。
 */
public class KnownUsers {
    private static String dataDir = System.getProperty("user.home") + "/.qqbot-sdk/data";
    private static final String FILE_NAME = "known-users.json";
    private static final int SAVE_THROTTLE_MS = 5000;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Map<String, KnownUser> cache = new ConcurrentHashMap<>();
    private static volatile boolean dirty;
    private static ScheduledExecutorService saveScheduler;
    private static ScheduledFuture<?> saveTask;

    public static void setDataDir(String dir) {
        dataDir = dir;
    }

    public static String getDataDir() {
        return dataDir;
    }

    private static Path getFilePath() {
        return Paths.get(dataDir, FILE_NAME);
    }

    private static void ensureDir() throws IOException {
        Files.createDirectories(Paths.get(dataDir));
    }

    private static String makeUserKey(String accountId, String type, String openid, String groupOpenid) {
        String base = accountId + ":" + type + ":" + openid;
        if ("group".equals(type) && groupOpenid != null && !groupOpenid.isEmpty()) {
            return base + ":" + groupOpenid;
        }
        return base;
    }

    private static synchronized Map<String, KnownUser> loadUsersFromFile() {
        if (!cache.isEmpty()) return cache;
        try {
            Path path = getFilePath();
            if (Files.exists(path)) {
                String json = new String(Files.readAllBytes(path));
                KnownUser[] users = MAPPER.readValue(json, KnownUser[].class);
                for (KnownUser u : users) {
                    String key = makeUserKey(u.getAccountId(), u.getType(), u.getOpenid(), u.getGroupOpenid());
                    cache.put(key, u);
                }
                System.out.println("[known-users] Loaded " + cache.size() + " users");
            }
        } catch (Exception e) {
            System.err.println("[known-users] Failed to load users: " + e.getMessage());
        }
        return cache;
    }

    private static void scheduleSave() {
        if (!dirty) return;
        if (saveScheduler == null) {
            saveScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "known-users-save");
                t.setDaemon(true);
                return t;
            });
        }
        if (saveTask != null) return;
        saveTask = saveScheduler.schedule(() -> {
            doSave();
            saveTask = null;
        }, SAVE_THROTTLE_MS, TimeUnit.MILLISECONDS);
    }

    private static synchronized void doSave() {
        if (cache.isEmpty() || !dirty) return;
        try {
            ensureDir();
            List<KnownUser> list = new ArrayList<>(cache.values());
            String json = MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(list);
            Files.write(getFilePath(), json.getBytes());
            dirty = false;
        } catch (Exception e) {
            System.err.println("[known-users] Failed to save users: " + e.getMessage());
        }
    }

    public static void flushKnownUsers() {
        if (saveTask != null) {
            saveTask.cancel(false);
            saveTask = null;
        }
        doSave();
    }

    public static void recordKnownUser(String openid, String type, String nickname, String groupOpenid, String accountId) {
        Map<String, KnownUser> c = loadUsersFromFile();
        String key = makeUserKey(accountId, type, openid, groupOpenid);
        long now = System.currentTimeMillis();
        KnownUser existing = c.get(key);
        if (existing != null) {
            existing.setLastSeenAt(now);
            existing.setInteractionCount(existing.getInteractionCount() + 1);
            if (nickname != null && !nickname.equals(existing.getNickname())) {
                existing.setNickname(nickname);
            }
        } else {
            KnownUser nu = new KnownUser();
            nu.setOpenid(openid);
            nu.setType(type);
            nu.setNickname(nickname);
            nu.setGroupOpenid(groupOpenid);
            nu.setAccountId(accountId);
            nu.setFirstSeenAt(now);
            nu.setLastSeenAt(now);
            nu.setInteractionCount(1);
            c.put(key, nu);
            System.out.println("[known-users] New user: " + openid + " (" + type + ")");
        }
        dirty = true;
        scheduleSave();
    }

    public static KnownUser getKnownUser(String accountId, String openid, String type, String groupOpenid) {
        if (type == null) type = "c2c";
        return loadUsersFromFile().get(makeUserKey(accountId, type, openid, groupOpenid));
    }

    public static List<KnownUser> listKnownUsers(String accountId, String type, Long activeWithin, Integer limit, String sortBy, String sortOrder) {
        List<KnownUser> users = new ArrayList<>(loadUsersFromFile().values());
        if (accountId != null) users.removeIf(u -> !accountId.equals(u.getAccountId()));
        if (type != null) users.removeIf(u -> !type.equals(u.getType()));
        if (activeWithin != null) {
            long cutoff = System.currentTimeMillis() - activeWithin;
            users.removeIf(u -> u.getLastSeenAt() < cutoff);
        }
        String sb = sortBy != null ? sortBy : "lastSeenAt";
        String so = sortOrder != null ? sortOrder : "desc";
        users.sort((a, b) -> {
            long av = "lastSeenAt".equals(sb) ? a.getLastSeenAt() : "firstSeenAt".equals(sb) ? a.getFirstSeenAt() : a.getInteractionCount();
            long bv = "lastSeenAt".equals(sb) ? b.getLastSeenAt() : "firstSeenAt".equals(sb) ? b.getFirstSeenAt() : b.getInteractionCount();
            return "asc".equals(so) ? Long.compare(av, bv) : Long.compare(bv, av);
        });
        if (limit != null && limit > 0 && users.size() > limit) {
            users = users.subList(0, limit);
        }
        return users;
    }

    public static Map<String, Integer> getKnownUsersStats(String accountId) {
        List<KnownUser> users = listKnownUsers(accountId, null, null, null, null, null);
        long now = System.currentTimeMillis();
        long day = 24 * 60 * 60 * 1000L;
        int c2c = 0, group = 0, active24 = 0, active7 = 0;
        for (KnownUser u : users) {
            if ("c2c".equals(u.getType())) c2c++;
            else group++;
            if (now - u.getLastSeenAt() < day) active24++;
            if (now - u.getLastSeenAt() < 7 * day) active7++;
        }
        Map<String, Integer> stats = new HashMap<>();
        stats.put("totalUsers", users.size());
        stats.put("c2cUsers", c2c);
        stats.put("groupUsers", group);
        stats.put("activeIn24h", active24);
        stats.put("activeIn7d", active7);
        return stats;
    }

    public static boolean removeKnownUser(String accountId, String openid, String type, String groupOpenid) {
        if (type == null) type = "c2c";
        String key = makeUserKey(accountId, type, openid, groupOpenid);
        if (loadUsersFromFile().remove(key) != null) {
            dirty = true;
            scheduleSave();
            System.out.println("[known-users] Removed user " + openid);
            return true;
        }
        return false;
    }

    public static int clearKnownUsers(String accountId) {
        Map<String, KnownUser> c = loadUsersFromFile();
        int count = 0;
        if (accountId != null) {
            Iterator<Map.Entry<String, KnownUser>> it = c.entrySet().iterator();
            while (it.hasNext()) {
                if (accountId.equals(it.next().getValue().getAccountId())) {
                    it.remove();
                    count++;
                }
            }
        } else {
            count = c.size();
            c.clear();
        }
        if (count > 0) {
            dirty = true;
            doSave();
            System.out.println("[known-users] Cleared " + count + " users");
        }
        return count;
    }

    public static List<String> getUserGroups(String accountId, String openid) {
        List<KnownUser> users = listKnownUsers(accountId, "group", null, null, null, null);
        List<String> groups = new ArrayList<>();
        for (KnownUser u : users) {
            if (openid.equals(u.getOpenid()) && u.getGroupOpenid() != null) {
                groups.add(u.getGroupOpenid());
            }
        }
        return groups;
    }

    public static List<KnownUser> getGroupMembers(String accountId, String groupOpenid) {
        List<KnownUser> users = listKnownUsers(accountId, "group", null, null, null, null);
        users.removeIf(u -> !groupOpenid.equals(u.getGroupOpenid()));
        return users;
    }
}
