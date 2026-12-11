package dev.gupia.ide;

import android.app.Application;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dev.gupia.ide.toolchain.AndroidToolchain;
import dev.gupia.ide.util.Prefs;

public class GupiaApp extends Application {

    private ExecutorService background;
    private AndroidToolchain toolchain;

    @Override
    public void onCreate() {
        super.onCreate();
        background = Executors.newFixedThreadPool(3);
        toolchain = new AndroidToolchain(this);
        ensureWorkspace();
    }

    public ExecutorService background() {
        return background;
    }

    public AndroidToolchain toolchain() {
        return toolchain;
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
