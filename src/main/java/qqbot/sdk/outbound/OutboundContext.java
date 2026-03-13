package qqbot.sdk.outbound;

import qqbot.sdk.types.ResolvedQQBotAccount;

/**
 * 发送文本上下文。包含发送目标、账户、文本、回复消息 ID 等。
 */
public class OutboundContext {
    private String to;
    private String text;
    private String accountId;
    private String replyToId;
    private ResolvedQQBotAccount account;
    /** 可选。用于 <qqvoice> 内为纯文本时解析 TTS 配置（resolveTTSConfig）并生成语音。 */
    private Object cfg;

    public String getTo() {
        return to;
    }

    public void setTo(String to) {
        this.to = to;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public String getAccountId() {
        return accountId;
    }

    public void setAccountId(String accountId) {
        this.accountId = accountId;
    }

    public String getReplyToId() {
        return replyToId;
    }

    public void setReplyToId(String replyToId) {
        this.replyToId = replyToId;
    }

    public ResolvedQQBotAccount getAccount() {
        return account;
    }

    public void setAccount(ResolvedQQBotAccount account) {
        this.account = account;
    }

    public Object getCfg() {
        return cfg;
    }

    public void setCfg(Object cfg) {
        this.cfg = cfg;
    }
}
