package qqbot.sdk.openclaw;

import java.util.Map;

/**
 * OpenClaw 主配置对象。提供 channels（如 qqbot）等配置，由调用方注入实现。
 */
public interface OpenClawConfig {
    /**
     * 频道配置，key 如 qqbot, telegram 等
     */
    Map<String, Object> getChannels();

    void setChannels(Map<String, Object> channels);

    /**
     * 其他配置字段（可选）
     */
    default Map<String, Object> getExtra() {
        return null;
    }

    default void setExtra(Map<String, Object> extra) {
    }
}
