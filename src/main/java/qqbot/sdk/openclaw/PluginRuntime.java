package qqbot.sdk.openclaw;

/**
 * 插件运行时接口。提供配置、数据目录、channel 等，由框架注入。
 */
public interface PluginRuntime {
    OpenClawConfig getConfig();

    void setConfig(OpenClawConfig config);

    String getDataDir();

    /**
     * 可选，未实现可返回 null
     */
    default PluginRuntimeLog getLog() {
        return null;
    }

    interface PluginRuntimeLog {
        void info(String message, Object... args);

        void warn(String message, Object... args);

        void error(String message, Object... args);

        void debug(String message, Object... args);
    }
}
