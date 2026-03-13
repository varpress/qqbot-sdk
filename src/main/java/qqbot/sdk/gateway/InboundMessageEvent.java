package qqbot.sdk.gateway;

import qqbot.sdk.types.MessageAttachment;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 入站消息的统一事件格式。将 C2C、频道 @、频道私信、群 @ 四种事件抽象为同一结构，便于 {@link GatewayMessageHandler} 统一处理。
 * <p>
 * type 区分场景：c2c 单聊、guild 频道公域、dm 频道私信、group 群聊。回复时需根据 type 与 senderId/channelId/groupOpenid 选择 API（如 sendC2CMessage / sendGroupMessage）。
 * <p>
 * 当启用「附件下载与语音转写」时，会填入 optionalResolvedContent 与 attachmentLocalPaths，
 * 此时 {@link #getContent()} 返回已经「富化」后的用户内容（原文 + 语音转写 + 附件说明），方便上层直接用于投递给大模型和记录日志。
 */
public class InboundMessageEvent {

    /**
     * 取值 c2c / guild / dm / group，决定 senderId、channelId、guildId、groupOpenid 哪些有值。
     */
    private final String type;
    /**
     * 发信人标识：c2c 为 user_openid，guild/dm 为 author.id，group 为 member_openid。
     */
    private final String senderId;
    /**
     * 发信人昵称，仅 guild/dm 通常有值。
     */
    private final String senderName;
    private final String content;
    private final String messageId;
    private final String timestamp;
    /**
     * 频道子频道 ID，仅 type=guild 时有值。
     */
    private final String channelId;
    /**
     * 频道 ID，guild/dm 时有值。
     */
    private final String guildId;
    /**
     * 群 openid，仅 type=group 时有值。
     */
    private final String groupOpenid;
    private final List<MessageAttachment> attachments;
    /**
     * 富化后的用户内容（原文 + 语音转写 + 附件说明）。非空时 {@link #getContent()} 返回此值。
     */
    private final String optionalResolvedContent;
    /**
     * 附件 URL → 本地路径（下载成功后）。仅当启用附件下载时非空。
     */
    private final Map<String, String> attachmentLocalPaths;
    /**
     * 被引用消息的 REFIDX（ref_msg_idx=REFIDX_xxx）。
     */
    private final String refMsgIdx;
    /**
     * 当前消息自身的 REFIDX（msg_idx=REFIDX_xxx）。
     */
    private final String msgIdx;

    public InboundMessageEvent(String type, String senderId, String senderName, String content,
                               String messageId, String timestamp, String channelId, String guildId,
                               String groupOpenid, List<MessageAttachment> attachments) {
        this(type, senderId, senderName, content, messageId, timestamp, channelId, guildId, groupOpenid, attachments, null, null, null, null);
    }

    public InboundMessageEvent(String type, String senderId, String senderName, String content,
                               String messageId, String timestamp, String channelId, String guildId,
                               String groupOpenid, List<MessageAttachment> attachments,
                               String optionalResolvedContent, Map<String, String> attachmentLocalPaths,
                               String refMsgIdx, String msgIdx) {
        this.type = type;
        this.senderId = senderId;
        this.senderName = senderName;
        this.content = content != null ? content : "";
        this.messageId = messageId;
        this.timestamp = timestamp;
        this.channelId = channelId;
        this.guildId = guildId;
        this.groupOpenid = groupOpenid;
        this.attachments = attachments != null ? attachments : Collections.emptyList();
        this.optionalResolvedContent = optionalResolvedContent;
        this.attachmentLocalPaths = attachmentLocalPaths != null ? attachmentLocalPaths : Collections.emptyMap();
        this.refMsgIdx = refMsgIdx;
        this.msgIdx = msgIdx;
    }

    public String getType() {
        return type;
    }

    public String getSenderId() {
        return senderId;
    }

    public String getSenderName() {
        return senderName;
    }

    /**
     * 用户可见内容。若存在富化结果（附件下载+语音转写）则返回富化后的内容，否则为原始正文（已做表情解析）。
     */
    public String getContent() {
        return optionalResolvedContent != null && !optionalResolvedContent.isEmpty()
                ? optionalResolvedContent
                : content;
    }

    /** 原始正文（仅表情解析，无语音/附件富化）。 */
    public String getRawContent() {
        return content;
    }

    /** 富化后的完整用户内容（若未富化则为 null）。 */
    public String getResolvedContent() {
        return optionalResolvedContent;
    }

    /** 附件 URL → 本地路径，仅当启用附件下载时非空。 */
    public Map<String, String> getAttachmentLocalPaths() {
        return attachmentLocalPaths;
    }

    public String getMessageId() {
        return messageId;
    }

    public String getTimestamp() {
        return timestamp;
    }

    public String getChannelId() {
        return channelId;
    }

    public String getGuildId() {
        return guildId;
    }

    public String getGroupOpenid() {
        return groupOpenid;
    }

    public List<MessageAttachment> getAttachments() {
        return attachments;
    }

    public String getRefMsgIdx() {
        return refMsgIdx;
    }

    public String getMsgIdx() {
        return msgIdx;
    }
}
