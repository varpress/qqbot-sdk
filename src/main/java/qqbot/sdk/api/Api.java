package qqbot.sdk.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import qqbot.sdk.utils.Platform;
import qqbot.sdk.utils.UploadCache;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.*;
import java.util.regex.Pattern;

/**
 * QQ Bot API 鉴权与请求封装。提供 getAccessToken、getGatewayUrl、发送消息（文本/图片/语音/视频/文件）、上传媒体、后台 Token 刷新等；按 appId 隔离 Token 缓存，支持多实例并发。
 */
public class Api {
    private static final String API_BASE = "https://api.sgroup.qq.com";
    private static final String TOKEN_URL = "https://bots.qq.com/app/getAppAccessToken";
    private static final int DEFAULT_API_TIMEOUT_MS = 30000;
    private static final int FILE_UPLOAD_TIMEOUT_MS = 120000;
    private static final int UPLOAD_MAX_RETRIES = 2;
    private static final int UPLOAD_BASE_DELAY_MS = 1000;
    private static final int TOKEN_EXPIRE_BUFFER_MS = 5 * 60 * 1000;

    private static boolean currentMarkdownSupport = false;
    private static final Map<String, TokenCacheEntry> tokenCacheMap = new ConcurrentHashMap<>();
    private static final Map<String, CompletableFuture<String>> tokenFetchPromises = new ConcurrentHashMap<>();
    private static final Map<String, ExecutorService> backgroundRefreshControllers = new ConcurrentHashMap<>();
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(SerializationFeature.FAIL_ON_EMPTY_BEANS, false)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    static class TokenCacheEntry {
        String token;
        long expiresAt;
        String appId;

        TokenCacheEntry(String token, long expiresAt, String appId) {
            this.token = token;
            this.expiresAt = expiresAt;
            this.appId = appId;
        }
    }

    /**
     * 初始化 API 配置
     */
    public static void initApiConfig(boolean markdownSupport) {
        currentMarkdownSupport = markdownSupport;
    }

    public static boolean isMarkdownSupport() {
        return currentMarkdownSupport;
    }

    /**
     * 获取 AccessToken（带缓存 + singleflight 并发安全）
     */
    public static String getAccessToken(String appId, String clientSecret) throws Exception {
        String normalizedAppId = (appId != null ? appId : "").trim();
        TokenCacheEntry cached = tokenCacheMap.get(normalizedAppId);
        if (cached != null && System.currentTimeMillis() < cached.expiresAt - TOKEN_EXPIRE_BUFFER_MS) {
            return cached.token;
        }
        CompletableFuture<String> existing = tokenFetchPromises.get(normalizedAppId);
        if (existing != null) {
            System.out.println("[qqbot-api:" + normalizedAppId + "] Token fetch in progress, waiting for existing request...");
            return existing.get();
        }
        CompletableFuture<String> fetchPromise = CompletableFuture.supplyAsync(() -> {
            try {
                return doFetchToken(normalizedAppId, clientSecret);
            } finally {
                tokenFetchPromises.remove(normalizedAppId);
            }
        });
        tokenFetchPromises.put(normalizedAppId, fetchPromise);
        return fetchPromise.get();
    }

    private static String doFetchToken(String appId, String clientSecret) {
        try {
            String body = "{\"appId\":\"" + escapeJson(appId) + "\",\"clientSecret\":\"" + escapeJson(clientSecret) + "\"}";
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(TOKEN_URL))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .timeout(Duration.ofSeconds(30))
                    .build();
            System.out.println("[qqbot-api:" + appId + "] >>> POST " + TOKEN_URL);
            HttpResponse<String> res = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            System.out.println("[qqbot-api:" + appId + "] <<< Status: " + res.statusCode() + " " + res.headers().firstValue("Status").orElse(""));
            String rawBody = res.body();
            String logBody = rawBody.replaceAll("\"access_token\"\\s*:\\s*\"[^\"]+\"", "\"access_token\": \"***\"");
            System.out.println("[qqbot-api:" + appId + "] <<< Body: " + logBody);
            @SuppressWarnings("unchecked")
            Map<String, Object> data = MAPPER.readValue(rawBody, Map.class);
            String accessToken = (String) data.get("access_token");
            if (accessToken == null) {
                throw new RuntimeException("Failed to get access_token: " + rawBody);
            }
            long expiresIn = data.containsKey("expires_in") ? Long.parseLong(data.get("expires_in").toString()) : 7200L;
            long expiresAt = System.currentTimeMillis() + expiresIn * 1000;
            tokenCacheMap.put(appId, new TokenCacheEntry(accessToken, expiresAt, appId));
            System.out.println("[qqbot-api:" + appId + "] Token cached, expires at: " + new java.util.Date(expiresAt));
            return accessToken;
        } catch (Exception e) {
            throw new RuntimeException("Network error getting access_token: " + e.getMessage(), e);
        }
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }

    /**
     * 清除 Token 缓存
     */
    public static void clearTokenCache(String appId) {
        if (appId != null && !appId.isEmpty()) {
            String normalized = appId.trim();
            tokenCacheMap.remove(normalized);
            System.out.println("[qqbot-api:" + normalized + "] Token cache cleared manually.");
        } else {
            tokenCacheMap.clear();
            System.out.println("[qqbot-api] All token caches cleared.");
        }
    }

    public static TokenStatus getTokenStatus(String appId) {
        if (tokenFetchPromises.containsKey(appId)) {
            TokenCacheEntry c = tokenCacheMap.get(appId);
            return new TokenStatus("refreshing", c != null ? c.expiresAt : null);
        }
        TokenCacheEntry cached = tokenCacheMap.get(appId);
        if (cached == null) {
            return new TokenStatus("none", null);
        }
        boolean isValid = System.currentTimeMillis() < cached.expiresAt - TOKEN_EXPIRE_BUFFER_MS;
        return new TokenStatus(isValid ? "valid" : "expired", cached.expiresAt);
    }

    /**
     * 获取全局唯一的消息序号（范围 0 ~ 65535）
     */
    public static int getNextMsgSeq(String msgId) {
        long timePart = System.currentTimeMillis() % 100000000;
        int random = ThreadLocalRandom.current().nextInt(65536);
        return (int) ((timePart ^ random) % 65536);
    }

    @SuppressWarnings("unchecked")
    public static <T> T apiRequest(String accessToken, String method, String path, Object body, Integer timeoutMs) throws Exception {
        String url = API_BASE + path;
        boolean isFileUpload = path != null && path.contains("/files");
        int timeout = timeoutMs != null ? timeoutMs : (isFileUpload ? FILE_UPLOAD_TIMEOUT_MS : DEFAULT_API_TIMEOUT_MS);
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Authorization", "QQBot " + accessToken)
                .header("Content-Type", "application/json")
                .timeout(Duration.ofMillis(timeout));
        if (body != null) {
            String bodyStr = MAPPER.writeValueAsString(body);
            builder.method(method, HttpRequest.BodyPublishers.ofString(bodyStr, StandardCharsets.UTF_8));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        HttpRequest req = builder.build();
        System.out.println("[qqbot-api] >>> " + method + " " + url + " (timeout: " + timeout + "ms)");
        HttpResponse<String> res = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        System.out.println("[qqbot-api] <<< Status: " + res.statusCode());
        String rawBody = res.body();
        Object data = MAPPER.readValue(rawBody, Object.class);
        if (res.statusCode() < 200 || res.statusCode() >= 300) {
            Map<String, Object> err = data instanceof Map ? (Map<String, Object>) data : Map.of();
            throw new RuntimeException("API Error [" + path + "]: " + err.getOrDefault("message", rawBody));
        }
        return (T) data;
    }

    public static <T> T apiRequest(String accessToken, String method, String path, Object body) throws Exception {
        return apiRequest(accessToken, method, path, body, null);
    }

    private static <T> T apiRequestWithRetry(String accessToken, String method, String path, Object body) throws Exception {
        Exception lastError = null;
        for (int attempt = 0; attempt <= UPLOAD_MAX_RETRIES; attempt++) {
            try {
                return apiRequest(accessToken, method, path, body);
            } catch (Exception err) {
                lastError = err;
                String msg = err.getMessage();
                if (msg != null && (msg.contains("400") || msg.contains("401") || msg.contains("Invalid")
                        || msg.contains("上传超时") || msg.contains("timeout") || msg.contains("Timeout"))) {
                    throw err;
                }
                if (attempt < UPLOAD_MAX_RETRIES) {
                    int delay = UPLOAD_BASE_DELAY_MS * (1 << attempt);
                    System.out.println("[qqbot-api] Upload attempt " + (attempt + 1) + " failed, retrying in " + delay + "ms: " + msg.substring(0, Math.min(100, msg.length())));
                    Thread.sleep(delay);
                }
            }
        }
        throw lastError;
    }

    public static String getGatewayUrl(String accessToken) throws Exception {
        Map<String, Object> data = apiRequest(accessToken, "GET", "/gateway", null);
        return (String) data.get("url");
    }

    private static Map<String, Object> buildMessageBody(String content, String msgId, int msgSeq) {
        Map<String, Object> body = new java.util.HashMap<>();
        if (currentMarkdownSupport) {
            body.put("markdown", Map.of("content", content));
            body.put("msg_type", 2);
            body.put("msg_seq", msgSeq);
        } else {
            body.put("content", content);
            body.put("msg_type", 0);
            body.put("msg_seq", msgSeq);
        }
        if (msgId != null && !msgId.isEmpty()) body.put("msg_id", msgId);
        return body;
    }

    public static MessageResponse sendC2CMessage(String accessToken, String openid, String content, String msgId) throws Exception {
        int msgSeq = (msgId != null && !msgId.isEmpty()) ? getNextMsgSeq(msgId) : 1;
        Map<String, Object> body = buildMessageBody(content, msgId, msgSeq);
        return MAPPER.convertValue(apiRequest(accessToken, "POST", "/v2/users/" + openid + "/messages", body), MessageResponse.class);
    }

    public static void sendC2CInputNotify(String accessToken, String openid, String msgId, int inputSecond) throws Exception {
        int msgSeq = (msgId != null && !msgId.isEmpty()) ? getNextMsgSeq(msgId) : 1;
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("msg_type", 6);
        body.put("input_notify", Map.of("input_type", 1, "input_second", inputSecond));
        body.put("msg_seq", msgSeq);
        if (msgId != null && !msgId.isEmpty()) body.put("msg_id", msgId);
        apiRequest(accessToken, "POST", "/v2/users/" + openid + "/messages", body);
    }

    public static void sendC2CInputNotify(String accessToken, String openid, String msgId) throws Exception {
        sendC2CInputNotify(accessToken, openid, msgId, 60);
    }

    public static Map<String, Object> sendChannelMessage(String accessToken, String channelId, String content, String msgId) throws Exception {
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("content", content);
        if (msgId != null && !msgId.isEmpty()) body.put("msg_id", msgId);
        return apiRequest(accessToken, "POST", "/channels/" + channelId + "/messages", body);
    }

    public static MessageResponse sendGroupMessage(String accessToken, String groupOpenid, String content, String msgId) throws Exception {
        int msgSeq = (msgId != null && !msgId.isEmpty()) ? getNextMsgSeq(msgId) : 1;
        Map<String, Object> body = buildMessageBody(content, msgId, msgSeq);
        return MAPPER.convertValue(apiRequest(accessToken, "POST", "/v2/groups/" + groupOpenid + "/messages", body), MessageResponse.class);
    }

    private static Map<String, Object> buildProactiveMessageBody(String content) {
        if (content == null || content.trim().isEmpty()) {
            throw new IllegalArgumentException("主动消息内容不能为空 (markdown.content is empty)");
        }
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("content", content);
        if (currentMarkdownSupport) {
            body.put("markdown", Map.of("content", content));
            body.put("msg_type", 2);
        } else {
            body.put("msg_type", 0);
        }
        body.put("msg_seq", 1);
        return body;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> sendProactiveC2CMessage(String accessToken, String openid, String content) throws Exception {
        return apiRequest(accessToken, "POST", "/v2/users/" + openid + "/messages", buildProactiveMessageBody(content));
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> sendProactiveGroupMessage(String accessToken, String groupOpenid, String content) throws Exception {
        return apiRequest(accessToken, "POST", "/v2/groups/" + groupOpenid + "/messages", buildProactiveMessageBody(content));
    }

    // ---------- 富媒体上传与发送 ----------

    public static UploadMediaResponse uploadC2CMedia(String accessToken, String openid, MediaFileType fileType,
                                                     String url, String fileData, boolean srvSendMsg, String fileName) throws Exception {
        if ((url == null || url.isEmpty()) && (fileData == null || fileData.isEmpty())) {
            throw new IllegalArgumentException("uploadC2CMedia: url or fileData is required");
        }
        if (fileData != null && !fileData.isEmpty()) {
            String contentHash = UploadCache.computeFileHash(fileData);
            String cached = UploadCache.getCachedFileInfo(contentHash, "c2c", openid, fileType.getValue());
            if (cached != null) {
                UploadMediaResponse r = new UploadMediaResponse();
                r.setFileUuid("");
                r.setFileInfo(cached);
                r.setTtl(0);
                return r;
            }
        }
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("file_type", fileType.getValue());
        body.put("srv_send_msg", srvSendMsg);
        if (url != null && !url.isEmpty()) body.put("url", url);
        else if (fileData != null) body.put("file_data", fileData);
        if (fileType == MediaFileType.FILE && fileName != null && !fileName.isEmpty()) {
            body.put("file_name", Platform.sanitizeFileName(fileName));
        }
        UploadMediaResponse result = MAPPER.convertValue(
                apiRequestWithRetry(accessToken, "POST", "/v2/users/" + openid + "/files", body),
                UploadMediaResponse.class);
        if (fileData != null && result.getFileInfo() != null && result.getTtl() > 0) {
            String contentHash = UploadCache.computeFileHash(fileData);
            UploadCache.setCachedFileInfo(contentHash, "c2c", openid, fileType.getValue(),
                    result.getFileInfo(), result.getFileUuid(), result.getTtl());
        }
        return result;
    }

    public static UploadMediaResponse uploadC2CMedia(String accessToken, String openid, MediaFileType fileType, String url, String fileData) throws Exception {
        return uploadC2CMedia(accessToken, openid, fileType, url, fileData, false, null);
    }

    public static UploadMediaResponse uploadGroupMedia(String accessToken, String groupOpenid, MediaFileType fileType,
                                                       String url, String fileData, boolean srvSendMsg, String fileName) throws Exception {
        if ((url == null || url.isEmpty()) && (fileData == null || fileData.isEmpty())) {
            throw new IllegalArgumentException("uploadGroupMedia: url or fileData is required");
        }
        if (fileData != null && !fileData.isEmpty()) {
            String contentHash = UploadCache.computeFileHash(fileData);
            String cached = UploadCache.getCachedFileInfo(contentHash, "group", groupOpenid, fileType.getValue());
            if (cached != null) {
                UploadMediaResponse r = new UploadMediaResponse();
                r.setFileUuid("");
                r.setFileInfo(cached);
                r.setTtl(0);
                return r;
            }
        }
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("file_type", fileType.getValue());
        body.put("srv_send_msg", srvSendMsg);
        if (url != null && !url.isEmpty()) body.put("url", url);
        else if (fileData != null) body.put("file_data", fileData);
        if (fileType == MediaFileType.FILE && fileName != null && !fileName.isEmpty()) {
            body.put("file_name", Platform.sanitizeFileName(fileName));
        }
        UploadMediaResponse result = MAPPER.convertValue(
                apiRequestWithRetry(accessToken, "POST", "/v2/groups/" + groupOpenid + "/files", body),
                UploadMediaResponse.class);
        if (fileData != null && result.getFileInfo() != null && result.getTtl() > 0) {
            String contentHash = UploadCache.computeFileHash(fileData);
            UploadCache.setCachedFileInfo(contentHash, "group", groupOpenid, fileType.getValue(),
                    result.getFileInfo(), result.getFileUuid(), result.getTtl());
        }
        return result;
    }

    public static UploadMediaResponse uploadGroupMedia(String accessToken, String groupOpenid, MediaFileType fileType, String url, String fileData) throws Exception {
        return uploadGroupMedia(accessToken, groupOpenid, fileType, url, fileData, false, null);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> sendC2CMediaMessage(String accessToken, String openid, String fileInfo, String msgId, String content) throws Exception {
        int msgSeq = (msgId != null && !msgId.isEmpty()) ? getNextMsgSeq(msgId) : 1;
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("msg_type", 7);
        body.put("media", Map.of("file_info", fileInfo));
        body.put("msg_seq", msgSeq);
        if (content != null && !content.isEmpty()) body.put("content", content);
        if (msgId != null && !msgId.isEmpty()) body.put("msg_id", msgId);
        return (Map<String, Object>) apiRequest(accessToken, "POST", "/v2/users/" + openid + "/messages", body);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> sendGroupMediaMessage(String accessToken, String groupOpenid, String fileInfo, String msgId, String content) throws Exception {
        int msgSeq = (msgId != null && !msgId.isEmpty()) ? getNextMsgSeq(msgId) : 1;
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("msg_type", 7);
        body.put("media", Map.of("file_info", fileInfo));
        body.put("msg_seq", msgSeq);
        if (content != null && !content.isEmpty()) body.put("content", content);
        if (msgId != null && !msgId.isEmpty()) body.put("msg_id", msgId);
        return (Map<String, Object>) apiRequest(accessToken, "POST", "/v2/groups/" + groupOpenid + "/messages", body);
    }

    private static final Pattern DATA_URL_PATTERN = Pattern.compile("^data:([^;]+);base64,(.+)$");

    public static Map<String, Object> sendC2CImageMessage(String accessToken, String openid, String imageUrl, String msgId, String content) throws Exception {
        UploadMediaResponse uploadResult;
        if (imageUrl != null && imageUrl.startsWith("data:")) {
            java.util.regex.Matcher m = DATA_URL_PATTERN.matcher(imageUrl);
            if (!m.find()) throw new IllegalArgumentException("Invalid Base64 Data URL format");
            uploadResult = uploadC2CMedia(accessToken, openid, MediaFileType.IMAGE, null, m.group(2), false, null);
        } else {
            uploadResult = uploadC2CMedia(accessToken, openid, MediaFileType.IMAGE, imageUrl, null, false, null);
        }
        return sendC2CMediaMessage(accessToken, openid, uploadResult.getFileInfo(), msgId, content);
    }

    public static Map<String, Object> sendGroupImageMessage(String accessToken, String groupOpenid, String imageUrl, String msgId, String content) throws Exception {
        UploadMediaResponse uploadResult;
        if (imageUrl != null && imageUrl.startsWith("data:")) {
            java.util.regex.Matcher m = DATA_URL_PATTERN.matcher(imageUrl);
            if (!m.find()) throw new IllegalArgumentException("Invalid Base64 Data URL format");
            uploadResult = uploadGroupMedia(accessToken, groupOpenid, MediaFileType.IMAGE, null, m.group(2), false, null);
        } else {
            uploadResult = uploadGroupMedia(accessToken, groupOpenid, MediaFileType.IMAGE, imageUrl, null, false, null);
        }
        return sendGroupMediaMessage(accessToken, groupOpenid, uploadResult.getFileInfo(), msgId, content);
    }

    public static Map<String, Object> sendC2CVoiceMessage(String accessToken, String openid, String voiceBase64, String msgId) throws Exception {
        UploadMediaResponse uploadResult = uploadC2CMedia(accessToken, openid, MediaFileType.VOICE, null, voiceBase64, false, null);
        return sendC2CMediaMessage(accessToken, openid, uploadResult.getFileInfo(), msgId, null);
    }

    public static Map<String, Object> sendGroupVoiceMessage(String accessToken, String groupOpenid, String voiceBase64, String msgId) throws Exception {
        UploadMediaResponse uploadResult = uploadGroupMedia(accessToken, groupOpenid, MediaFileType.VOICE, null, voiceBase64, false, null);
        return sendGroupMediaMessage(accessToken, groupOpenid, uploadResult.getFileInfo(), msgId, null);
    }

    public static Map<String, Object> sendC2CFileMessage(String accessToken, String openid, String fileBase64, String fileUrl, String msgId, String fileName) throws Exception {
        UploadMediaResponse uploadResult = uploadC2CMedia(accessToken, openid, MediaFileType.FILE, fileUrl, fileBase64, false, fileName);
        return sendC2CMediaMessage(accessToken, openid, uploadResult.getFileInfo(), msgId, null);
    }

    public static Map<String, Object> sendGroupFileMessage(String accessToken, String groupOpenid, String fileBase64, String fileUrl, String msgId, String fileName) throws Exception {
        UploadMediaResponse uploadResult = uploadGroupMedia(accessToken, groupOpenid, MediaFileType.FILE, fileUrl, fileBase64, false, fileName);
        return sendGroupMediaMessage(accessToken, groupOpenid, uploadResult.getFileInfo(), msgId, null);
    }

    public static Map<String, Object> sendC2CVideoMessage(String accessToken, String openid, String videoUrl, String videoBase64, String msgId, String content) throws Exception {
        UploadMediaResponse uploadResult = uploadC2CMedia(accessToken, openid, MediaFileType.VIDEO, videoUrl, videoBase64, false, null);
        return sendC2CMediaMessage(accessToken, openid, uploadResult.getFileInfo(), msgId, content);
    }

    public static Map<String, Object> sendGroupVideoMessage(String accessToken, String groupOpenid, String videoUrl, String videoBase64, String msgId, String content) throws Exception {
        UploadMediaResponse uploadResult = uploadGroupMedia(accessToken, groupOpenid, MediaFileType.VIDEO, videoUrl, videoBase64, false, null);
        return sendGroupMediaMessage(accessToken, groupOpenid, uploadResult.getFileInfo(), msgId, content);
    }

    // ---------- 后台 Token 刷新 ----------

    public static void startBackgroundTokenRefresh(String appId, String clientSecret, BackgroundTokenRefreshOptions options) {
        if (backgroundRefreshControllers.containsKey(appId)) {
            System.out.println("[qqbot-api:" + appId + "] Background token refresh already running");
            return;
        }
        long refreshAheadMs = options != null && options.getRefreshAheadMs() != null ? options.getRefreshAheadMs() : 5 * 60 * 1000;
        long randomOffsetMs = options != null && options.getRandomOffsetMs() != null ? options.getRandomOffsetMs() : 30 * 1000;
        long minRefreshIntervalMs = options != null && options.getMinRefreshIntervalMs() != null ? options.getMinRefreshIntervalMs() : 60 * 1000;
        long retryDelayMs = options != null && options.getRetryDelayMs() != null ? options.getRetryDelayMs() : 5 * 1000;
        BackgroundTokenRefreshOptions.BackgroundTokenRefreshLog log = options != null ? options.getLog() : null;
        ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "qqbot-token-refresh-" + appId);
            t.setDaemon(true);
            return t;
        });
        backgroundRefreshControllers.put(appId, executor);
        Runnable refreshLoop = new Runnable() {
            @Override
            public void run() {
                if (log != null) log.info("[qqbot-api:" + appId + "] Background token refresh started");
                while (true) {
                    try {
                        getAccessToken(appId, clientSecret);
                        TokenCacheEntry cached = tokenCacheMap.get(appId);
                        if (cached != null) {
                            long expiresIn = cached.expiresAt - System.currentTimeMillis();
                            long randomOffset = (long) (Math.random() * randomOffsetMs);
                            long refreshIn = Math.max(expiresIn - refreshAheadMs - randomOffset, minRefreshIntervalMs);
                            if (log != null)
                                log.debug("[qqbot-api:" + appId + "] Token valid, next refresh in " + (refreshIn / 1000) + "s");
                            Thread.sleep(refreshIn);
                        } else {
                            if (log != null) log.debug("[qqbot-api:" + appId + "] No cached token, retrying soon");
                            Thread.sleep(minRefreshIntervalMs);
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    } catch (Exception err) {
                        if (log != null)
                            log.error("[qqbot-api:" + appId + "] Background token refresh failed: " + err.getMessage());
                        try {
                            Thread.sleep(retryDelayMs);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                }
                backgroundRefreshControllers.remove(appId);
                if (log != null) log.info("[qqbot-api:" + appId + "] Background token refresh stopped");
            }
        };
        executor.submit(refreshLoop);
    }

    public static void stopBackgroundTokenRefresh(String appId) {
        if (appId != null && !appId.isEmpty()) {
            ExecutorService exec = backgroundRefreshControllers.remove(appId);
            if (exec != null) exec.shutdownNow();
        } else {
            for (ExecutorService exec : backgroundRefreshControllers.values()) {
                exec.shutdownNow();
            }
            backgroundRefreshControllers.clear();
        }
    }

    public static boolean isBackgroundTokenRefreshRunning(String appId) {
        if (appId != null && !appId.isEmpty()) {
            return backgroundRefreshControllers.containsKey(appId);
        }
        return !backgroundRefreshControllers.isEmpty();
    }
}
