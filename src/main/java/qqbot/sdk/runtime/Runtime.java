package qqbot.sdk.runtime;

import qqbot.sdk.openclaw.PluginRuntime;

/**
 * QQ Bot 插件运行时注入。由框架设置，供 Gateway 等模块获取 PluginRuntime。
 */
public class Runtime {
    private static PluginRuntime runtime;

    public static void setQQBotRuntime(PluginRuntime next) {
        runtime = next;
    }

    public static PluginRuntime getQQBotRuntime() {
        if (runtime == null) {
            throw new IllegalStateException("QQBot runtime not initialized");
        }
        return runtime;
    }
}
