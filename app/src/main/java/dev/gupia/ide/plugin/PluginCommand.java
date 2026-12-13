package dev.gupia.ide.plugin;

/** A command contributed by a plugin and shown in the editor menu. */
public interface PluginCommand {
    String id();

    String title();

    void run(PluginCommandContext context) throws Exception;
}
