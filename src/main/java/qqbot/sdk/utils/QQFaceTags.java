package qqbot.sdk.utils;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * QQ 表情标签解析。将消息中的 &lt;faceType=1,faceId="13",ext="base64..."&gt; 转为可读【表情: 中文名】。
 * ext 为 Base64 编码的 JSON，格式如 {"text":"呲牙"}。
 */
public final class QQFaceTags {

    private static final Pattern FACE_TAG = Pattern.compile(
            "<faceType=\\d+,faceId=\"[^\"]*\",ext=\"([^\"]*)\">",
            Pattern.CASE_INSENSITIVE
    );
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private QQFaceTags() {
    }

    /**
     * 解析文本中的 QQ 表情标签，替换为【表情: 中文名】。解析失败时保留原标签。
     */
    public static String parseFaceTags(String text) {
        if (text == null || text.isEmpty()) return text;
        Matcher m = FACE_TAG.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String ext = m.group(1);
            String replacement = decodeFaceExt(ext);
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String decodeFaceExt(String extBase64) {
        if (extBase64 == null || extBase64.isEmpty()) return "【表情: 未知表情】";
        try {
            byte[] decoded = Base64.getDecoder().decode(extBase64);
            if (decoded == null || decoded.length == 0) return "【表情: 未知表情】";
            String json = new String(decoded, StandardCharsets.UTF_8);
            JsonNode node = MAPPER.readTree(json);
            if (node != null && node.has("text")) {
                String text = node.get("text").asText("");
                if (!text.isEmpty()) return "【表情: " + text + "】";
            }
        } catch (Exception ignored) {
        }
        return "【表情: 未知表情】";
    }
}
