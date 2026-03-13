package qqbot.sdk.gateway;

import qqbot.sdk.outbound.OutboundResult;
import qqbot.sdk.utils.MediaTags;
import qqbot.sdk.utils.Platform;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 渠道回复相关的辅助方法集合。
 * <ul>
 *   <li>{@link #processBlockReply}：处理大模型产出的单条「块回复」：先解析富媒体标签并顺序发送，再尝试按结构化载荷（定时提醒 / 媒体）处理，否则按普通文本回复。</li>
 * </ul>
 */
public final class ChannelReply {

    private static final Pattern MEDIA_TAG_PATTERN = Pattern.compile(
            "<(qqimg|qqvoice|qqvideo|qqfile)>([^<>]+)</(?:qqimg|qqvoice|qqvideo|qqfile|img)>",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern INTERNAL_MARKERS = Pattern.compile("\\[\\[[a-z_]+:\\s*[^\\]]*\\]\\]", Pattern.CASE_INSENSITIVE);

    private ChannelReply() {
    }

    // ---------- processBlockReply（deliver 逻辑） ----------

    /**
     * 处理大模型的单条块回复。
     * <ol>
     *   <li>先对文本中的 &lt;qqimg&gt;/&lt;qqvoice&gt;/&lt;qqvideo&gt;/&lt;qqfile&gt; 标签做规范化与抽取，构造带顺序的发送队列；</li>
     *   <li>若队列非空，则严格按出现顺序依次发送文本与各种媒体；</li>
     *   <li>若文本中不含媒体标签，则交给 {@link ReplyPayloadProcessor#process(Gateway, InboundMessageEvent, String)} 处理结构化载荷（定时提醒 / 媒体）或普通文本。</li>
     * </ol>
     *
     * @param gateway   用于发送消息的 Gateway 门面
     * @param event     当前入站事件（用于推导目标与 replyToId）
     * @param replyText 大模型产出的回复文本
     * @return 若已经在本方法中完成发送（媒体队列或直接发送），返回 null；否则返回结构化载荷处理的结果，调用方可据此继续投递 cron 等。
     */
    public static ReplyPayloadProcessor.ProcessReplyResult processBlockReply(Gateway gateway, InboundMessageEvent event, String replyText) {
        if (gateway == null || event == null) {
            return ReplyPayloadProcessor.ProcessReplyResult.error("gateway and event are required");
        }
        String to = buildTo(event);
        String messageId = event.getMessageId();
        if (replyText == null) replyText = "";

        String normalized = MediaTags.normalizeMediaTags(replyText);
        Matcher matcher = MEDIA_TAG_PATTERN.matcher(normalized);
        List<SendQueueItem> queue = new ArrayList<>();
        int lastEnd = 0;

        while (matcher.find()) {
            String textBefore = normalized.substring(lastEnd, matcher.start()).replaceAll("\n{3,}", "\n\n").trim();
            if (!textBefore.isEmpty()) {
                queue.add(new SendQueueItem("text", filterInternalMarkers(textBefore)));
            }
            String tagName = matcher.group(1).toLowerCase();
            String content = matcher.group(2).trim();
            if (content.startsWith("MEDIA:")) content = content.substring(6);
            content = Platform.normalizePath(content).replace("\\\\", "\\");
            if (!content.isEmpty()) {
                if ("qqvoice".equals(tagName)) queue.add(new SendQueueItem("voice", content));
                else if ("qqvideo".equals(tagName)) queue.add(new SendQueueItem("video", content));
                else if ("qqfile".equals(tagName)) queue.add(new SendQueueItem("file", content));
                else queue.add(new SendQueueItem("image", content));
            }
            lastEnd = matcher.end();
        }

        String textAfter = normalized.substring(lastEnd).replaceAll("\n{3,}", "\n\n").trim();
        if (!textAfter.isEmpty()) {
            queue.add(new SendQueueItem("text", filterInternalMarkers(textAfter)));
        }

        if (!queue.isEmpty()) {
            for (SendQueueItem item : queue) {
                if ("text".equals(item.type)) {
                    OutboundResult r = gateway.sendReplyMessage(to, item.content, messageId);
                    if (r.getError() != null) {
                        return ReplyPayloadProcessor.ProcessReplyResult.error("send text failed: " + r.getError());
                    }
                } else {
                    String path = Platform.normalizePath(item.content);
                    OutboundResult r = gateway.sendMedia(to, path, messageId, null);
                    if (r.getError() != null) {
                        return ReplyPayloadProcessor.ProcessReplyResult.error("send media failed: " + r.getError());
                    }
                }
            }
            return null;
        }

        return ReplyPayloadProcessor.process(gateway, event, replyText);
    }

    private static String filterInternalMarkers(String text) {
        if (text == null) return "";
        String s = INTERNAL_MARKERS.matcher(text).replaceAll("");
        return s.replaceAll("\n{3,}", "\n\n").trim();
    }

    private static String buildTo(InboundMessageEvent event) {
        String type = event.getType();
        if ("group".equals(type) && event.getGroupOpenid() != null) return "group:" + event.getGroupOpenid();
        if ("guild".equals(type) && event.getChannelId() != null) return "channel:" + event.getChannelId();
        if ("dm".equals(type) && event.getSenderId() != null) return "c2c:" + event.getSenderId();
        if ("c2c".equals(type) && event.getSenderId() != null) return "c2c:" + event.getSenderId();
        return event.getSenderId() != null ? "c2c:" + event.getSenderId() : "";
    }

    private static class SendQueueItem {
        final String type;
        final String content;

        SendQueueItem(String type, String content) {
            this.type = type;
            this.content = content;
        }
    }
}
