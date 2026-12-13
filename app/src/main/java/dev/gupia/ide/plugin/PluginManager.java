package dev.gupia.ide.plugin;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import dalvik.system.DexClassLoader;

import dev.gupia.ide.plugin.builtin.KotlinPlugin;
import dev.gupia.ide.plugin.builtin.ShellPlugin;
import dev.gupia.ide.util.FileUtils;
import dev.gupia.ide.util.Prefs;

/**
 * Loads built-in and external plugins. External plugins live in
 * Android/data/dev.gupia.ide/files/plugins/<id>/ and must contain
 * plugin.properties plus plugin.apk, plugin.jar or classes.dex.
 */
public final class PluginManager {

    private static final String TAG = "GupiaPlugins";

    private final Context context;
    private final File pluginDir;
    private final List<PluginInfo> infos = new ArrayList<>();
    private final Map<String, GupiaPlugin> loaded = new LinkedHashMap<>();
    private final List<LanguageSupport> languages = new ArrayList<>();
    private final List<PluginCommand> commands = new ArrayList<>();

    public PluginManager(Context context) {
        this.context = context.getApplicationContext();
        File external = this.context.getExternalFilesDir("plugins");
        this.pluginDir = external != null ? external : new File(this.context.getFilesDir(), "plugins");
    }

    public synchronized void load() {
        unload();
        loadExternal();
        loadBuiltin(new KotlinPlugin());
        loadBuiltin(new ShellPlugin());
    }

    public synchronized void reload() {
        load();
    }

    private void unload() {
        for (GupiaPlugin plugin : loaded.values()) {
            try {
                plugin.onUnload();
            } catch (Throwable error) {
                Log.w(TAG, "Plugin unload failed: " + plugin.id(), error);
            }
        }
        loaded.clear();
        infos.clear();
        languages.clear();
        commands.clear();
    }

    private void loadBuiltin(GupiaPlugin plugin) {
        PluginInfo info = new PluginInfo(plugin.id(), plugin.name(), plugin.version(),
                plugin.description(), null, true);
        infos.add(info);
        info.enabled = Prefs.pluginEnabled(context, plugin.id());
        if (!info.enabled) {
            return;
        }
        try {
            plugin.onLoad(new ContextImpl(info, new File(pluginDir, "data/" + plugin.id())));
            loaded.put(plugin.id(), plugin);
        } catch (Throwable error) {
            info.enabled = false;
            info.error = message(error);
            Log.w(TAG, "Built-in plugin failed: " + plugin.id(), error);
        }
    }

    private void loadExternal() {
        File[] children = pluginDir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (!child.isDirectory()) {
                continue;
            }
            File properties = new File(child, "plugin.properties");
            if (!properties.isFile()) {
                continue;
            }
            PluginInfo info = readInfo(child, properties);
            infos.add(info);
            info.enabled = Prefs.pluginEnabled(context, info.id);
            if (!info.enabled) {
                continue;
            }
            File dex = findDex(child);
            if (dex == null) {
                info.enabled = false;
                info.error = "Missing plugin.apk, plugin.jar or classes.dex";
                continue;
            }
            String mainClass = readProperty(properties, "mainClass");
            if (mainClass.isEmpty()) {
                info.enabled = false;
                info.error = "Missing mainClass in plugin.properties";
                continue;
            }
            try {
                File optimized = new File(context.getCodeCacheDir(), "plugins/" + info.id);
                if (!optimized.exists() && !optimized.mkdirs()) {
                    throw new IOException("Cannot create " + optimized);
                }
                File localDex = new File(optimized, dex.getName());
                if (localDex.exists()) {
                    localDex.setWritable(true);
                    localDex.delete();
                }
                FileUtils.copyFile(dex, localDex);
                if (!localDex.setReadOnly()) {
                    Log.w(TAG, "Could not mark plugin read-only: " + localDex);
                }
                DexClassLoader loader = new DexClassLoader(localDex.getAbsolutePath(),
                        optimized.getAbsolutePath(), null, context.getClassLoader());
                Class<?> type = Class.forName(mainClass, true, loader);
                Object instance = type.getDeclaredConstructor().newInstance();
                if (!(instance instanceof GupiaPlugin)) {
                    throw new IllegalArgumentException(mainClass + " does not implement GupiaPlugin");
                }
                GupiaPlugin plugin = (GupiaPlugin) instance;
                int languageStart = languages.size();
                int commandStart = commands.size();
                try {
                    plugin.onLoad(new ContextImpl(info, new File(pluginDir, "data/" + info.id)));
                } catch (Throwable error) {
                    while (languages.size() > languageStart) {
                        languages.remove(languages.size() - 1);
                    }
                    while (commands.size() > commandStart) {
                        commands.remove(commands.size() - 1);
                    }
                    throw error;
                }
                loaded.put(info.id, plugin);
            } catch (Throwable error) {
                info.enabled = false;
                info.error = message(error);
                Log.w(TAG, "Plugin failed: " + info.id, error);
            }
        }
    }

    private PluginInfo readInfo(File root, File properties) {
        String id = readProperty(properties, "id");
        if (id.isEmpty()) {
            id = root.getName();
        }
        String name = readProperty(properties, "name");
        if (name.isEmpty()) {
            name = id;
        }
        String version = readProperty(properties, "version");
        String description = readProperty(properties, "description");
        return new PluginInfo(id, name, version, description, root, false);
    }

    private File findDex(File root) {
        String[] names = {"plugin.apk", "plugin.jar", "classes.dex"};
        for (String name : names) {
            File file = new File(root, name);
            if (file.isFile()) {
                return file;
            }
        }
        return null;
    }

    private String readProperty(File file, String key) {
        Properties values = new Properties();
        try {
            String text = FileUtils.readText(file);
            if (text.startsWith("\uFEFF")) {
                text = text.substring(1);
            }
            values.load(new StringReader(text));
        } catch (IOException ignored) {
        }
        return values.getProperty(key, "").trim();
    }

    private String message(Throwable error) {
        String text = error.getMessage();
        return text == null || text.isEmpty() ? error.getClass().getSimpleName() : text;
    }

    public synchronized List<PluginInfo> plugins() {
        return Collections.unmodifiableList(new ArrayList<>(infos));
    }

    public synchronized List<PluginCommand> commands() {
        return Collections.unmodifiableList(new ArrayList<>(commands));
    }

    public synchronized List<LanguageSupport> languages() {
        return Collections.unmodifiableList(new ArrayList<>(languages));
    }

    public synchronized LanguageSupport languageFor(File file) {
        if (file == null) {
            return null;
        }
        for (LanguageSupport language : languages) {
            try {
                if (language.supports(file)) {
                    return language;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    public synchronized boolean setEnabled(String id, boolean enabled) {
        Prefs.setPluginEnabled(context, id, enabled);
        load();
        return true;
    }

    public File pluginDir() {
        if (!pluginDir.exists()) {
            pluginDir.mkdirs();
        }
        return pluginDir;
    }

    private final class ContextImpl implements PluginContext {
        private final PluginInfo info;
        private final File dataDir;

        ContextImpl(PluginInfo info, File dataDir) {
            this.info = info;
            this.dataDir = dataDir;
        }

        @Override
        public Context androidContext() {
            return context;
        }

        @Override
        public File dataDir() {
            if (!dataDir.exists()) {
                dataDir.mkdirs();
            }
            return dataDir;
        }

        @Override
        public void registerLanguage(LanguageSupport language) {
            if (language == null) {
                return;
            }
            languages.add(language);
            info.languages.add(language.label());
        }

        @Override
        public void registerCommand(PluginCommand command) {
            if (command == null) {
                return;
            }
            commands.add(command);
            info.commands.add(command.title());
        }

        @Override
        public void log(String message) {
            Log.i(TAG + "/" + info.id, message == null ? "" : message);
        }
    }
}
