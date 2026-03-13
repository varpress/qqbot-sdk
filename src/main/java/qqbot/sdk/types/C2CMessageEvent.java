package qqbot.sdk.types;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * C2C 消息事件
 */
public class C2CMessageEvent {
    private Author author;
    private String content;
    private String id;
    private String timestamp;
    @JsonProperty("message_scene")
    private MessageScene messageScene;
    private List<MessageAttachment> attachments;

    public static class Author {
        private String id;
        @JsonProperty("union_openid")
        private String unionOpenid;
        @JsonProperty("user_openid")
        private String userOpenid;

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getUnionOpenid() {
            return unionOpenid;
        }

        public void setUnionOpenid(String unionOpenid) {
            this.unionOpenid = unionOpenid;
        }

        public String getUserOpenid() {
            return userOpenid;
        }

        public void setUserOpenid(String userOpenid) {
            this.userOpenid = userOpenid;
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

    public Author getAuthor() {
        return author;
    }

    public void setAuthor(Author author) {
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

    public MessageScene getMessageScene() {
        return messageScene;
    }

    public void setMessageScene(MessageScene messageScene) {
        this.messageScene = messageScene;
    }

    public List<MessageAttachment> getAttachments() {
        return attachments;
    }

    public void setAttachments(List<MessageAttachment> attachments) {
        this.attachments = attachments;
    }
}
