package qqbot.sdk.gateway;

import qqbot.sdk.outbound.OutboundResult;
import qqbot.sdk.utils.payload.CronReminderPayload;
import qqbot.sdk.utils.payload.Payload;
import qqbot.sdk.utils.payload.ParseResult;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 对 AI 回复内容做「结构化载荷」解析与分发。
 * <p>
 * 负责解析 QQBOT_PAYLOAD 前缀的内容，并根据载荷类型（定时提醒 / 媒体）决定如何回复用户，
 * 同时将 cron 消息等信息回传给上层以便后续投递。
 * 在 {@link GatewayMessageHandler} 中拿到 AI 的 replyText 后，可调用 {@link #process}，根据结果判断是否已发送、
 * 是否为定时提醒（需再投递 cron）、是否为媒体等。
 */
public final class ReplyPayloadProcessor {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ReplyPayloadProcessor() {
    }

    /**
     * 处理结果类型
     */
    public enum ResultKind {
        /**
         * 已按普通文本回复发送
         */
        SENT_AS_TEXT,
        /**
         * 已识别为定时提醒并发送确认，需将 cronMessage 交给 cron 投递
         */
        CRON_REMINDER,
        /**
         * 已识别为媒体载荷并发送（或部分发送）
         */
        MEDIA_SENT,
        /**
         * 媒体载荷暂未实现完整发送，仅记录
         */
        MEDIA_UNHANDLED,
        /**
         * 载荷解析错误或发送失败
         */
        ERROR,
        /**
         * 未知载荷 type
         */
        UNKNOWN_PAYLOAD,
    }

    /**
     * 处理结果
     */
    public static class ProcessReplyResult {
        private final ResultKind kind;
        private final String cronMessage;
        private final String errorMessage;

        private ProcessReplyResult(ResultKind kind, String cronMessage, String errorMessage) {
            this.kind = kind;
            this.cronMessage = cronMessage;
            this.errorMessage = errorMessage;
        }

        public static ProcessReplyResult sentAsText() {
            return new ProcessReplyResult(ResultKind.SENT_AS_TEXT, null, null);
        }

        public static ProcessReplyResult cronReminder(String cronMessage) {
            return new ProcessReplyResult(ResultKind.CRON_REMINDER, cronMessage, null);
        }

        public static ProcessReplyResult mediaSent() {
            return new ProcessReplyResult(ResultKind.MEDIA_SENT, null, null);
        }

        public static ProcessReplyResult mediaUnhandled() {
            return new ProcessReplyResult(ResultKind.MEDIA_UNHANDLED, null, null);
        }

        public static ProcessReplyResult error(String message) {
            return new ProcessReplyResult(ResultKind.ERROR, null, message);
        }

        public static ProcessReplyResult unknownPayload() {
            return new ProcessReplyResult(ResultKind.UNKNOWN_PAYLOAD, null, null);
        }

        public ResultKind getKind() {
            return kind;
        }

        public String getCronMessage() {
            return cronMessage;
        }

        public String getErrorMessage() {
            return errorMessage;
        }
    }

    /**
     * 解析 replyText，若为结构化载荷则按类型处理（cron_reminder 发确认并返回 cron 消息；media 可扩展），否则按普通文本回复。
     *
     * @param gateway   用于发送回复的 Gateway 实例
     * @param event     当前入站消息（用于取 to、messageId）
     * @param replyText AI 回复内容
     * @return 处理结果，调用方可根据 kind 决定后续（如 CRON_REMINDER 时将 cronMessage 投递到 cron）
     */
    @SuppressWarnings("unchecked")
    public static ProcessReplyResult process(Gateway gateway, InboundMessageEvent event, String replyText) {
        if (gateway == null || event == null) {
            return ProcessReplyResult.error("gateway and event are required");
        }
        String to = buildTo(event);
        String messageId = event.getMessageId();

        ParseResult parseResult = Payload.parseQQBotPayload(replyText);
        if (!parseResult.isPayload()) {
            OutboundResult sent = gateway.sendReplyMessage(to, replyText != null ? replyText : "", messageId);
            return sent.getError() != null ? ProcessReplyResult.error(sent.getError()) : ProcessReplyResult.sentAsText();
        }

        if (parseResult.getError() != null) {
            return ProcessReplyResult.error(parseResult.getError());
        }

        Object payloadObj = parseResult.getPayload();
        if (payloadObj == null) {
            return ProcessReplyResult.error("payload is null");
        }

        if (Payload.isCronReminderPayload(payloadObj)) {
            CronReminderPayload cronPayload = payloadObj instanceof CronReminderPayload
                    ? (CronReminderPayload) payloadObj
                    : MAPPER.convertValue(payloadObj, CronReminderPayload.class);
            String cronMessage;
            try {
                cronMessage = Payload.encodePayloadForCron(cronPayload);
            } catch (Exception e) {
                return ProcessReplyResult.error("encodePayloadForCron failed: " + e.getMessage());
            }
            String confirmText = "⏰ 提醒已设置，将在指定时间发送: \"" + (cronPayload.getContent() != null ? cronPayload.getContent() : "") + "\"";
            OutboundResult sent = gateway.sendReplyMessage(to, confirmText, messageId);
            if (sent.getError() != null) {
                return ProcessReplyResult.error("cron confirmation send failed: " + sent.getError());
            }
            return ProcessReplyResult.cronReminder(cronMessage);
        }

        if (Payload.isMediaPayload(payloadObj)) {
            return ProcessReplyResult.mediaUnhandled();
        }

        return ProcessReplyResult.unknownPayload();
    }

    private static String buildTo(InboundMessageEvent event) {
        String type = event.getType();
        if ("group".equals(type) && event.getGroupOpenid() != null) {
            return "group:" + event.getGroupOpenid();
        }
        if ("guild".equals(type) && event.getChannelId() != null) {
            return "channel:" + event.getChannelId();
        }
        if ("dm".equals(type) && event.getSenderId() != null) {
            return "c2c:" + event.getSenderId();
        }
        if ("c2c".equals(type) && event.getSenderId() != null) {
            return "c2c:" + event.getSenderId();
        }
        return event.getSenderId() != null ? "c2c:" + event.getSenderId() : "";
    }
}
