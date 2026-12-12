package dev.gupia.ide.plugin;

/**
 * Entry point for a Gupia plugin. Plugins are loaded in-process and may add
 * language support or commands.
 */
public interface GupiaPlugin {
    String id();

    String name();

    String version();

    default String description() {
        return "";
    }

    void onLoad(PluginContext context) throws Exception;

    default void onUnload() {
    }
}
