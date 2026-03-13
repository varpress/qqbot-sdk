package qqbot.sdk.utils.payload;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Base64;

/**
 * QQBot 结构化消息载荷工具
 */
public class Payload {
    private static final String PAYLOAD_PREFIX = "QQBOT_PAYLOAD:";
    private static final String CRON_PREFIX = "QQBOT_CRON:";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * 解析 AI 输出的结构化载荷
     */
    public static ParseResult parseQQBotPayload(String text) {
        String trimmedText = text != null ? text.trim() : "";
        ParseResult result = new ParseResult();
        if (!trimmedText.startsWith(PAYLOAD_PREFIX)) {
            result.setPayloadFlag(false);
            result.setText(text);
            return result;
        }
        String jsonContent = trimmedText.substring(PAYLOAD_PREFIX.length()).trim();
        if (jsonContent.isEmpty()) {
            result.setPayloadFlag(true);
            result.setError("载荷内容为空");
            return result;
        }
        try {
            Object payloadObj = MAPPER.readValue(jsonContent, Object.class);
            if (!(payloadObj instanceof java.util.Map)) {
                result.setPayloadFlag(true);
                result.setError("载荷缺少 type 字段");
                return result;
            }
            @SuppressWarnings("unchecked")
            java.util.Map<String, Object> payload = (java.util.Map<String, Object>) payloadObj;
            Object type = payload.get("type");
            if (type == null || type.toString().isEmpty()) {
                result.setPayloadFlag(true);
                result.setError("载荷缺少 type 字段");
                return result;
            }
            if ("cron_reminder".equals(type.toString())) {
                if (payload.get("content") == null || payload.get("targetType") == null || payload.get("targetAddress") == null) {
                    result.setPayloadFlag(true);
                    result.setError("cron_reminder 载荷缺少必要字段 (content, targetType, targetAddress)");
                    return result;
                }
            } else if ("media".equals(type.toString())) {
                if (payload.get("mediaType") == null || payload.get("source") == null || payload.get("path") == null) {
                    result.setPayloadFlag(true);
                    result.setError("media 载荷缺少必要字段 (mediaType, source, path)");
                    return result;
                }
            }
            result.setPayloadFlag(true);
            result.setPayloadData(payloadObj);
            return result;
        } catch (Exception e) {
            result.setPayloadFlag(true);
            result.setError("JSON 解析失败: " + e.getMessage());
            return result;
        }
    }

    /**
     * 将定时提醒载荷编码为 Cron 消息格式
     */
    public static String encodePayloadForCron(CronReminderPayload payload) throws Exception {
        String jsonString = MAPPER.writeValueAsString(payload);
        String base64 = Base64.getEncoder().encodeToString(jsonString.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return CRON_PREFIX + base64;
    }

    /**
     * 解码 Cron 消息中的载荷
     */
    public static CronDecodeResult decodeCronPayload(String message) {
        CronDecodeResult result = new CronDecodeResult();
        String trimmedMessage = message != null ? message.trim() : "";
        if (!trimmedMessage.startsWith(CRON_PREFIX)) {
            result.setCronPayload(false);
            return result;
        }
        String base64Content = trimmedMessage.substring(CRON_PREFIX.length());
        if (base64Content.isEmpty()) {
            result.setCronPayload(true);
            result.setError("Cron 载荷内容为空");
            return result;
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(base64Content);
            String jsonString = new String(decoded, java.nio.charset.StandardCharsets.UTF_8);
            CronReminderPayload payload = MAPPER.readValue(jsonString, CronReminderPayload.class);
            if (!"cron_reminder".equals(payload.getType())) {
                result.setCronPayload(true);
                result.setError("期望 type 为 cron_reminder，实际为 " + payload.getType());
                return result;
            }
            if (payload.getContent() == null || payload.getTargetType() == null || payload.getTargetAddress() == null) {
                result.setCronPayload(true);
                result.setError("Cron 载荷缺少必要字段");
                return result;
            }
            result.setCronPayload(true);
            result.setPayload(payload);
            return result;
        } catch (Exception e) {
            result.setCronPayload(true);
            result.setError("Cron 载荷解码失败: " + e.getMessage());
            return result;
        }
    }

    public static boolean isCronReminderPayload(Object payload) {
        if (payload instanceof java.util.Map) {
            Object type = ((java.util.Map<?, ?>) payload).get("type");
            return "cron_reminder".equals(type != null ? type.toString() : null);
        }
        return payload instanceof CronReminderPayload && "cron_reminder".equals(((CronReminderPayload) payload).getType());
    }

    public static boolean isMediaPayload(Object payload) {
        if (payload instanceof java.util.Map) {
            Object type = ((java.util.Map<?, ?>) payload).get("type");
            return "media".equals(type != null ? type.toString() : null);
        }
        return payload instanceof MediaPayload && "media".equals(((MediaPayload) payload).getType());
    }

    public static class CronDecodeResult {
        private boolean isCronPayload;
        private CronReminderPayload payload;
        private String error;

        public boolean isCronPayload() {
            return isCronPayload;
        }

        public void setCronPayload(boolean cronPayload) {
            isCronPayload = cronPayload;
        }

        public CronReminderPayload getPayload() {
            return payload;
        }

        public void setPayload(CronReminderPayload payload) {
            this.payload = payload;
        }

        public String getError() {
            return error;
        }

        public void setError(String error) {
            this.error = error;
        }
    }
}
