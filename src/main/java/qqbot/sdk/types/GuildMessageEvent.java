package qqbot.sdk.types;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * 频道 AT 消息事件
 */
public class GuildMessageEvent {
    private String id;
    @JsonProperty("channel_id")
    private String channelId;
    @JsonProperty("guild_id")
    private String guildId;
    private String content;
    private String timestamp;
    private GuildAuthor author;
    private GuildMember member;
    private List<MessageAttachment> attachments;

    public static class GuildAuthor {
        private String id;
        private String username;
        private Boolean bot;

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public Boolean getBot() {
            return bot;
        }

        public void setBot(Boolean bot) {
            this.bot = bot;
        }
    }

    public static class GuildMember {
        private String nick;
        @JsonProperty("joined_at")
        private String joinedAt;

        public String getNick() {
            return nick;
        }

        public void setNick(String nick) {
            this.nick = nick;
        }

        public String getJoinedAt() {
            return joinedAt;
        }

        public void setJoinedAt(String joinedAt) {
            this.joinedAt = joinedAt;
        }
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getChannelId() {
        return channelId;
    }

    public void setChannelId(String channelId) {
        this.channelId = channelId;
    }

    public String getGuildId() {
        return guildId;
    }

    public void setGuildId(String guildId) {
        this.guildId = guildId;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(String timestamp) {
        this.timestamp = timestamp;
    }

    public GuildAuthor getAuthor() {
        return author;
    }

    public void setAuthor(GuildAuthor author) {
        this.author = author;
    }

    public GuildMember getMember() {
        return member;
    }

    public void setMember(GuildMember member) {
        this.member = member;
    }

    public List<MessageAttachment> getAttachments() {
        return attachments;
    }

    public void setAttachments(List<MessageAttachment> attachments) {
        this.attachments = attachments;
    }
}
