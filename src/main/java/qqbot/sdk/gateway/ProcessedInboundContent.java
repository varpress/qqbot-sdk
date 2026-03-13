package qqbot.sdk.gateway;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 入站消息富化结果：附件下载、语音转写后的「用户可见内容」与本地路径映射。
 * <p>
 * 由 {@link InboundMessageProcessor#process} 产出，供 {@link InboundMessageEvent} 与 Agent 上下文组装使用。
 */
public class ProcessedInboundContent {

    private final String resolvedContent;
    private final List<String> voiceTranscripts;
    private final Map<String, String> attachmentLocalPaths;
    private final List<String> imagePaths;

    public ProcessedInboundContent(String resolvedContent, List<String> voiceTranscripts,
                                   Map<String, String> attachmentLocalPaths, List<String> imagePaths) {
        this.resolvedContent = resolvedContent != null ? resolvedContent : "";
        this.voiceTranscripts = voiceTranscripts != null ? voiceTranscripts : Collections.emptyList();
        this.attachmentLocalPaths = attachmentLocalPaths != null ? attachmentLocalPaths : Collections.emptyMap();
        this.imagePaths = imagePaths != null ? imagePaths : Collections.emptyList();
    }

    /**
     * 组装后的用户内容：原文 + 语音转写 + 附件说明，可直接作为 body 给下游。
     */
    public String getResolvedContent() {
        return resolvedContent;
    }

    /**
     * 每条语音的转写文本（STT 或 asr_refer_text 兜底）。
     */
    public List<String> getVoiceTranscripts() {
        return voiceTranscripts;
    }

    /**
     * 附件 URL → 本地路径（下载成功后）。
     */
    public Map<String, String> getAttachmentLocalPaths() {
        return attachmentLocalPaths;
    }

    /**
     * 图片附件下载后的本地路径列表。
     */
    public List<String> getImagePaths() {
        return imagePaths;
    }
}
