package qqbot.sdk.outbound;

import qqbot.sdk.api.Api;
import qqbot.sdk.api.MessageResponse;
import qqbot.sdk.types.ResolvedQQBotAccount;
import qqbot.sdk.utils.FileUtils;
import qqbot.sdk.utils.MediaTags;
import qqbot.sdk.utils.Platform;
import qqbot.sdk.utils.AudioConvert;
import qqbot.sdk.utils.payload.Payload;

import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * QQ Bot 消息发送模块。提供回复限流、目标解析（c2c/group/channel）、文本/主动/富媒体/定时消息发送，支持 &lt;qqimg&gt;/&lt;qqvoice&gt;/&lt;qqfile&gt;/&lt;qqvideo&gt; 标签解析。
 */
public class Outbound {
    private static final int MESSAGE_REPLY_LIMIT = 4;
    private static final long MESSAGE_REPLY_TTL_MS = 60 * 60 * 1000L;
    private static final int CLEANUP_THRESHOLD = 10000;
    private static final Pattern MEDIA_TAG = Pattern.compile("<(qqimg|qqvoice|qqvideo|qqfile)>([^<>]+)</(?:qqimg|qqvoice|qqvideo|qqfile|img)>", Pattern.CASE_INSENSITIVE);

    private static class MessageReplyRecord {
        int count;
        long firstReplyAt;
    }

    private static final Map<String, MessageReplyRecord> messageReplyTracker = new ConcurrentHashMap<>();

    private static volatile AudioConvert audioConvert = new AudioConvert();

    public static void setAudioConvert(AudioConvert ac) {
        audioConvert = ac != null ? ac : new AudioConvert();
    }

    public static AudioConvert getAudioConvert() {
        return audioConvert;
    }

    // ---------- 限流 ----------
    public static ReplyLimitResult checkMessageReplyLimit(String messageId) {
        long now = System.currentTimeMillis();
        if (messageReplyTracker.size() > CLEANUP_THRESHOLD) {
            messageReplyTracker.entrySet().removeIf(e -> now - e.getValue().firstReplyAt > MESSAGE_REPLY_TTL_MS);
        }
        ReplyLimitResult result = new ReplyLimitResult();
        MessageReplyRecord record = messageReplyTracker.get(messageId);
        if (record == null) {
            result.setAllowed(true);
            result.setRemaining(MESSAGE_REPLY_LIMIT);
            result.setShouldFallbackToProactive(false);
            return result;
        }
        if (now - record.firstReplyAt > MESSAGE_REPLY_TTL_MS) {
            result.setAllowed(false);
            result.setRemaining(0);
            result.setShouldFallbackToProactive(true);
            result.setFallbackReason("expired");
            result.setMessage("消息已超过1小时有效期，将使用主动消息发送");
            return result;
        }
        int remaining = MESSAGE_REPLY_LIMIT - record.count;
        if (remaining <= 0) {
            result.setAllowed(false);
            result.setRemaining(0);
            result.setShouldFallbackToProactive(true);
            result.setFallbackReason("limit_exceeded");
            result.setMessage("该消息已达到1小时内最大回复次数(" + MESSAGE_REPLY_LIMIT + "次)，将使用主动消息发送");
            return result;
        }
        result.setAllowed(true);
        result.setRemaining(remaining);
        result.setShouldFallbackToProactive(false);
        return result;
    }

    public static void recordMessageReply(String messageId) {
        long now = System.currentTimeMillis();
        messageReplyTracker.compute(messageId, (k, v) -> {
            if (v == null) {
                MessageReplyRecord r = new MessageReplyRecord();
                r.count = 1;
                r.firstReplyAt = now;
                return r;
            }
            if (now - v.firstReplyAt > MESSAGE_REPLY_TTL_MS) {
                v.count = 1;
                v.firstReplyAt = now;
            } else {
                v.count++;
            }
            return v;
        });
    }

    public static Map<String, Object> getMessageReplyStats() {
        int totalReplies = 0;
        for (MessageReplyRecord r : messageReplyTracker.values()) totalReplies += r.count;
        Map<String, Object> m = new HashMap<>();
        m.put("trackedMessages", messageReplyTracker.size());
        m.put("totalReplies", totalReplies);
        return m;
    }

    public static Map<String, Object> getMessageReplyConfig() {
        Map<String, Object> m = new HashMap<>();
        m.put("limit", MESSAGE_REPLY_LIMIT);
        m.put("ttlMs", MESSAGE_REPLY_TTL_MS);
        m.put("ttlHours", MESSAGE_REPLY_TTL_MS / (60 * 60 * 1000));
        return m;
    }

    // ---------- parseTarget ----------
    public static ParseTargetResult parseTarget(String to) {
        String id = to != null ? to.replaceFirst("(?i)^qqbot:", "").trim() : "";
        if (id.startsWith("c2c:")) {
            String userId = id.substring(4).trim();
            if (userId.isEmpty())
                throw new IllegalArgumentException("Invalid c2c target format: " + to + " - missing user ID");
            return new ParseTargetResult("c2c", userId);
        }
        if (id.startsWith("group:")) {
            String groupId = id.substring(6).trim();
            if (groupId.isEmpty())
                throw new IllegalArgumentException("Invalid group target format: " + to + " - missing group ID");
            return new ParseTargetResult("group", groupId);
        }
        if (id.startsWith("channel:")) {
            String channelId = id.substring(8).trim();
            if (channelId.isEmpty())
                throw new IllegalArgumentException("Invalid channel target format: " + to + " - missing channel ID");
            return new ParseTargetResult("channel", channelId);
        }
        if (id.isEmpty()) throw new IllegalArgumentException("Invalid target format: " + to + " - empty ID");
        return new ParseTargetResult("c2c", id);
    }

    // ---------- sendText（纯文本路径 + 简单媒体队列） ----------
    public static OutboundResult sendText(OutboundContext ctx) {
        String to = ctx.getTo();
        ResolvedQQBotAccount account = ctx.getAccount();
        String text = ctx.getText();
        String replyToId = ctx.getReplyToId();
        boolean fallbackToProactive = false;

        if (replyToId != null && !replyToId.isEmpty()) {
            ReplyLimitResult limitCheck = checkMessageReplyLimit(replyToId);
            if (!limitCheck.isAllowed()) {
                if (limitCheck.isShouldFallbackToProactive()) {
                    fallbackToProactive = true;
                    replyToId = null;
                } else {
                    return OutboundResult.error(limitCheck.getMessage());
                }
            }
        }

        text = text != null ? MediaTags.normalizeMediaTags(text) : "";
        List<SendQueueItem> queue = buildSendQueue(text);
        if (!queue.isEmpty()) {
            return sendQueue(ctx, queue, replyToId, fallbackToProactive);
        }

        if (replyToId == null && (text == null || text.trim().isEmpty())) {
            return OutboundResult.error("主动消息必须有内容 (--message 参数不能为空)");
        }
        if (account.getAppId() == null || account.getAppId().isEmpty() || account.getClientSecret() == null || account.getClientSecret().isEmpty()) {
            return OutboundResult.error("QQBot not configured (missing appId or clientSecret)");
        }
        try {
            String token = Api.getAccessToken(account.getAppId(), account.getClientSecret());
            ParseTargetResult target = parseTarget(to);
            if (replyToId == null) {
                return sendProactiveToTarget(token, target, text);
            }
            OutboundResult r = sendReplyToTarget(token, target, text, replyToId);
            if (r.getError() == null) recordMessageReply(replyToId);
            return r;
        } catch (Exception e) {
            OutboundResult r = new OutboundResult();
            r.setError(e.getMessage());
            return r;
        }
    }

    private static class SendQueueItem {
        String type; // text, image, voice, video, file
        String content;

        SendQueueItem(String type, String content) {
            this.type = type;
            this.content = content;
        }
    }

    private static List<SendQueueItem> buildSendQueue(String text) {
        List<SendQueueItem> queue = new ArrayList<>();
        Matcher m = MEDIA_TAG.matcher(text);
        int lastEnd = 0;
        while (m.find()) {
            String before = text.substring(lastEnd, m.start()).replaceAll("\n{3,}", "\n\n").trim();
            if (!before.isEmpty()) queue.add(new SendQueueItem("text", before));
            String tag = m.group(1).toLowerCase();
            String content = (m.group(2) != null ? m.group(2).trim() : "");
            if (content.startsWith("MEDIA:")) content = content.substring(6).trim();
            content = Platform.normalizePath(content).replace("\\\\", "\\");
            if (!content.isEmpty()) {
                if ("qqvoice".equals(tag)) queue.add(new SendQueueItem("voice", content));
                else if ("qqvideo".equals(tag)) queue.add(new SendQueueItem("video", content));
                else if ("qqfile".equals(tag)) queue.add(new SendQueueItem("file", content));
                else queue.add(new SendQueueItem("image", content));
            }
            lastEnd = m.end();
        }
        String after = text.substring(lastEnd).replaceAll("\n{3,}", "\n\n").trim();
        if (!after.isEmpty()) queue.add(new SendQueueItem("text", after));
        return queue;
    }

    private static OutboundResult sendQueue(OutboundContext ctx, List<SendQueueItem> queue, String replyToId, boolean fallbackToProactive) {
        ResolvedQQBotAccount account = ctx.getAccount();
        if (account.getAppId() == null || account.getAppId().isEmpty() || account.getClientSecret() == null || account.getClientSecret().isEmpty()) {
            return OutboundResult.error("QQBot not configured (missing appId or clientSecret)");
        }
        String to = ctx.getTo();
        try {
            String token = Api.getAccessToken(account.getAppId(), account.getClientSecret());
            ParseTargetResult target = parseTarget(to);
            OutboundResult lastResult = new OutboundResult();
            for (SendQueueItem item : queue) {
                try {
                    if ("text".equals(item.type)) {
                        if (replyToId != null) {
                            lastResult = sendReplyToTarget(token, target, item.content, replyToId);
                            if (lastResult.getError() == null) recordMessageReply(replyToId);
                        } else {
                            lastResult = sendProactiveToTarget(token, target, item.content);
                        }
                    } else if ("image".equals(item.type)) {
                        lastResult = sendImageItem(token, target, item.content, replyToId);
                    } else if ("voice".equals(item.type)) {
                        lastResult = sendVoiceItemOrTTS(ctx, token, target, item.content, replyToId);
                    } else if ("video".equals(item.type)) {
                        lastResult = sendVideoItem(token, target, item.content, replyToId);
                    } else if ("file".equals(item.type)) {
                        lastResult = sendFileItem(token, target, item.content, replyToId);
                    }
                } catch (Exception e) {
                    System.err.println("[qqbot] sendText: Failed to send " + item.type + ": " + e.getMessage());
                }
            }
            return lastResult;
        } catch (Exception e) {
            return OutboundResult.error(e.getMessage());
        }
    }

    private static OutboundResult sendImageItem(String token, ParseTargetResult target, String imagePath, String replyToId) throws Exception {
        boolean isHttp = imagePath.startsWith("http://") || imagePath.startsWith("https://");
        String imageUrl = imagePath;
        if (!isHttp && !imagePath.startsWith("data:")) {
            if (!java.nio.file.Files.exists(Paths.get(imagePath)))
                return OutboundResult.error("Image file not found: " + imagePath);
            FileUtils.FileSizeCheckResult sizeCheck = FileUtils.checkFileSize(imagePath);
            if (!sizeCheck.isOk()) return OutboundResult.error(sizeCheck.getError());
            byte[] buf = FileUtils.readFileAsync(imagePath);
            String ext = imagePath.contains(".") ? imagePath.substring(imagePath.lastIndexOf('.')).toLowerCase() : "";
            String mime = ".jpg".equals(ext) || ".jpeg".equals(ext) ? "image/jpeg" : ".png".equals(ext) ? "image/png" : ".gif".equals(ext) ? "image/gif" : ".webp".equals(ext) ? "image/webp" : ".bmp".equals(ext) ? "image/bmp" : "image/png";
            imageUrl = "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(buf);
        }
        if ("c2c".equals(target.getType())) {
            Map<String, Object> res = Api.sendC2CImageMessage(token, target.getId(), imageUrl, replyToId, null);
            return fromMapResult(res);
        }
        if ("group".equals(target.getType())) {
            Map<String, Object> res = Api.sendGroupImageMessage(token, target.getId(), imageUrl, replyToId, null);
            return fromMapResult(res);
        }
        if (isHttp) {
            Map<String, Object> res = Api.sendChannelMessage(token, target.getId(), "![](" + imagePath + ")", replyToId);
            return fromMapResult(res);
        }
        return new OutboundResult();
    }

    /**
     * 当 content 像纯文本（非路径）且 ctx 提供 cfg 时，用 resolveTTSConfig + textToSilk 生成语音并发送；
     * 否则按路径处理（waitForFile + audioFileToSilkBase64）。
     */
    @SuppressWarnings("unchecked")
    private static OutboundResult sendVoiceItemOrTTS(OutboundContext ctx, String token, ParseTargetResult target, String content, String replyToId) throws Exception {
        if (isLikelyTTSText(content) && ctx.getCfg() != null) {
            Map<String, Object> cfg = ctx.getCfg() instanceof Map ? (Map<String, Object>) ctx.getCfg() : null;
            AudioConvert.TTSConfig ttsCfg = cfg != null ? AudioConvert.resolveTTSConfig(cfg) : null;
            if (ttsCfg != null && content != null && !content.trim().isEmpty()) {
                String ttsDir = Platform.getDataDir("tts");
                AudioConvert.TextToSilkResult r = audioConvert.textToSilk(content.trim(), ttsCfg, ttsDir);
                if (r != null && r.getSilkBase64() != null && !r.getSilkBase64().isEmpty())
                    return sendVoiceWithSilkBase64(token, target, r.getSilkBase64(), replyToId);
                return OutboundResult.error("TTS 生成失败（可能未实现 SILK 编码），请使用语音文件路径或检查 TTS 配置");
            }
        }
        return sendVoiceItem(token, target, content, replyToId);
    }

    /**
     * 判断是否像「要读出来的文字」而非文件路径：无路径分隔符、无常见音频扩展名。
     */
    private static boolean isLikelyTTSText(String content) {
        if (content == null || content.isEmpty()) return false;
        String s = content.trim();
        if (s.contains("\\") || s.contains("/")) return false;
        String lower = s.toLowerCase();
        if (lower.endsWith(".silk") || lower.endsWith(".slk") || lower.endsWith(".wav") || lower.endsWith(".mp3")
                || lower.endsWith(".ogg") || lower.endsWith(".amr") || lower.endsWith(".pcm") || lower.endsWith(".slac"))
            return false;
        return true;
    }

    private static OutboundResult sendVoiceWithSilkBase64(String token, ParseTargetResult target, String silkBase64, String replyToId) throws Exception {
        if ("c2c".equals(target.getType()))
            return fromMapResult(Api.sendC2CVoiceMessage(token, target.getId(), silkBase64, replyToId));
        if ("group".equals(target.getType()))
            return fromMapResult(Api.sendGroupVoiceMessage(token, target.getId(), silkBase64, replyToId));
        return fromMapResult(Api.sendChannelMessage(token, target.getId(), "[语音消息暂不支持频道发送]", replyToId));
    }

    private static OutboundResult sendVoiceItem(String token, ParseTargetResult target, String voicePath, String replyToId) throws Exception {
        long fileSize = audioConvert.waitForFile(voicePath);
        if (fileSize == 0) {
            try {
                if ("c2c".equals(target.getType()))
                    Api.sendC2CMessage(token, target.getId(), "语音生成失败，请稍后重试", replyToId);
                else if ("group".equals(target.getType()))
                    Api.sendGroupMessage(token, target.getId(), "语音生成失败，请稍后重试", replyToId);
            } catch (Exception ignored) {
            }
            return new OutboundResult();
        }
        List<String> direct = null;
        String silkBase64 = audioConvert.audioFileToSilkBase64(voicePath, direct);
        if (silkBase64 == null) {
            try {
                if ("c2c".equals(target.getType()))
                    Api.sendC2CMessage(token, target.getId(), "语音格式转换失败，请稍后重试", replyToId);
                else if ("group".equals(target.getType()))
                    Api.sendGroupMessage(token, target.getId(), "语音格式转换失败，请稍后重试", replyToId);
            } catch (Exception ignored) {
            }
            return new OutboundResult();
        }
        return sendVoiceWithSilkBase64(token, target, silkBase64, replyToId);
    }

    private static OutboundResult sendVideoItem(String token, ParseTargetResult target, String videoPath, String replyToId) throws Exception {
        boolean isHttp = videoPath.startsWith("http://") || videoPath.startsWith("https://");
        if (isHttp) {
            if ("c2c".equals(target.getType()))
                return fromMapResult(Api.sendC2CVideoMessage(token, target.getId(), videoPath, null, replyToId, null));
            if ("group".equals(target.getType()))
                return fromMapResult(Api.sendGroupVideoMessage(token, target.getId(), videoPath, null, replyToId, null));
        } else {
            if (!FileUtils.fileExistsAsync(videoPath)) return OutboundResult.error("Video file not found");
            FileUtils.FileSizeCheckResult sc = FileUtils.checkFileSize(videoPath);
            if (!sc.isOk()) return OutboundResult.error(sc.getError());
            byte[] buf = FileUtils.readFileAsync(videoPath);
            String b64 = Base64.getEncoder().encodeToString(buf);
            if ("c2c".equals(target.getType()))
                return fromMapResult(Api.sendC2CVideoMessage(token, target.getId(), null, b64, replyToId, null));
            if ("group".equals(target.getType()))
                return fromMapResult(Api.sendGroupVideoMessage(token, target.getId(), null, b64, replyToId, null));
        }
        Map<String, Object> r = Api.sendChannelMessage(token, target.getId(), "[视频消息暂不支持频道发送]", replyToId);
        return fromMapResult(r);
    }

    private static OutboundResult sendFileItem(String token, ParseTargetResult target, String filePath, String replyToId) throws Exception {
        boolean isHttp = filePath.startsWith("http://") || filePath.startsWith("https://");
        String fileName = Platform.sanitizeFileName(Paths.get(filePath).getFileName().toString());
        if (isHttp) {
            if ("c2c".equals(target.getType()))
                return fromMapResult(Api.sendC2CFileMessage(token, target.getId(), null, filePath, replyToId, fileName));
            if ("group".equals(target.getType()))
                return fromMapResult(Api.sendGroupFileMessage(token, target.getId(), null, filePath, replyToId, fileName));
        } else {
            if (!FileUtils.fileExistsAsync(filePath)) return OutboundResult.error("File not found");
            FileUtils.FileSizeCheckResult sc = FileUtils.checkFileSize(filePath);
            if (!sc.isOk()) return OutboundResult.error(sc.getError());
            byte[] buf = FileUtils.readFileAsync(filePath);
            String b64 = Base64.getEncoder().encodeToString(buf);
            if ("c2c".equals(target.getType()))
                return fromMapResult(Api.sendC2CFileMessage(token, target.getId(), b64, null, replyToId, fileName));
            if ("group".equals(target.getType()))
                return fromMapResult(Api.sendGroupFileMessage(token, target.getId(), b64, null, replyToId, fileName));
        }
        Map<String, Object> r = Api.sendChannelMessage(token, target.getId(), "[文件消息暂不支持频道发送]", replyToId);
        return fromMapResult(r);
    }

    private static OutboundResult sendProactiveToTarget(String token, ParseTargetResult target, String text) throws Exception {
        if ("c2c".equals(target.getType()))
            return fromMapResult(Api.sendProactiveC2CMessage(token, target.getId(), text));
        if ("group".equals(target.getType()))
            return fromMapResult(Api.sendProactiveGroupMessage(token, target.getId(), text));
        Map<String, Object> r = Api.sendChannelMessage(token, target.getId(), text, null);
        return fromMapResult(r);
    }

    private static OutboundResult sendReplyToTarget(String token, ParseTargetResult target, String text, String replyToId) throws Exception {
        if ("c2c".equals(target.getType()))
            return fromMessageResponse(Api.sendC2CMessage(token, target.getId(), text, replyToId));
        if ("group".equals(target.getType()))
            return fromMessageResponse(Api.sendGroupMessage(token, target.getId(), text, replyToId));
        Map<String, Object> r = Api.sendChannelMessage(token, target.getId(), text, replyToId);
        return fromMapResult(r);
    }

    private static OutboundResult fromMessageResponse(MessageResponse mr) {
        OutboundResult r = new OutboundResult();
        if (mr != null) {
            r.setMessageId(mr.getId());
            r.setTimestamp(mr.getTimestamp());
            if (mr.getExtInfo() != null && mr.getExtInfo().getRefIdx() != null) {
                r.setRefIdx(mr.getExtInfo().getRefIdx());
            }
        }
        return r;
    }

    private static OutboundResult fromMapResult(Map<String, Object> m) {
        OutboundResult r = new OutboundResult();
        if (m != null) {
            if (m.get("id") != null) r.setMessageId(m.get("id").toString());
            if (m.get("timestamp") != null) r.setTimestamp(m.get("timestamp"));
            Object ext = m.get("ext_info");
            if (ext instanceof Map) {
                Object refIdx = ((Map<?, ?>) ext).get("ref_idx");
                if (refIdx != null) {
                    r.setRefIdx(refIdx.toString());
                }
            }
        }
        return r;
    }

    // ---------- sendProactiveMessage ----------
    public static OutboundResult sendProactiveMessage(ResolvedQQBotAccount account, String to, String text) {
        if (account.getAppId() == null || account.getAppId().isEmpty() || account.getClientSecret() == null || account.getClientSecret().isEmpty()) {
            return OutboundResult.error("QQBot not configured (missing appId or clientSecret)");
        }
        try {
            String token = Api.getAccessToken(account.getAppId(), account.getClientSecret());
            ParseTargetResult target = parseTarget(to);
            return sendProactiveToTarget(token, target, text);
        } catch (Exception e) {
            return OutboundResult.error(e.getMessage());
        }
    }

    // ---------- sendMedia ----------
    public static OutboundResult sendMedia(MediaOutboundContext ctx) {
        String mediaUrl = ctx.getMediaUrl();
        if (mediaUrl == null || mediaUrl.isEmpty()) return OutboundResult.error("mediaUrl is required for sendMedia");
        mediaUrl = Platform.normalizePath(mediaUrl);
        ResolvedQQBotAccount account = ctx.getAccount();
        if (account.getAppId() == null || account.getAppId().isEmpty() || account.getClientSecret() == null || account.getClientSecret().isEmpty()) {
            return OutboundResult.error("QQBot not configured (missing appId or clientSecret)");
        }
        boolean isLocal = Platform.isLocalPath(mediaUrl);
        boolean isHttp = mediaUrl.startsWith("http://") || mediaUrl.startsWith("https://");
        if (isLocal && audioConvert.isAudioFile(mediaUrl)) return sendVoiceFile(ctx);
        if (isVideoFile(mediaUrl)) {
            if (isHttp) return sendVideoUrl(ctx);
            if (isLocal) return sendVideoFile(ctx);
        }
        if (isLocal && !isImageFile(mediaUrl) && !audioConvert.isAudioFile(mediaUrl)) return sendDocumentFile(ctx);
        return sendImageMedia(ctx, mediaUrl, isLocal, isHttp);
    }

    private static boolean isImageFile(String path) {
        String ext = path.contains(".") ? path.substring(path.lastIndexOf('.')).toLowerCase() : "";
        return Set.of(".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp").contains(ext);
    }

    private static boolean isVideoFile(String path) {
        String p = path.split("\\?")[0];
        String ext = p.contains(".") ? p.substring(p.lastIndexOf('.')).toLowerCase() : "";
        return Set.of(".mp4", ".mov", ".avi", ".mkv", ".webm", ".flv", ".wmv").contains(ext);
    }

    private static OutboundResult sendImageMedia(MediaOutboundContext ctx, String mediaUrl, boolean isLocalPath, boolean isHttp) {
        String processed = mediaUrl;
        if (isLocalPath) {
            try {
                if (!FileUtils.fileExistsAsync(mediaUrl)) return OutboundResult.error("本地文件不存在: " + mediaUrl);
                FileUtils.FileSizeCheckResult sc = FileUtils.checkFileSize(mediaUrl);
                if (!sc.isOk()) return OutboundResult.error(sc.getError());
                byte[] buf = FileUtils.readFileAsync(mediaUrl);
                String ext = mediaUrl.contains(".") ? mediaUrl.substring(mediaUrl.lastIndexOf('.')).toLowerCase() : "";
                String mime = ".jpg".equals(ext) || ".jpeg".equals(ext) ? "image/jpeg" : ".png".equals(ext) ? "image/png" : ".gif".equals(ext) ? "image/gif" : ".webp".equals(ext) ? "image/webp" : ".bmp".equals(ext) ? "image/bmp" : null;
                if (mime == null) return OutboundResult.error("不支持的图片格式: " + ext);
                processed = "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(buf);
            } catch (Exception e) {
                return OutboundResult.error("读取本地文件失败: " + e.getMessage());
            }
        } else if (!isHttp && !mediaUrl.startsWith("data:")) {
            return OutboundResult.error("不支持的媒体格式。支持: 公网 URL、Base64 Data URL 或本地文件路径");
        }
        try {
            String token = Api.getAccessToken(ctx.getAccount().getAppId(), ctx.getAccount().getClientSecret());
            ParseTargetResult target = parseTarget(ctx.getTo());
            if ("c2c".equals(target.getType())) {
                OutboundResult r = fromMapResult(Api.sendC2CImageMessage(token, target.getId(), processed, ctx.getReplyToId(), null));
                if (ctx.getText() != null && !ctx.getText().trim().isEmpty()) {
                    try {
                        Api.sendC2CMessage(token, target.getId(), ctx.getText(), ctx.getReplyToId());
                    } catch (Exception ignored) {
                    }
                }
                return r;
            }
            if ("group".equals(target.getType())) {
                OutboundResult r = fromMapResult(Api.sendGroupImageMessage(token, target.getId(), processed, ctx.getReplyToId(), null));
                if (ctx.getText() != null && !ctx.getText().trim().isEmpty()) {
                    try {
                        Api.sendGroupMessage(token, target.getId(), ctx.getText(), ctx.getReplyToId());
                    } catch (Exception ignored) {
                    }
                }
                return r;
            }
            String textWithUrl = (ctx.getText() != null ? ctx.getText() + "\n" : "") + (isLocalPath ? "[本地文件]" : mediaUrl);
            return fromMapResult(Api.sendChannelMessage(token, target.getId(), textWithUrl, ctx.getReplyToId()));
        } catch (Exception e) {
            return OutboundResult.error(e.getMessage());
        }
    }

    private static OutboundResult sendVoiceFile(MediaOutboundContext ctx) {
        String mediaUrl = ctx.getMediaUrl();
        long fileSize = audioConvert.waitForFile(mediaUrl);
        if (fileSize == 0) return OutboundResult.error("语音生成失败，请稍后重试");
        try {
            String silkBase64 = audioConvert.audioFileToSilkBase64(mediaUrl, null);
            if (silkBase64 == null) {
                byte[] buf = FileUtils.readFileAsync(mediaUrl);
                silkBase64 = Base64.getEncoder().encodeToString(buf);
            }
            String token = Api.getAccessToken(ctx.getAccount().getAppId(), ctx.getAccount().getClientSecret());
            ParseTargetResult target = parseTarget(ctx.getTo());
            if ("c2c".equals(target.getType()))
                return fromMapResult(Api.sendC2CVoiceMessage(token, target.getId(), silkBase64, ctx.getReplyToId()));
            if ("group".equals(target.getType()))
                return fromMapResult(Api.sendGroupVoiceMessage(token, target.getId(), silkBase64, ctx.getReplyToId()));
            return fromMapResult(Api.sendChannelMessage(token, target.getId(), "[语音消息暂不支持频道发送]", null));
        } catch (Exception e) {
            return OutboundResult.error(e.getMessage());
        }
    }

    private static OutboundResult sendVideoUrl(MediaOutboundContext ctx) {
        try {
            String token = Api.getAccessToken(ctx.getAccount().getAppId(), ctx.getAccount().getClientSecret());
            ParseTargetResult target = parseTarget(ctx.getTo());
            if ("c2c".equals(target.getType()))
                return fromMapResult(Api.sendC2CVideoMessage(token, target.getId(), ctx.getMediaUrl(), null, ctx.getReplyToId(), null));
            if ("group".equals(target.getType()))
                return fromMapResult(Api.sendGroupVideoMessage(token, target.getId(), ctx.getMediaUrl(), null, ctx.getReplyToId(), null));
            return fromMapResult(Api.sendChannelMessage(token, target.getId(), "[视频消息暂不支持频道发送]", null));
        } catch (Exception e) {
            return OutboundResult.error(e.getMessage());
        }
    }

    private static OutboundResult sendVideoFile(MediaOutboundContext ctx) {
        try {
            byte[] buf = FileUtils.readFileAsync(ctx.getMediaUrl());
            String b64 = Base64.getEncoder().encodeToString(buf);
            String token = Api.getAccessToken(ctx.getAccount().getAppId(), ctx.getAccount().getClientSecret());
            ParseTargetResult target = parseTarget(ctx.getTo());
            if ("c2c".equals(target.getType()))
                return fromMapResult(Api.sendC2CVideoMessage(token, target.getId(), null, b64, ctx.getReplyToId(), null));
            if ("group".equals(target.getType()))
                return fromMapResult(Api.sendGroupVideoMessage(token, target.getId(), null, b64, ctx.getReplyToId(), null));
            return fromMapResult(Api.sendChannelMessage(token, target.getId(), "[视频消息暂不支持频道发送]", null));
        } catch (Exception e) {
            return OutboundResult.error(e.getMessage());
        }
    }

    private static OutboundResult sendDocumentFile(MediaOutboundContext ctx) {
        String mediaUrl = ctx.getMediaUrl();
        boolean isHttp = mediaUrl.startsWith("http://") || mediaUrl.startsWith("https://");
        String fileName = Platform.sanitizeFileName(Paths.get(mediaUrl).getFileName().toString());
        try {
            String token = Api.getAccessToken(ctx.getAccount().getAppId(), ctx.getAccount().getClientSecret());
            ParseTargetResult target = parseTarget(ctx.getTo());
            if (isHttp) {
                if ("c2c".equals(target.getType()))
                    return fromMapResult(Api.sendC2CFileMessage(token, target.getId(), null, mediaUrl, ctx.getReplyToId(), fileName));
                if ("group".equals(target.getType()))
                    return fromMapResult(Api.sendGroupFileMessage(token, target.getId(), null, mediaUrl, ctx.getReplyToId(), fileName));
            } else {
                byte[] buf = FileUtils.readFileAsync(mediaUrl);
                String b64 = Base64.getEncoder().encodeToString(buf);
                if ("c2c".equals(target.getType()))
                    return fromMapResult(Api.sendC2CFileMessage(token, target.getId(), b64, null, ctx.getReplyToId(), fileName));
                if ("group".equals(target.getType()))
                    return fromMapResult(Api.sendGroupFileMessage(token, target.getId(), b64, null, ctx.getReplyToId(), fileName));
            }
            return fromMapResult(Api.sendChannelMessage(token, target.getId(), "[文件消息暂不支持频道发送]", null));
        } catch (Exception e) {
            return OutboundResult.error(e.getMessage());
        }
    }

    // ---------- sendCronMessage ----------
    public static OutboundResult sendCronMessage(ResolvedQQBotAccount account, String to, String message) {
        Payload.CronDecodeResult cronResult = Payload.decodeCronPayload(message);
        if (cronResult.isCronPayload()) {
            if (cronResult.getError() != null)
                return OutboundResult.error("Cron 载荷解码失败: " + cronResult.getError());
            if (cronResult.getPayload() != null) {
                qqbot.sdk.utils.payload.CronReminderPayload payload = cronResult.getPayload();
                String targetTo = "group".equals(payload.getTargetType()) ? "group:" + payload.getTargetAddress() : payload.getTargetAddress();
                return sendProactiveMessage(account, targetTo, payload.getContent());
            }
        }
        return sendProactiveMessage(account, to, message);
    }
}
