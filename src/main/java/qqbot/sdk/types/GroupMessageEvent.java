package qqbot.sdk.types;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * 群聊 AT 消息事件
 */
public class GroupMessageEvent {
    private GroupAuthor author;
    private String content;
    private String id;
    private String timestamp;
    @JsonProperty("group_id")
    private String groupId;
    @JsonProperty("group_openid")
    private String groupOpenid;
    private List<MessageAttachment> attachments;
    @JsonProperty("message_scene")
    private MessageScene messageScene;

    public static class GroupAuthor {
        private String id;
        @JsonProperty("member_openid")
        private String memberOpenid;

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getMemberOpenid() {
            return memberOpenid;
        }

        public void setMemberOpenid(String memberOpenid) {
            this.memberOpenid = memberOpenid;
        }
    }

    public static class MessageScene {
        private String source;
        @JsonProperty("ext")
        private java.util.List<String> ext;

        public String getSource() {
            return source;
        }

        public void setSource(String source) {
            this.source = source;
        }

        /**
         * 事件扩展字段数组，可能包含 ref_msg_idx=REFIDX_xxx、msg_idx=REFIDX_yyy 等引用索引信息。
         */
        public java.util.List<String> getExt() {
            return ext;
        }

        public void setExt(java.util.List<String> ext) {
            this.ext = ext;
        }
    }

    public GroupAuthor getAuthor() {
        return author;
    }

    public void setAuthor(GroupAuthor author) {
        this.author = author;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(String timestamp) {
        this.timestamp = timestamp;
    }

    public String getGroupId() {
        return groupId;
    }

    public void setGroupId(String groupId) {
        this.groupId = groupId;
    }

    public String getGroupOpenid() {
        return groupOpenid;
    }

    public void setGroupOpenid(String groupOpenid) {
        this.groupOpenid = groupOpenid;
    }

    public List<MessageAttachment> getAttachments() {
        return attachments;
    }

    public void setAttachments(List<MessageAttachment> attachments) {
        this.attachments = attachments;
    }

    public MessageScene getMessageScene() {
        return messageScene;
    }

    public void setMessageScene(MessageScene messageScene) {
        this.messageScene = messageScene;
    }
}
