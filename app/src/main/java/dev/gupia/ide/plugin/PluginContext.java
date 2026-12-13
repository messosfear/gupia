package dev.gupia.ide.plugin;

import android.content.Context;

import java.io.File;

/** Host services available while a plugin is being loaded. */
public interface PluginContext {
    Context androidContext();

    /** Private writable directory for this plugin. */
    File dataDir();

    void registerLanguage(LanguageSupport language);

    void registerCommand(PluginCommand command);

    void log(String message);
}
