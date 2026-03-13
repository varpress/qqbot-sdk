package qqbot.sdk.config;

import qqbot.sdk.openclaw.OpenClawConfig;
import qqbot.sdk.types.QQBotAccountConfig;
import qqbot.sdk.types.ResolvedQQBotAccount;

import java.util.*;

/**
 * QQ Bot 账户配置解析。从 OpenClaw 配置中列出账户 ID、解析默认账户、解析指定账户的完整配置（appId、clientSecret、markdown 等）；依赖 OpenClawConfig 接口，由调用方注入实现。
 */
public class Config {
    public static final String DEFAULT_ACCOUNT_ID = "default";

    private static String normalizeAppId(Object raw) {
        if (raw == null) return "";
        return raw.toString().trim();
    }

    @SuppressWarnings("unchecked")
    public static List<String> listQQBotAccountIds(OpenClawConfig cfg) {
        Set<String> ids = new HashSet<>();
        Map<String, Object> channels = cfg != null ? cfg.getChannels() : null;
        Object qqbotObj = channels != null ? channels.get("qqbot") : null;
        Map<String, Object> qqbot = qqbotObj instanceof Map ? (Map<String, Object>) qqbotObj : null;

        if (qqbot != null && qqbot.get("appId") != null) {
            ids.add(DEFAULT_ACCOUNT_ID);
        }
        Object accounts = qqbot != null ? qqbot.get("accounts") : null;
        if (accounts instanceof Map) {
            for (Object accountId : ((Map<?, ?>) accounts).keySet()) {
                Object acc = ((Map<?, ?>) accounts).get(accountId);
                if (acc instanceof Map && ((Map<?, ?>) acc).get("appId") != null) {
                    ids.add(accountId.toString());
                }
            }
        }
        return new ArrayList<>(ids);
    }

    @SuppressWarnings("unchecked")
    public static String resolveDefaultQQBotAccountId(OpenClawConfig cfg) {
        Map<String, Object> channels = cfg != null ? cfg.getChannels() : null;
        Object qqbotObj = channels != null ? channels.get("qqbot") : null;
        Map<String, Object> qqbot = qqbotObj instanceof Map ? (Map<String, Object>) qqbotObj : null;
        if (qqbot != null && qqbot.get("appId") != null) {
            return DEFAULT_ACCOUNT_ID;
        }
        Object accounts = qqbot != null ? qqbot.get("accounts") : null;
        if (accounts instanceof Map) {
            Set<?> ids = ((Map<?, ?>) accounts).keySet();
            if (!ids.isEmpty()) {
                return ids.iterator().next().toString();
            }
        }
        return DEFAULT_ACCOUNT_ID;
    }

    @SuppressWarnings("unchecked")
    public static ResolvedQQBotAccount resolveQQBotAccount(OpenClawConfig cfg, String accountId) {
        String resolvedAccountId = accountId != null && !accountId.isEmpty() ? accountId : DEFAULT_ACCOUNT_ID;
        Map<String, Object> channels = cfg != null ? cfg.getChannels() : null;
        Object qqbotObj = channels != null ? (channels.get("qqbot") != null ? channels.get("qqbot") : channels.get("qq")) : null;
        Map<String, Object> qqbot = qqbotObj instanceof Map ? (Map<String, Object>) qqbotObj : null;

        Map<String, Object> accountConfig = new HashMap<>();
        String appId = "";
        String clientSecret = "";
        String secretSource = "none";

        if (DEFAULT_ACCOUNT_ID.equals(resolvedAccountId)) {
            if (qqbot != null) {
                accountConfig.put("enabled", qqbot.get("enabled"));
                accountConfig.put("name", qqbot.get("name"));
                accountConfig.put("appId", qqbot.get("appId"));
                accountConfig.put("clientSecret", qqbot.get("clientSecret") != null ? qqbot.get("clientSecret") : qqbot.get("secret"));
                accountConfig.put("clientSecretFile", qqbot.get("clientSecretFile"));
                accountConfig.put("dmPolicy", qqbot.get("dmPolicy"));
                accountConfig.put("allowFrom", qqbot.get("allowFrom"));
                accountConfig.put("systemPrompt", qqbot.get("systemPrompt"));
                accountConfig.put("imageServerBaseUrl", qqbot.get("imageServerBaseUrl"));
                accountConfig.put("markdownSupport", qqbot.get("markdownSupport") != Boolean.FALSE);
            }
            appId = normalizeAppId(qqbot != null ? qqbot.get("appId") : null);
        } else {
            Object accounts = qqbot != null ? qqbot.get("accounts") : null;
            Map<String, Object> account = null;
            if (accounts instanceof Map) {
                account = (Map<String, Object>) ((Map<?, ?>) accounts).get(resolvedAccountId);
            }
            if (account != null) {
                accountConfig = new HashMap<>(account);
            }
            appId = normalizeAppId(account != null ? account.get("appId") : null);
        }

        Object cs = accountConfig.get("clientSecret");
        Object csf = accountConfig.get("clientSecretFile");
        if (cs != null && cs.toString().length() > 0) {
            clientSecret = cs.toString();
            secretSource = "config";
        } else if (csf != null && csf.toString().length() > 0) {
            secretSource = "file";
        } else if (resolvedAccountId.equals(DEFAULT_ACCOUNT_ID)) {
            String envSecret = System.getenv("QQBOT_CLIENT_SECRET");
            if (envSecret != null && !envSecret.isEmpty()) {
                clientSecret = envSecret;
                secretSource = "env";
            }
        }

        if (appId.isEmpty() && resolvedAccountId.equals(DEFAULT_ACCOUNT_ID)) {
            String envAppId = System.getenv("QQBOT_APP_ID");
            if (envAppId != null) appId = normalizeAppId(envAppId);
        }

        ResolvedQQBotAccount out = new ResolvedQQBotAccount();
        out.setAccountId(resolvedAccountId);
        out.setName(accountConfig.get("name") != null ? accountConfig.get("name").toString() : null);
        out.setEnabled(accountConfig.get("enabled") != Boolean.FALSE);
        out.setAppId(appId);
        out.setClientSecret(clientSecret);
        out.setSecretSource(secretSource);
        out.setSystemPrompt(accountConfig.get("systemPrompt") != null ? accountConfig.get("systemPrompt").toString() : null);
        String imageUrl = accountConfig.get("imageServerBaseUrl") != null ? accountConfig.get("imageServerBaseUrl").toString() : null;
        if (imageUrl == null || imageUrl.isEmpty()) imageUrl = System.getenv("QQBOT_IMAGE_SERVER_BASE_URL");
        out.setImageServerBaseUrl(imageUrl);
        out.setMarkdownSupport(accountConfig.get("markdownSupport") != Boolean.FALSE);
        // config 可转为 QQBotAccountConfig POJO，此处简化
        return out;
    }

    /**
     * 应用账户配置，返回更新后的配置（简化：返回新 Map 结构）
     */
    @SuppressWarnings("unchecked")
    public static OpenClawConfig applyQQBotAccountConfig(OpenClawConfig cfg, String accountId,
                                                         String appId, String clientSecret, String clientSecretFile,
                                                         String name, String imageServerBaseUrl) {
        // 在 Java 中通常需要可变 config 实现类，此处仅做占位
        return cfg;
    }
}
