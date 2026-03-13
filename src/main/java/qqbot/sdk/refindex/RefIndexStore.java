package qqbot.sdk.refindex;

import qqbot.sdk.utils.Platform;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 引用索引持久化存储：
 * <p>
 * - 将 QQ 侧的 REFIDX_xxx 索引与消息摘要进行映射，支持 7 天 TTL。
 * - 采用内存 Map + JSONL 追加写的方式存盘，重启后可恢复。
 * - 提供 formatRefEntryForAgent，便于在上层构造 agent 上下文时插入「被引用消息摘要」。
 * <p>
 * 存储位置：
 * {@code Platform.getDataDir("data")} 目录下的 {@code ref-index.jsonl} 文件
 * <p>
 * JSONL 行格式：
 * {"k":"REFIDX_xxx","v":{...},"t":1709000000}
 */
public final class RefIndexStore {

    private RefIndexStore() {
    }

    public static final class RefAttachmentSummary {
        private String type; // image | voice | video | file | unknown
        private String filename;
        private String contentType;
        private String transcript;
        private String transcriptSource; // stt | asr | tts | fallback
        private String localPath;
        private String url;

        public String getType() {
            return type;
        }

        public void setType(String type) {
            this.type = type;
        }

        public String getFilename() {
            return filename;
        }

        public void setFilename(String filename) {
            this.filename = filename;
        }

        public String getContentType() {
            return contentType;
        }

        public void setContentType(String contentType) {
            this.contentType = contentType;
        }

        public String getTranscript() {
            return transcript;
        }

        public void setTranscript(String transcript) {
            this.transcript = transcript;
        }

        public String getTranscriptSource() {
            return transcriptSource;
        }

        public void setTranscriptSource(String transcriptSource) {
            this.transcriptSource = transcriptSource;
        }

        public String getLocalPath() {
            return localPath;
        }

        public void setLocalPath(String localPath) {
            this.localPath = localPath;
        }

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }
    }

    public static final class RefIndexEntry {
        private String content;
        private String senderId;
        private String senderName;
        private long timestamp;
        private boolean bot;
        private List<RefAttachmentSummary> attachments;

        public String getContent() {
            return content;
        }

        public void setContent(String content) {
            this.content = content;
        }

        public String getSenderId() {
            return senderId;
        }

        public void setSenderId(String senderId) {
            this.senderId = senderId;
        }

        public String getSenderName() {
            return senderName;
        }

        public void setSenderName(String senderName) {
            this.senderName = senderName;
        }

        public long getTimestamp() {
            return timestamp;
        }

        public void setTimestamp(long timestamp) {
            this.timestamp = timestamp;
        }

        public boolean isBot() {
            return bot;
        }

        public void setBot(boolean bot) {
            this.bot = bot;
        }

        public List<RefAttachmentSummary> getAttachments() {
            return attachments;
        }

        public void setAttachments(List<RefAttachmentSummary> attachments) {
            this.attachments = attachments;
        }
    }

    private static final String STORAGE_DIR = Platform.getDataDir("data");
    private static final Path REF_INDEX_FILE = Paths.get(STORAGE_DIR, "ref-index.jsonl");
    private static final int MAX_CONTENT_LENGTH = 500;
    private static final int MAX_ENTRIES = 50_000;
    private static final long TTL_MS = 7L * 24 * 60 * 60 * 1000;
    private static final int COMPACT_THRESHOLD_LINES = 1000;
    private static final int COMPACT_RATIO = 2;

    private static final class CacheEntry {
        final RefIndexEntry entry;
        final long createdAt;

        CacheEntry(RefIndexEntry entry, long createdAt) {
            this.entry = entry;
            this.createdAt = createdAt;
        }
    }

    private static final Map<String, CacheEntry> CACHE = new ConcurrentHashMap<>();
    private static volatile boolean loaded = false;
    private static volatile int totalLinesOnDisk = 0;

    private static final class JsonlLine {
        public String k;
        public RefIndexEntry v;
        public long t;
    }

    private static synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        totalLinesOnDisk = 0;
        CACHE.clear();
        if (!Files.exists(REF_INDEX_FILE)) return;
        long now = System.currentTimeMillis();
        int expired = 0;
        try {
            for (String raw : Files.readAllLines(REF_INDEX_FILE, StandardCharsets.UTF_8)) {
                String line = raw != null ? raw.trim() : "";
                if (line.isEmpty()) continue;
                totalLinesOnDisk++;
                try {
                    JsonlLine jl = parseLine(line);
                    if (jl == null || jl.k == null || jl.v == null || jl.t <= 0) continue;
                    if (now - jl.t > TTL_MS) {
                        expired++;
                        continue;
                    }
                    CACHE.put(jl.k, new CacheEntry(jl.v, jl.t));
                } catch (Exception ignored) {
                }
            }
        } catch (IOException e) {
            System.err.println("[ref-index-store] Failed to load: " + e.getMessage());
        }
        if (shouldCompact()) {
            compactFile();
        }
    }

    private static JsonlLine parseLine(String json) {
        // 轻量级解析：不依赖 JSON 库，避免为小功能引入依赖。
        // 这里只解析我们写入时的结构，若格式损坏则直接跳过。
        try {
            // 非严格 JSON 解析，仅用于受控输出
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            return mapper.readValue(json, JsonlLine.class);
        } catch (Exception e) {
            return null;
        }
    }

    private static synchronized void appendLine(String json) {
        try {
            Files.createDirectories(REF_INDEX_FILE.getParent());
            Files.writeString(REF_INDEX_FILE, json + "\n", StandardCharsets.UTF_8,
                    Files.exists(REF_INDEX_FILE) ? java.nio.file.StandardOpenOption.APPEND : java.nio.file.StandardOpenOption.CREATE);
            totalLinesOnDisk++;
        } catch (IOException e) {
            System.err.println("[ref-index-store] Failed to append: " + e.getMessage());
        }
    }

    private static boolean shouldCompact() {
        if (!loaded) return false;
        int size = CACHE.size();
        return size > 0 && totalLinesOnDisk > Math.max(COMPACT_THRESHOLD_LINES, size * COMPACT_RATIO);
    }

    private static synchronized void compactFile() {
        if (!loaded) return;
        int before = totalLinesOnDisk;
        try {
            Files.createDirectories(REF_INDEX_FILE.getParent());
            Path tmp = Paths.get(REF_INDEX_FILE.toString() + ".tmp");
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            java.util.List<String> lines = new ArrayList<>();
            for (Map.Entry<String, CacheEntry> e : CACHE.entrySet()) {
                JsonlLine jl = new JsonlLine();
                jl.k = e.getKey();
                jl.v = e.getValue().entry;
                jl.t = e.getValue().createdAt;
                lines.add(mapper.writeValueAsString(jl));
            }
            Files.write(tmp, String.join("\n", lines).concat("\n").getBytes(StandardCharsets.UTF_8));
            Files.move(tmp, REF_INDEX_FILE, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            totalLinesOnDisk = CACHE.size();
            System.out.println("[ref-index-store] Compacted: " + before + " lines → " + totalLinesOnDisk + " lines");
        } catch (Exception e) {
            System.err.println("[ref-index-store] Compact failed: " + e.getMessage());
        }
    }

    private static void evictIfNeeded() {
        if (!loaded) return;
        if (CACHE.size() < MAX_ENTRIES) return;
        long now = System.currentTimeMillis();
        // 先清理过期
        CACHE.entrySet().removeIf(e -> now - e.getValue().createdAt > TTL_MS);
        if (CACHE.size() < MAX_ENTRIES) return;
        // 仍超限，按时间淘汰最旧的一批
        java.util.List<Map.Entry<String, CacheEntry>> list = new ArrayList<>(CACHE.entrySet());
        list.sort(Comparator.comparingLong(e -> e.getValue().createdAt));
        int toRemove = CACHE.size() - MAX_ENTRIES + 1000;
        for (int i = 0; i < toRemove && i < list.size(); i++) {
            CACHE.remove(list.get(i).getKey());
        }
        System.out.println("[ref-index-store] Evicted " + Math.min(toRemove, list.size()) + " oldest entries");
    }

    /**
     * 写入一条 REFIDX 映射。
     *
     * @param refIdx 引用索引（形如 REFIDX_xxx）
     * @param entry  消息摘要
     */
    public static void setRefIndex(String refIdx, RefIndexEntry entry) {
        if (refIdx == null || refIdx.isEmpty() || entry == null) return;
        ensureLoaded();
        evictIfNeeded();
        long now = System.currentTimeMillis();

        RefIndexEntry stored = new RefIndexEntry();
        stored.setContent(truncate(entry.getContent(), MAX_CONTENT_LENGTH));
        stored.setSenderId(entry.getSenderId());
        stored.setSenderName(entry.getSenderName());
        stored.setTimestamp(entry.getTimestamp() > 0 ? entry.getTimestamp() : now);
        stored.setBot(entry.isBot());
        stored.setAttachments(entry.getAttachments());

        CACHE.put(refIdx, new CacheEntry(stored, now));

        JsonlLine jl = new JsonlLine();
        jl.k = refIdx;
        jl.v = stored;
        jl.t = now;

        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            appendLine(mapper.writeValueAsString(jl));
        } catch (Exception e) {
            System.err.println("[ref-index-store] Failed to serialize line: " + e.getMessage());
        }

        if (shouldCompact()) {
            compactFile();
        }
    }

    /**
     * 读取被引用消息摘要。
     */
    public static RefIndexEntry getRefIndex(String refIdx) {
        if (refIdx == null || refIdx.isEmpty()) return null;
        ensureLoaded();
        CacheEntry ce = CACHE.get(refIdx);
        if (ce == null) return null;
        long now = System.currentTimeMillis();
        if (now - ce.createdAt > TTL_MS) {
            CACHE.remove(refIdx);
            return null;
        }
        return ce.entry;
    }

    /**
     * 将 RefIndexEntry 格式化为适合注入到 Agent prompt 的人类可读文本。
     */
    public static String formatRefEntryForAgent(RefIndexEntry entry) {
        if (entry == null) return "[空消息]";
        java.util.List<String> parts = new ArrayList<>();
        String content = entry.getContent() != null ? entry.getContent().trim() : "";
        if (!content.isEmpty()) {
            parts.add(content);
        }
        java.util.List<RefAttachmentSummary> atts = entry.getAttachments();
        if (atts != null) {
            for (RefAttachmentSummary att : atts) {
                if (att == null) continue;
                String sourceHint = att.getLocalPath() != null
                        ? " (" + att.getLocalPath() + ")"
                        : att.getUrl() != null ? " (" + att.getUrl() + ")" : "";
                String name = att.getFilename() != null ? ": " + att.getFilename() : "";
                switch (att.getType() != null ? att.getType() : "unknown") {
                    case "image":
                        parts.add("[图片" + name + sourceHint + "]");
                        break;
                    case "voice":
                        if (att.getTranscript() != null && !att.getTranscript().isEmpty()) {
                            String src = att.getTranscriptSource();
                            String humanSrc;
                            if ("stt".equals(src)) humanSrc = "本地识别";
                            else if ("asr".equals(src)) humanSrc = "官方识别";
                            else if ("tts".equals(src)) humanSrc = "TTS原文";
                            else if ("fallback".equals(src)) humanSrc = "兜底文案";
                            else humanSrc = src;
                            String tag = humanSrc != null ? " - " + humanSrc : "";
                            parts.add("[语音消息（内容: \"" + att.getTranscript() + "\"" + tag + "）" + sourceHint + "]");
                        } else {
                            parts.add("[语音消息" + sourceHint + "]");
                        }
                        break;
                    case "video":
                        parts.add("[视频" + name + sourceHint + "]");
                        break;
                    case "file":
                        parts.add("[文件" + name + sourceHint + "]");
                        break;
                    default:
                        parts.add("[附件" + name + sourceHint + "]");
                        break;
                }
            }
        }
        if (parts.isEmpty()) return "[空消息]";
        return String.join(" ", parts);
    }

    /**
     * 在进程退出前可主动调用，触发一次 compact 保证数据文件不会无限膨胀。
     */
    public static void flush() {
        if (!loaded) return;
        if (shouldCompact()) {
            compactFile();
        }
    }

    public static Map<String, Object> getStats() {
        ensureLoaded();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("size", CACHE.size());
        m.put("maxEntries", MAX_ENTRIES);
        m.put("totalLinesOnDisk", totalLinesOnDisk);
        m.put("filePath", REF_INDEX_FILE.toString());
        return m;
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        return s.substring(0, max);
    }
}

