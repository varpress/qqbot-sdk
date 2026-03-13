package qqbot.sdk.gateway;

import qqbot.sdk.types.MessageAttachment;
import qqbot.sdk.utils.AudioConvert;
import qqbot.sdk.utils.FileDownloadUtil;
import qqbot.sdk.utils.Platform;

import java.util.*;

/**
 * 入站消息富化管道：负责附件下载、语音 SILK→WAV 转换、STT 转写（或 asr_refer_text 兜底），
 * 并组装出「富化后的用户内容」与本地文件路径，供上层 {@link InboundMessageEvent} 与 Agent 上下文使用。
 * Handler 或队列在需要时调用 {@link #process}。
 */
public final class InboundMessageProcessor {

    private final AudioConvert audioConvert = new AudioConvert();

    /**
     * 对入站事件执行附件下载与语音转写，并组装 resolvedContent。
     *
     * @param ctx   上下文（cfg、log、account 用于 STT 与日志）
     * @param event 已做过表情解析的入站事件（content 已 parseFaceTags）
     * @return 富化结果，含 resolvedContent、voiceTranscripts、attachmentLocalPaths、imagePaths
     */
    @SuppressWarnings("unchecked")
    public ProcessedInboundContent process(GatewayContext ctx, InboundMessageEvent event) {
        String downloadDir = Platform.getDataDir("downloads");
        Object cfgObj = ctx.getCfg();
        Map<String, Object> cfg = cfgObj instanceof Map ? (Map<String, Object>) cfgObj : null;

        String parsedContent = event.getContent() != null ? event.getContent() : "";
        List<String> voiceTranscripts = new ArrayList<>();
        List<String> voiceSources = new ArrayList<>();
        Map<String, String> attachmentLocalPaths = new HashMap<>();
        List<String> imagePaths = new ArrayList<>();
        List<String> otherAttachments = new ArrayList<>();

        if (event.getAttachments() != null) {
            for (MessageAttachment att : event.getAttachments()) {
                String attUrl = FileDownloadUtil.fixUrl(att.getUrl());
                boolean isVoice = audioConvert.isVoiceAttachment(att.getContentType(), att.getFilename());
                String asrReferText = att.getAsrReferText() != null ? att.getAsrReferText().trim() : "";
                String wavUrl = isVoice && att.getVoiceWavUrl() != null && !att.getVoiceWavUrl().isEmpty()
                        ? FileDownloadUtil.fixUrl(att.getVoiceWavUrl())
                        : "";

                String localPath = null;
                String audioPath = null;

                if (isVoice && !wavUrl.isEmpty()) {
                    String wavLocal = FileDownloadUtil.downloadFile(wavUrl, downloadDir, null);
                    if (wavLocal != null) {
                        localPath = wavLocal;
                        audioPath = wavLocal;
                        log(ctx, "info", "Voice attachment: " + att.getFilename() + ", downloaded WAV directly (skip SILK→WAV)");
                    } else {
                        log(ctx, "error", "Failed to download voice_wav_url, falling back to original URL");
                    }
                }

                if (localPath == null && attUrl != null && !attUrl.isEmpty()) {
                    localPath = FileDownloadUtil.downloadFile(attUrl, downloadDir, att.getFilename());
                }

                if (localPath != null) {
                    attachmentLocalPaths.put(att.getUrl() != null ? att.getUrl() : attUrl, localPath);
                    if (att.getContentType() != null && att.getContentType().startsWith("image/")) {
                        imagePaths.add(localPath);
                    } else if (isVoice) {
                        if (AudioConvert.resolveSTTConfig(cfg) == null) {
                            if (!asrReferText.isEmpty()) {
                                voiceTranscripts.add(asrReferText);
                                voiceSources.add("asr");
                                log(ctx, "info", "Voice attachment: " + att.getFilename() + " (STT not configured, using asr_refer_text fallback)");
                            } else {
                                voiceTranscripts.add("[语音消息 - 语音识别未配置，无法转录]");
                                voiceSources.add("fallback");
                                log(ctx, "info", "Voice attachment: " + att.getFilename() + " (STT not configured, skipping transcription)");
                            }
                        } else {
                            if (audioPath == null) {
                                log(ctx, "info", "Voice attachment: " + att.getFilename() + ", converting SILK→WAV...");
                                AudioConvert.SilkToWavResult wavResult = audioConvert.convertSilkToWav(localPath, downloadDir);
                                if (wavResult != null) {
                                    audioPath = wavResult.getWavPath();
                                    log(ctx, "info", "Voice converted: " + audioPath + " (" + AudioConvert.formatDuration((long) (wavResult.getDuration() * 1000)) + ")");
                                } else {
                                    audioPath = localPath;
                                }
                            }
                            if (audioPath != null) {
                                try {
                                    String transcript = AudioConvert.transcribeAudio(audioPath, cfg);
                                    if (transcript != null && !transcript.isEmpty()) {
                                        voiceTranscripts.add(transcript);
                                        voiceSources.add("stt");
                                        log(ctx, "info", "STT transcript: " + (transcript.length() > 100 ? transcript.substring(0, 100) + "..." : transcript));
                                    } else if (!asrReferText.isEmpty()) {
                                        voiceTranscripts.add(asrReferText);
                                        voiceSources.add("asr");
                                        log(ctx, "info", "STT returned empty result, using asr_refer_text fallback");
                                    } else {
                                        voiceTranscripts.add("[语音消息 - 转录结果为空]");
                                        voiceSources.add("fallback");
                                    }
                                } catch (Exception e) {
                                    log(ctx, "error", "STT failed: " + e.getMessage());
                                    if (!asrReferText.isEmpty()) {
                                        voiceTranscripts.add(asrReferText);
                                        voiceSources.add("asr");
                                    } else {
                                        voiceTranscripts.add("[语音消息 - 转录失败]");
                                        voiceSources.add("fallback");
                                    }
                                }
                            } else {
                                if (!asrReferText.isEmpty()) {
                                    voiceTranscripts.add(asrReferText);
                                    voiceSources.add("asr");
                                } else {
                                    voiceTranscripts.add("[语音消息 - 格式转换失败]");
                                    voiceSources.add("fallback");
                                }
                            }
                        }
                    } else {
                        otherAttachments.add("[附件: " + localPath + "]");
                    }
                    log(ctx, "info", "Downloaded attachment to: " + localPath);
                } else {
                    if (att.getContentType() != null && att.getContentType().startsWith("image/") && attUrl != null) {
                        imagePaths.add(attUrl);
                    } else if (isVoice && !asrReferText.isEmpty()) {
                        voiceTranscripts.add(asrReferText);
                        voiceSources.add("asr");
                        log(ctx, "info", "Voice attachment download failed, using asr_refer_text fallback");
                    } else {
                        otherAttachments.add("[附件: " + (att.getFilename() != null ? att.getFilename() : att.getContentType()) + "] (下载失败)");
                    }
                    log(ctx, "error", "Failed to download: " + attUrl);
                }
            }
        }

        String voiceText = buildVoiceText(voiceTranscripts, voiceSources);
        String attachmentInfo = otherAttachments.isEmpty() ? "" : "\n" + String.join("\n", otherAttachments);
        String resolvedContent = voiceText.isEmpty()
                ? parsedContent + attachmentInfo
                : (parsedContent.trim().isEmpty() ? voiceText : parsedContent + "\n" + voiceText) + attachmentInfo;

        return new ProcessedInboundContent(resolvedContent, voiceTranscripts, attachmentLocalPaths, imagePaths);
    }

    private static String buildVoiceText(List<String> voiceTranscripts, List<String> voiceSources) {
        if (voiceTranscripts.isEmpty()) return "";
        if (voiceTranscripts.size() == 1) {
            String prefix = "asr".equals(voiceSources.get(0)) ? "[语音消息(ASR兜底，可能不准确)]" : "[语音消息]";
            return prefix + " " + voiceTranscripts.get(0);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < voiceTranscripts.size(); i++) {
            String prefix = "asr".equals(voiceSources.get(i)) ? "[语音" + (i + 1) + "(ASR兜底，可能不准确)]" : "[语音" + (i + 1) + "]";
            if (sb.length() > 0) sb.append("\n");
            sb.append(prefix).append(" ").append(voiceTranscripts.get(i));
        }
        return sb.toString();
    }

    private static void log(GatewayContext ctx, String level, String msg) {
        GatewayContext.GatewayLog log = ctx.getLog();
        if (log == null) return;
        String accountId = ctx.getAccount() != null ? ctx.getAccount().getAccountId() : "qqbot";
        String full = "[qqbot:" + accountId + "] " + msg;
        switch (level) {
            case "error":
                log.error(full);
                break;
            case "debug":
                log.debug(full);
                break;
            default:
                log.info(full);
                break;
        }
    }
}
