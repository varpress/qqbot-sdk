package qqbot.sdk.gateway;

/**
 * QQ 机器人 Gateway 订阅意图（intents）常量与多级降级策略。
 * <p>
 * 平台按权限位控制可收到的事件类型；部分权限需在 QQ 开放平台申请。若当前级别 Identify 后收到 Invalid Session 且不可 Resume，
 * 会按 {@link #INTENT_LEVELS} 顺序降级到下一级重试，直到连接成功或耗尽级别。
 */
public final class GatewayIntents {
    private GatewayIntents() {
    }

    /**
     * 频道基础数据（频道列表、成员等）
     */
    public static final int GUILDS = 1 << 0;
    /**
     * 频道成员相关事件
     */
    public static final int GUILD_MEMBERS = 1 << 1;
    /**
     * 频道公域消息（@ 机器人等），一般默认有
     */
    public static final int PUBLIC_GUILD_MESSAGES = 1 << 30;
    /**
     * 频道私信，需申请
     */
    public static final int DIRECT_MESSAGE = 1 << 12;
    /**
     * 群聊 + 单聊（C2C），需申请
     */
    public static final int GROUP_AND_C2C = 1 << 25;

    /**
     * 单级意图：名称、位掩码、可读描述。Identify 时发送的 intents 即该级的位掩码。
     */
    public static final class IntentLevel {
        public final String name;
        public final int intents;
        public final String description;

        public IntentLevel(String name, int intents, String description) {
            this.name = name;
            this.intents = intents;
            this.description = description;
        }
    }

    /**
     * 从高到低排列的权限级别。首次连接或恢复会话时使用 lastSuccessfulIntentLevel；Invalid Session 后无可用 session 时用 intentLevelIndex 递增尝试下一级。
     */
    public static final IntentLevel[] INTENT_LEVELS = {
            new IntentLevel("full", PUBLIC_GUILD_MESSAGES | DIRECT_MESSAGE | GROUP_AND_C2C, "群聊+私信+频道"),
            new IntentLevel("group+channel", PUBLIC_GUILD_MESSAGES | GROUP_AND_C2C, "群聊+频道"),
            new IntentLevel("channel-only", PUBLIC_GUILD_MESSAGES | GUILD_MEMBERS, "仅频道消息"),
    };
}
