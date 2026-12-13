package dev.gupia.ide.plugin;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Metadata shown by the plugin manager UI. */
public final class PluginInfo {
    public final String id;
    public final String name;
    public final String version;
    public final String description;
    public final File source;
    public final boolean builtIn;
    public boolean enabled;
    public String error;
    public final List<String> languages = new ArrayList<>();
    public final List<String> commands = new ArrayList<>();

    public PluginInfo(String id, String name, String version, String description,
                      File source, boolean builtIn) {
        this.id = id;
        this.name = name;
        this.version = version;
        this.description = description;
        this.source = source;
        this.builtIn = builtIn;
    }
}
