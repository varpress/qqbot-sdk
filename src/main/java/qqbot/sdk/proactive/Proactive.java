package qqbot.sdk.proactive;

import qqbot.sdk.api.Api;
import qqbot.sdk.config.Config;
import qqbot.sdk.openclaw.OpenClawConfig;
import qqbot.sdk.outbound.Outbound;
import qqbot.sdk.outbound.OutboundResult;
import qqbot.sdk.types.ResolvedQQBotAccount;
import qqbot.sdk.known_users.KnownUser;
import qqbot.sdk.known_users.KnownUsers;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * QQ Bot 主动发送消息模块。提供单条/批量/广播发送，委托 KnownUsers 与 Outbound；支持 c2c、group 类型。
 */
public class Proactive {

    /**
     * 根据账户配置直接发送主动消息（不需要 cfg）
     *
     * @param type "c2c" | "group" | "channel"，决定调用单聊/群聊/频道接口
     */
    public static ProactiveSendResult sendProactiveMessageDirect(
            ResolvedQQBotAccount account, String to, String text, String type) {
        if (type == null) type = "c2c";
        String target = to;
        if ("group".equals(type)) target = "group:" + to;
        else if ("channel".equals(type)) target = "channel:" + to;
        OutboundResult r = Outbound.sendProactiveMessage(account, target, text);
        ProactiveSendResult result = new ProactiveSendResult();
        result.setSuccess(r.getError() == null);
        result.setMessageId(r.getMessageId());
        result.setTimestamp(r.getTimestamp());
        result.setError(r.getError());
        return result;
    }

    /**
     * 主动发送（带 OpenClaw 配置解析账户）
     */
    public static ProactiveSendResult sendProactive(ProactiveSendOptions options, OpenClawConfig cfg) {
        String to = options.getTo();
        String text = options.getText();
        String type = options.getType() != null ? options.getType() : "c2c";
        String imageUrl = options.getImageUrl();
        String accountId = options.getAccountId() != null ? options.getAccountId() : "default";

        ResolvedQQBotAccount account = Config.resolveQQBotAccount(cfg, accountId);
        if (account.getAppId() == null || account.getAppId().isEmpty() || account.getClientSecret() == null || account.getClientSecret().isEmpty()) {
            ProactiveSendResult r = new ProactiveSendResult();
            r.setSuccess(false);
            r.setError("QQBot not configured (missing appId or clientSecret)");
            return r;
        }
        if ("channel".equals(type)) {
            ProactiveSendResult r = new ProactiveSendResult();
            r.setSuccess(false);
            r.setError("Channel proactive messages are not supported. Please use group or c2c.");
            return r;
        }
        try {
            if (imageUrl != null && !imageUrl.isEmpty()) {
                try {
                    String token = Api.getAccessToken(account.getAppId(), account.getClientSecret());
                    if ("c2c".equals(type)) Api.sendC2CImageMessage(token, to, imageUrl, null, null);
                    else if ("group".equals(type)) Api.sendGroupImageMessage(token, to, imageUrl, null, null);
                } catch (Exception e) {
                    // 图片失败不阻断文本
                }
            }
            String target = "group".equals(type) ? "group:" + to : to;
            OutboundResult out = Outbound.sendProactiveMessage(account, target, text);
            ProactiveSendResult result = new ProactiveSendResult();
            result.setSuccess(out.getError() == null);
            result.setMessageId(out.getMessageId());
            result.setTimestamp(out.getTimestamp());
            result.setError(out.getError());
            return result;
        } catch (Exception e) {
            ProactiveSendResult r = new ProactiveSendResult();
            r.setSuccess(false);
            r.setError(e.getMessage());
            return r;
        }
    }

    /**
     * 批量发送主动消息
     */
    public static List<RecipientResult> sendBulkProactiveMessage(
            List<String> recipients, String text, String type,
            OpenClawConfig cfg, String accountId) {
        if (accountId == null) accountId = "default";
        if (type == null) type = "c2c";
        List<RecipientResult> results = new ArrayList<>();
        ProactiveSendOptions opts = new ProactiveSendOptions();
        opts.setText(text);
        opts.setType(type);
        opts.setAccountId(accountId);
        for (String to : recipients) {
            opts.setTo(to);
            ProactiveSendResult result = sendProactive(opts, cfg);
            results.add(new RecipientResult(to, result));
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return results;
    }

    /**
     * 广播消息给所有已知用户
     */
    public static BroadcastResult broadcastMessage(String text, OpenClawConfig cfg, String type, String accountId, Integer limit) {
        List<KnownUser> users = KnownUsers.listKnownUsers(accountId, type, null, limit, "lastSeenAt", "desc");
        List<RecipientResult> results = new ArrayList<>();
        int success = 0, failed = 0;
        for (KnownUser u : users) {
            if (!"c2c".equals(u.getType()) && !"group".equals(u.getType())) continue;
            ProactiveSendOptions opts = new ProactiveSendOptions();
            opts.setTo(u.getOpenid());
            opts.setText(text);
            opts.setType(u.getType());
            opts.setAccountId(u.getAccountId());
            ProactiveSendResult r = sendProactive(opts, cfg);
            results.add(new RecipientResult(u.getOpenid(), r));
            if (r.isSuccess()) success++;
            else failed++;
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        BroadcastResult br = new BroadcastResult();
        br.setTotal(results.size());
        br.setSuccess(success);
        br.setFailed(failed);
        br.setResults(results);
        return br;
    }

    /**
     * 获取已知用户统计（total、c2c、group、channel 数量）
     */
    public static Map<String, Integer> getKnownUsersStats(String accountId) {
        List<KnownUser> users = KnownUsers.listKnownUsers(accountId, null, null, null, "lastSeenAt", "desc");
        int c2c = 0, group = 0, channel = 0;
        for (KnownUser u : users) {
            if ("c2c".equals(u.getType())) c2c++;
            else if ("group".equals(u.getType())) group++;
            else if ("channel".equals(u.getType())) channel++;
        }
        return Map.of(
                "total", users.size(),
                "c2c", c2c,
                "group", group,
                "channel", channel
        );
    }

    public static class RecipientResult {
        private final String to;
        private final ProactiveSendResult result;

        public RecipientResult(String to, ProactiveSendResult result) {
            this.to = to;
            this.result = result;
        }

        public String getTo() {
            return to;
        }

        public ProactiveSendResult getResult() {
            return result;
        }
    }

    public static class BroadcastResult {
        private int total;
        private int success;
        private int failed;
        private List<RecipientResult> results;

        public int getTotal() {
            return total;
        }

        public void setTotal(int total) {
            this.total = total;
        }

        public int getSuccess() {
            return success;
        }

        public void setSuccess(int success) {
            this.success = success;
        }

        public int getFailed() {
            return failed;
        }

        public void setFailed(int failed) {
            this.failed = failed;
        }

        public List<RecipientResult> getResults() {
            return results;
        }

        public void setResults(List<RecipientResult> results) {
            this.results = results;
        }
    }
}
