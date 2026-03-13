package qqbot.sdk.utils;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 富媒体标签预处理与纠错
 * 标准标签名: qqimg, qqvoice, qqvideo, qqfile
 */
public class MediaTags {
    private static final String[] VALID_TAGS = new String[]{"qqimg", "qqvoice", "qqvideo", "qqfile"};
    private static final java.util.Map<String, String> TAG_ALIASES = new java.util.HashMap<>();

    static {
        TAG_ALIASES.put("qq_img", "qqimg");
        TAG_ALIASES.put("qqimage", "qqimg");
        TAG_ALIASES.put("qq_image", "qqimg");
        TAG_ALIASES.put("qqpic", "qqimg");
        TAG_ALIASES.put("qq_pic", "qqimg");
        TAG_ALIASES.put("qqpicture", "qqimg");
        TAG_ALIASES.put("qq_picture", "qqimg");
        TAG_ALIASES.put("qqphoto", "qqimg");
        TAG_ALIASES.put("qq_photo", "qqimg");
        TAG_ALIASES.put("img", "qqimg");
        TAG_ALIASES.put("image", "qqimg");
        TAG_ALIASES.put("pic", "qqimg");
        TAG_ALIASES.put("picture", "qqimg");
        TAG_ALIASES.put("photo", "qqimg");
        TAG_ALIASES.put("qq_voice", "qqvoice");
        TAG_ALIASES.put("qqaudio", "qqvoice");
        TAG_ALIASES.put("qq_audio", "qqvoice");
        TAG_ALIASES.put("voice", "qqvoice");
        TAG_ALIASES.put("audio", "qqvoice");
        TAG_ALIASES.put("qq_video", "qqvideo");
        TAG_ALIASES.put("video", "qqvideo");
        TAG_ALIASES.put("qq_file", "qqfile");
        TAG_ALIASES.put("qqdoc", "qqfile");
        TAG_ALIASES.put("qq_doc", "qqfile");
        TAG_ALIASES.put("file", "qqfile");
        TAG_ALIASES.put("doc", "qqfile");
        TAG_ALIASES.put("document", "qqfile");
    }

    private static String getTagNamePattern() {
        java.util.Set<String> all = new java.util.LinkedHashSet<>();
        for (String t : VALID_TAGS) all.add(t);
        all.addAll(TAG_ALIASES.keySet());
        java.util.List<String> list = new java.util.ArrayList<>(all);
        list.sort((a, b) -> Integer.compare(b.length(), a.length()));
        return String.join("|", list);
    }

    private static final String TAG_PATTERN_STR = getTagNamePattern();
    private static final Pattern FUZZY_MEDIA_TAG_REGEX = Pattern.compile(
            "`?" +
                    "[<＜<]\\s*(" + TAG_PATTERN_STR + ")\\s*[>＞>]" +
                    "[\"']?\\s*" +
                    "([^<＜<＞>\"'`]+?)" +
                    "\\s*[\"']?" +
                    "[<＜<]\\s*/?\\s*(?:" + TAG_PATTERN_STR + ")\\s*[>＞>]" +
                    "`?",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern MULTILINE_TAG_CLEANUP = Pattern.compile(
            "([<＜<]\\s*(?:" + TAG_PATTERN_STR + ")\\s*[>＞>])" +
                    "([\\s\\S]*?)" +
                    "([<＜<]\\s*/?\\s*(?:" + TAG_PATTERN_STR + ")\\s*[>＞>])",
            Pattern.CASE_INSENSITIVE
    );

    private static String resolveTagName(String raw) {
        String lower = raw.toLowerCase(Locale.ROOT);
        for (String t : VALID_TAGS) {
            if (t.equals(lower)) return t;
        }
        return TAG_ALIASES.getOrDefault(lower, "qqimg");
    }

    /**
     * 预处理 LLM 输出文本，将各种畸形/错误的富媒体标签修正为标准格式
     */
    public static String normalizeMediaTags(String text) {
        if (text == null) return "";
        String cleaned = text;
        Matcher m1 = MULTILINE_TAG_CLEANUP.matcher(cleaned);
        StringBuffer sb = new StringBuffer();
        while (m1.find()) {
            String open = m1.group(1);
            String body = m1.group(2).replaceAll("[\\r\\n\\t]+", " ").replaceAll(" {2,}", " ");
            String close = m1.group(3);
            m1.appendReplacement(sb, Matcher.quoteReplacement(open + body + close));
        }
        m1.appendTail(sb);
        cleaned = sb.toString();

        Matcher m2 = FUZZY_MEDIA_TAG_REGEX.matcher(cleaned);
        StringBuffer sb2 = new StringBuffer();
        while (m2.find()) {
            String rawTag = m2.group(1);
            String content = m2.group(2).trim();
            if (content.isEmpty()) continue;
            String tag = resolveTagName(rawTag);
            String expanded = Platform.expandTilde(content);
            m2.appendReplacement(sb2, "<" + tag + ">" + expanded + "</" + tag + ">");
        }
        m2.appendTail(sb2);
        return sb2.toString();
    }
}
