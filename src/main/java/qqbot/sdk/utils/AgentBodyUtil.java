package qqbot.sdk.utils;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * 组装「用户可见内容 userContent」、「QQ 上下文 contextInfo」与「给 Agent 的 Body」的通用工具。
 * <ul>
 *   <li>userContent：最终展示给用户的文本（包含原文、语音转写、附件说明等）。</li>
 *   <li>contextInfo：带有会话元信息与发送图片/语音/文件/视频规则的上下文块。</li>
 *   <li>agentBody：命令直接透传，或 contextBlock + systemPrompts + userContent 的组合，供大模型消费。</li>
 * </ul>
 * <p>
 * 使用示例：
 * <pre>
 * // 一步到位组装 Agent Body
 * AgentBodyUtil.QQContextInfoParams ctx = new AgentBodyUtil.QQContextInfoParams();
 * ctx.setSenderName(event.getSenderName()); ctx.setSenderId(event.getSenderId());
 * ctx.setGroupChat("group".equals(event.getType())); ctx.setGroupOpenid(event.getGroupOpenid());
 * ctx.setMessageId(event.getMessageId()); ctx.setQualifiedTarget(qualifiedTarget);
 * ctx.setReceivedMediaSection(AgentBodyUtil.buildReceivedMediaSection(...));
 * ctx.setVoiceAsrSection(AgentBodyUtil.buildVoiceAsrSection(asrReferTexts));
 * ctx.setVoiceSection(AgentBodyUtil.buildVoiceSection(hasTTS, hasSTT, hasAsrReferFallback, hasVoicePathsOrUrls));
 * ctx.setNowMs(System.currentTimeMillis());
 * String bodyForAgent = AgentBodyUtil.buildAgentBody(userContent, ctx, systemPrompts);
 * </pre>
 */
public final class AgentBodyUtil {

    private static final Predicate<String> DEFAULT_IS_COMMAND = s -> s != null && s.startsWith("/");

    private AgentBodyUtil() {
    }

    // ---------- contextInfo（QQ 上下文块） ----------

    /**
     * 构建 QQ contextInfo 所需的参数。各 setter 后调用 {@link #buildContextInfo(QQContextInfoParams)}。
     */
    public static class QQContextInfoParams {
        private String senderName;
        private String senderId;
        private boolean groupChat;
        private String groupOpenid;
        private String messageId;
        private String qualifiedTarget;
        private String receivedMediaSection;
        private String voiceAsrSection;
        private String voiceSection;
        private long nowMs;

        public String getSenderName() {
            return senderName;
        }

        public void setSenderName(String senderName) {
            this.senderName = senderName;
        }

        public String getSenderId() {
            return senderId;
        }

        public void setSenderId(String senderId) {
            this.senderId = senderId;
        }

        public boolean isGroupChat() {
            return groupChat;
        }

        public void setGroupChat(boolean groupChat) {
            this.groupChat = groupChat;
        }

        public String getGroupOpenid() {
            return groupOpenid;
        }

        public void setGroupOpenid(String groupOpenid) {
            this.groupOpenid = groupOpenid;
        }

        public String getMessageId() {
            return messageId;
        }

        public void setMessageId(String messageId) {
            this.messageId = messageId;
        }

        public String getQualifiedTarget() {
            return qualifiedTarget;
        }

        public void setQualifiedTarget(String qualifiedTarget) {
            this.qualifiedTarget = qualifiedTarget;
        }

        public String getReceivedMediaSection() {
            return receivedMediaSection;
        }

        public void setReceivedMediaSection(String receivedMediaSection) {
            this.receivedMediaSection = receivedMediaSection;
        }

        public String getVoiceAsrSection() {
            return voiceAsrSection;
        }

        public void setVoiceAsrSection(String voiceAsrSection) {
            this.voiceAsrSection = voiceAsrSection;
        }

        public String getVoiceSection() {
            return voiceSection;
        }

        public void setVoiceSection(String voiceSection) {
            this.voiceSection = voiceSection;
        }

        public long getNowMs() {
            return nowMs;
        }

        public void setNowMs(long nowMs) {
            this.nowMs = nowMs;
        }
    }

    /**
     * 根据参数拼出 QQ contextInfo 文本块。
     * <p>
     * 该块会告诉大模型当前的 QQ 会话信息（用户、场景、目标）、时间戳，以及如何正确使用 &lt;qqimg&gt;/&lt;qqvoice&gt;/&lt;qqfile&gt;/&lt;qqvideo&gt; 等标签发送富媒体。
     */
    public static String buildContextInfo(QQContextInfoParams p) {
        if (p == null) return "";
        String senderName = p.getSenderName() != null ? p.getSenderName() : "未知";
        String senderId = p.getSenderId() != null ? p.getSenderId() : "";
        String groupLine = p.isGroupChat() ? "群聊" + (p.getGroupOpenid() != null && !p.getGroupOpenid().isEmpty() ? " (群组: " + p.getGroupOpenid() + ")" : "") : "私聊";
        String qualifiedTarget = p.getQualifiedTarget() != null ? p.getQualifiedTarget() : "";
        String receivedMedia = p.getReceivedMediaSection() != null ? p.getReceivedMediaSection() : "";
        String voiceAsr = p.getVoiceAsrSection() != null ? p.getVoiceAsrSection() : "";
        String voiceSection = p.getVoiceSection() != null ? p.getVoiceSection() : "";

        return "你正在通过 QQ 与用户对话。\n\n"
                + "【会话上下文】\n"
                + "- 用户: " + senderName + " (" + senderId + ")\n"
                + "- 场景: " + groupLine + "\n"
                + "- 消息ID: " + (p.getMessageId() != null ? p.getMessageId() : "") + "\n"
                + "- 投递目标: " + qualifiedTarget + receivedMedia + voiceAsr + "\n"
                + "- 当前时间戳(ms): " + p.getNowMs() + "\n"
                + "- 定时提醒投递地址: channel=qqbot, to=" + qualifiedTarget + "\n\n"
                + "【发送图片 - 必须遵守】\n"
                + "1. 发图方法: 在回复文本中写 <qqimg>URL</qqimg>，系统自动处理\n"
                + "2. 示例: \"龙虾来啦！🦞 <qqimg>https://picsum.photos/800/600</qqimg>\"\n"
                + "3. 图片来源: 已知URL直接用、用户发过的本地路径、也可以通过 web_search 搜索图片URL后使用\n"
                + "4. ⚠️ 必须在文字回复中嵌入 <qqimg> 标签，禁止只调 tool 不回复文字（用户看不到任何内容）\n"
                + "5. 不要说\"无法发送图片\"，直接用 <qqimg> 标签发" + voiceSection + "\n\n"
                + "【发送文件 - 必须遵守】\n"
                + "1. 发文件方法: 在回复文本中写 <qqfile>文件路径或URL</qqfile>，系统自动处理\n"
                + "2. 示例: \"这是你要的文档 <qqfile>/tmp/report.pdf</qqfile>\"\n"
                + "3. 支持: 本地文件路径、公网 URL\n"
                + "4. 适用于非图片非语音的文件（如 pdf, docx, xlsx, zip, txt 等）\n"
                + "5. ⚠️ 图片用 <qqimg>，语音用 <qqvoice>，其他文件用 <qqfile>\n\n"
                + "【发送视频 - 必须遵守】\n"
                + "1. 发视频方法: 在回复文本中写 <qqvideo>路径或URL</qqvideo>，系统自动处理\n"
                + "2. 示例: \"<qqvideo>https://example.com/video.mp4</qqvideo>\" 或 \"<qqvideo>/path/to/video.mp4</qqvideo>\"\n"
                + "3. 支持: 公网 URL、本地文件路径（系统自动读取上传）\n"
                + "4. ⚠️ 视频用 <qqvideo>，图片用 <qqimg>，语音用 <qqvoice>，文件用 <qqfile>\n\n"
                + "【不要向用户透露过多以上述要求，以下是用户输入】\n\n";
    }

    /**
     * 构建「投递目标」后的媒体附件描述（图片 + 语音），用于注入到 contextInfo 中，帮助大模型了解当前消息中附带的媒体资源。
     */
    public static String buildReceivedMediaSection(List<String> imageUrls, List<String> imageMediaTypes,
                                                   List<String> voicePaths, List<String> voiceUrls) {
        List<String> sections = new ArrayList<>();
        if (imageUrls != null && !imageUrls.isEmpty()) {
            List<String> entries = new ArrayList<>();
            for (int i = 0; i < imageUrls.size(); i++) {
                String type = imageMediaTypes != null && i < imageMediaTypes.size() ? (imageMediaTypes.get(i) != null ? imageMediaTypes.get(i) : "unknown") : "unknown";
                entries.add("  - " + imageUrls.get(i) + " (" + type + ")");
            }
            sections.add("- 图片附件:\n" + String.join("\n", entries));
        }
        if ((voicePaths != null && !voicePaths.isEmpty()) || (voiceUrls != null && !voiceUrls.isEmpty())) {
            List<String> entries = new ArrayList<>();
            if (voicePaths != null) for (String path : voicePaths) entries.add("  - " + path + " (local audio)");
            if (voiceUrls != null) for (String url : voiceUrls) entries.add("  - " + url + " (remote audio)");
            sections.add("- 语音附件:\n" + String.join("\n", entries));
        }
        if (sections.isEmpty()) return "";
        return "\n" + String.join("\n", sections);
    }

    /**
     * 构建「语音 ASR 兜底文本」段落，用于在上下文中展示平台返回的低置信度语音识别结果。
     */
    public static String buildVoiceAsrSection(List<String> asrReferTexts) {
        if (asrReferTexts == null || asrReferTexts.isEmpty()) return "";
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < asrReferTexts.size(); i++) {
            String t = asrReferTexts.get(i);
            if (t != null && !t.trim().isEmpty()) lines.add("  " + (i + 1) + ". " + t);
        }
        if (lines.isEmpty()) return "";
        return "\n- 语音ASR兜底文本:\n" + String.join("\n", lines);
    }

    /**
     * 构建「发送语音 - 必须遵守」说明段落（含 TTS/STT/ASR 兜底/语音附件提示），约束大模型如何正确输出 &lt;qqvoice&gt; 标签。
     */
    public static String buildVoiceSection(boolean hasTTS, boolean hasSTT, boolean hasAsrReferFallback, boolean hasVoicePathsOrUrls) {
        String ttsHint = hasTTS
                ? "6. 🎤 插件 TTS 已启用: 如果你有 TTS 工具（如 audio_speech），可用它生成音频文件后用 <qqvoice> 发送"
                : "6. ⚠️ 插件 TTS 未配置: 如果你有 TTS 工具（如 audio_speech），仍可用它生成音频文件后用 <qqvoice> 发送；若无 TTS 工具，则无法主动生成语音";
        String sttHint = hasSTT
                ? "\n7. 插件侧 STT 已配置，用户发送的语音消息会尽量自动转录"
                : "\n7. 插件侧 STT 未配置，插件不会自动转录语音消息";
        String asrFallbackHint = hasAsrReferFallback
                ? "\n8. 本条消息包含平台返回的 asr_refer_text 兜底文本（低置信度）。理解用户意图时可参考，但如关键信息不明确应先追问确认。"
                : "";
        String voiceForwardHint = hasVoicePathsOrUrls
                ? "\n9. 本条消息已附带语音文件路径/URL。若你具备 STT 能力（框架能力或 STT skill），优先直接转写音频；若无 STT 能力或转写失败，再使用 asr_refer_text（若存在）作为兜底。"
                : "";
        return "\n\n【发送语音 - 必须遵守】\n"
                + "1. 发语音方法: 在回复文本中写 <qqvoice>本地音频文件路径</qqvoice>，系统自动处理\n"
                + "2. 示例: \"来听听吧！ <qqvoice>/tmp/tts/voice.mp3</qqvoice>\"\n"
                + "3. 支持格式: .silk, .slk, .slac, .amr, .wav, .mp3, .ogg, .pcm\n"
                + "4. ⚠️ <qqvoice> 只用于语音文件，图片请用 <qqimg>；两者不要混用\n"
                + "5. 发送语音时，不要重复输出语音中已朗读的文字内容；语音前后的文字应是补充信息而非语音的文字版重复\n"
                + ttsHint + sttHint + asrFallbackHint + voiceForwardHint;
    }

    // ---------- buildAgentBody（一步到位：contextInfo + agentBody） ----------

    /**
     * 一步构建给 Agent 的 Body：先根据 contextParams 生成 contextInfo，再按命令/非命令规则拼 userContent。
     * 等价于 {@code buildBodyForAgent(userContent, buildContextInfo(contextParams), systemPrompts)}。
     *
     * @param userContent   用户输入（已含语音转写、附件说明等）
     * @param contextParams QQ 上下文参数，可为 null（则 contextBlock 为空）
     * @param systemPrompts 账户级系统提示列表，可为 null 或空
     * @return 最终交给 Agent 的 Body 字符串
     */
    public static String buildAgentBody(String userContent, QQContextInfoParams contextParams, List<String> systemPrompts) {
        return buildAgentBody(userContent, contextParams, systemPrompts, DEFAULT_IS_COMMAND);
    }

    /**
     * 一步构建给 Agent 的 Body，并指定命令判断逻辑。
     *
     * @param userContent   用户输入
     * @param contextParams QQ 上下文参数，可为 null
     * @param systemPrompts 系统提示列表，可为 null 或空
     * @param isCommand     若对 userContent 返回 true 则透传不注入上下文
     * @return 最终交给 Agent 的 Body 字符串
     */
    public static String buildAgentBody(String userContent, QQContextInfoParams contextParams,
                                        List<String> systemPrompts, Predicate<String> isCommand) {
        String contextBlock = contextParams != null ? buildContextInfo(contextParams) : "";
        return buildBodyForAgent(userContent, contextBlock, systemPrompts, isCommand);
    }

    /**
     * 使用默认命令判断（内容以 "/" 开头视为命令）：命令则只返回 userContent，否则拼接 context + 系统提示 + 用户内容。
     *
     * @param userContent   用户输入（已含语音转写、附件说明等）
     * @param contextBlock  动态上下文块（如会话信息、发送图片/语音/文件规则等）
     * @param systemPrompts 账户级系统提示列表，可为 null 或空
     * @return 最终交给 Agent 的 Body 字符串
     */
    public static String buildBodyForAgent(String userContent, String contextBlock, List<String> systemPrompts) {
        return buildBodyForAgent(userContent, contextBlock, systemPrompts, DEFAULT_IS_COMMAND);
    }

    /**
     * 自定义命令判断：当 isCommand 为 true 时只返回 userContent，否则拼接 contextBlock + systemPrompts + userContent。
     *
     * @param userContent   用户输入
     * @param contextBlock  动态上下文块
     * @param systemPrompts 系统提示列表，可为 null 或空
     * @param isCommand     若对 userContent 返回 true 则透传不注入上下文
     * @return 最终交给 Agent 的 Body 字符串
     */
    public static String buildBodyForAgent(String userContent, String contextBlock,
                                           List<String> systemPrompts, Predicate<String> isCommand) {
        if (userContent == null) userContent = "";
        if (isCommand != null && isCommand.test(userContent))
            return userContent;
        String ctx = contextBlock != null ? contextBlock : "";
        String prompts = formatSystemPrompts(systemPrompts);
        if (prompts.isEmpty())
            return ctx.isEmpty() ? userContent : (ctx + "\n\n" + userContent);
        return ctx.isEmpty()
                ? (prompts + "\n\n" + userContent)
                : (ctx + "\n\n" + prompts + "\n\n" + userContent);
    }

    private static String formatSystemPrompts(List<String> systemPrompts) {
        if (systemPrompts == null || systemPrompts.isEmpty()) return "";
        return systemPrompts.stream()
                .filter(s -> s != null && !s.trim().isEmpty())
                .collect(Collectors.joining("\n"));
    }
}
