package dev.gupia.ide;

import android.app.Application;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dev.gupia.ide.plugin.PluginManager;
import dev.gupia.ide.toolchain.AndroidToolchain;
import dev.gupia.ide.util.Prefs;

public class GupiaApp extends Application {

    private ExecutorService background;
    private ExecutorService buildExecutor;
    private AndroidToolchain toolchain;
    private PluginManager plugins;

    @Override
    public void onCreate() {
        super.onCreate();
        background = Executors.newFixedThreadPool(3);
        buildExecutor = Executors.newSingleThreadExecutor();
        toolchain = new AndroidToolchain(this);
        plugins = new PluginManager(this);
        plugins.load();
        ensureWorkspace();
    }

    public ExecutorService background() {
        return background;
    }

    public ExecutorService buildExecutor() {
        return buildExecutor;
    }

    public AndroidToolchain toolchain() {
        return toolchain;
    }

    public PluginManager plugins() {
        return plugins;
    }

    public File ensureWorkspace() {
        File workspace = Prefs.workspace(this);
        if (!workspace.exists() && !workspace.mkdirs()) {
            File fallback = getExternalFilesDir("projects");
            if (fallback == null) {
                fallback = new File(getFilesDir(), "projects");
            }
            if (!fallback.exists()) {
                fallback.mkdirs();
            }
            Prefs.setWorkspace(this, fallback);
            workspace = fallback;
        }
        return workspace;
    }
}
