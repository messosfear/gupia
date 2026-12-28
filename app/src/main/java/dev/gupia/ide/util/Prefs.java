package dev.gupia.ide.util;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

import dev.gupia.ide.toolchain.Dexer;

public final class Prefs {

    private static final String NAME = "gupia";
    private static final String KEY_WORKSPACE = "workspace";
    private static final String KEY_SDK = "sdk";
    private static final String KEY_JAVA_LEVEL = "java_level";
    private static final String KEY_FONT_SIZE = "font_size";
    private static final String KEY_KEYSTORE = "keystore";
    private static final String KEY_ALIAS = "key_alias";
    private static final String KEY_RECENT = "recent_projects";
    private static final String KEY_AUTO_SAVE = "auto_save";
    private static final String KEY_SHOW_LINE_NUMBERS = "line_numbers";
    private static final String KEY_DISABLED_PLUGINS = "disabled_plugins";
    private static final String KEY_ECJ_PROCEED_ON_ERROR = "ecj_proceed_on_error";
    private static final String KEY_SHRINK = "shrink";
    private static final String KEY_DEXER = "dexer";
    private static final String KEY_ECJ_FLAGS = "ecj_flags";
    private static final String KEY_COLOR_SCHEME = "color_scheme";
    private static final String KEY_CUSTOM_COLOR_SCHEMES = "custom_color_schemes";

    private Prefs() {
    }

    public static SharedPreferences get(Context context) {
        return context.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static File workspace(Context context) {
        String path = get(context).getString(KEY_WORKSPACE, null);
        if (path != null) {
            return new File(path);
        }
        return defaultWorkspace(context);
    }

    public static File defaultWorkspace(Context context) {
        File documents = new File("/storage/emulated/0/Documents/GupiaProjects");
        if (documents.getParentFile() != null && documents.getParentFile().canWrite()) {
            return documents;
        }
        File external = context.getExternalFilesDir("projects");
        return external != null ? external : new File(context.getFilesDir(), "projects");
    }

    public static void setWorkspace(Context context, File dir) {
        get(context).edit().putString(KEY_WORKSPACE, dir.getAbsolutePath()).apply();
    }

    public static File sdkDir(Context context) {
        String path = get(context).getString(KEY_SDK, null);
        return path == null ? null : new File(path);
    }

    public static void setSdkDir(Context context, File dir) {
        if (dir == null) {
            get(context).edit().remove(KEY_SDK).apply();
        } else {
            get(context).edit().putString(KEY_SDK, dir.getAbsolutePath()).apply();
        }
    }

    public static int javaLevel(Context context) {
        return get(context).getInt(KEY_JAVA_LEVEL, 7);
    }

    public static void setJavaLevel(Context context, int level) {
        get(context).edit().putInt(KEY_JAVA_LEVEL, level).apply();
    }

    public static int fontSize(Context context) {
        return get(context).getInt(KEY_FONT_SIZE, 14);
    }

    public static void setFontSize(Context context, int size) {
        get(context).edit().putInt(KEY_FONT_SIZE, size).apply();
    }

    public static boolean autoSave(Context context) {
        return get(context).getBoolean(KEY_AUTO_SAVE, true);
    }

    public static void setAutoSave(Context context, boolean value) {
        get(context).edit().putBoolean(KEY_AUTO_SAVE, value).apply();
    }

    public static boolean ecjProceedOnError(Context context) {
        return get(context).getBoolean(KEY_ECJ_PROCEED_ON_ERROR, false);
    }

    public static void setEcjProceedOnError(Context context, boolean value) {
        get(context).edit().putBoolean(KEY_ECJ_PROCEED_ON_ERROR, value).apply();
    }

    public static boolean shrink(Context context) {
        return get(context).getBoolean(KEY_SHRINK, true);
    }

    public static void setShrink(Context context, boolean value) {
        get(context).edit().putBoolean(KEY_SHRINK, value).apply();
    }

    public static Dexer dexer(Context context) {
        String value = get(context).getString(KEY_DEXER, Dexer.DX.name());
        try {
            return Dexer.valueOf(value);
        } catch (IllegalArgumentException e) {
            return Dexer.DX;
        }
    }

    public static void setDexer(Context context, Dexer dexer) {
        get(context).edit().putString(KEY_DEXER, dexer.name()).apply();
    }

    public static String colorScheme(Context context) {
        return get(context).getString(KEY_COLOR_SCHEME, "");
    }

    public static void setColorScheme(Context context, String name) {
        get(context).edit().putString(KEY_COLOR_SCHEME,
                name == null ? "" : name).apply();
    }

    public static String customColorSchemes(Context context) {
        return get(context).getString(KEY_CUSTOM_COLOR_SCHEMES, "[]");
    }

    public static void setCustomColorSchemes(Context context, String json) {
        get(context).edit().putString(KEY_CUSTOM_COLOR_SCHEMES,
                json == null ? "[]" : json).apply();
    }

    public static String ecjFlags(Context context) {
        return get(context).getString(KEY_ECJ_FLAGS, "");
    }

    public static void setEcjFlags(Context context, String flags) {
        get(context).edit().putString(KEY_ECJ_FLAGS, flags == null ? "" : flags).apply();
    }

    public static boolean lineNumbers(Context context) {
        return get(context).getBoolean(KEY_SHOW_LINE_NUMBERS, true);
    }

    public static void setLineNumbers(Context context, boolean value) {
        get(context).edit().putBoolean(KEY_SHOW_LINE_NUMBERS, value).apply();
    }

    public static String keystorePath(Context context) {
        return get(context).getString(KEY_KEYSTORE, null);
    }

    public static void setKeystorePath(Context context, String path) {
        get(context).edit().putString(KEY_KEYSTORE, path).apply();
    }

    public static String keyAlias(Context context) {
        return get(context).getString(KEY_ALIAS, "gupia");
    }

    public static void setKeyAlias(Context context, String alias) {
        get(context).edit().putString(KEY_ALIAS, alias).apply();
    }

    public static boolean pluginEnabled(Context context, String id) {
        Set<String> disabled = get(context).getStringSet(KEY_DISABLED_PLUGINS,
                java.util.Collections.emptySet());
        return !disabled.contains(id);
    }

    public static void setPluginEnabled(Context context, String id, boolean enabled) {
        Set<String> disabled = new HashSet<>(get(context).getStringSet(
                KEY_DISABLED_PLUGINS, java.util.Collections.emptySet()));
        if (enabled) {
            disabled.remove(id);
        } else {
            disabled.add(id);
        }
        get(context).edit().putStringSet(KEY_DISABLED_PLUGINS, disabled).apply();
    }

    public static String recentProjects(Context context) {
        return get(context).getString(KEY_RECENT, "");
    }

    public static void setRecentProjects(Context context, String value) {
        get(context).edit().putString(KEY_RECENT, value).apply();
    }
}
