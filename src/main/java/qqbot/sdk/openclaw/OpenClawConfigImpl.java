package qqbot.sdk.openclaw;

import java.util.HashMap;
import java.util.Map;

/**
 * OpenClawConfig 的简单实现，便于测试与独立使用
 */
public class OpenClawConfigImpl implements OpenClawConfig {
    private Map<String, Object> channels = new HashMap<>();
    private Map<String, Object> extra = new HashMap<>();

    @Override
    public Map<String, Object> getChannels() {
        return channels;
    }

    @Override
    public void setChannels(Map<String, Object> channels) {
        this.channels = channels != null ? channels : new HashMap<>();
    }

    @Override
    public Map<String, Object> getExtra() {
        return extra;
    }

    @Override
    public void setExtra(Map<String, Object> extra) {
        this.extra = extra != null ? extra : new HashMap<>();
    }
}
