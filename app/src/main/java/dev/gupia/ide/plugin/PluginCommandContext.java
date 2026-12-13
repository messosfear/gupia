package dev.gupia.ide.plugin;

import android.app.Activity;
import android.content.Context;
import android.widget.Toast;

import java.io.File;

public final class PluginCommandContext {
    private final Activity activity;
    private final File projectRoot;

    public PluginCommandContext(Activity activity, File projectRoot) {
        this.activity = activity;
        this.projectRoot = projectRoot;
    }

    public Activity activity() {
        return activity;
    }

    public Context context() {
        return activity;
    }

    public File projectRoot() {
        return projectRoot;
    }

    public void toast(String message) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
    }
}
