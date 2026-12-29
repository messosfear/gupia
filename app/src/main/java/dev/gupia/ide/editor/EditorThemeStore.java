package dev.gupia.ide.editor;

import android.content.Context;
import android.graphics.Color;

import androidx.core.content.ContextCompat;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

import dev.gupia.ide.R;
import dev.gupia.ide.util.Prefs;

/** Loads built-in and user-defined editor themes from preferences. */
public final class EditorThemeStore {

    public static final String BUILT_IN_NAME = "Gupia Dark";
    private static final int FORMAT = 1;

    private EditorThemeStore() {
    }

    public static EditorTheme builtIn(Context context) {
        LinkedHashMap<String, Integer> colors = new LinkedHashMap<>();
        colors.put(EditorTheme.BACKGROUND, color(context, R.color.gupia_bg));
        colors.put(EditorTheme.TEXT, color(context, R.color.gupia_text));
        colors.put(EditorTheme.GUTTER_BACKGROUND, color(context, R.color.gupia_gutter));
        colors.put(EditorTheme.LINE_NUMBER, color(context, R.color.gupia_text_dim));
        colors.put(EditorTheme.LINE_NUMBER_CURRENT, color(context, R.color.gupia_accent));
        colors.put(EditorTheme.LINE_DIVIDER, color(context, R.color.gupia_surface_high));
        colors.put(EditorTheme.CURRENT_LINE, color(context, R.color.gupia_line_highlight));
        colors.put(EditorTheme.SELECTION, color(context, R.color.gupia_selection));
        colors.put(EditorTheme.KEYWORD, color(context, R.color.gupia_red));
        colors.put(EditorTheme.COMMENT, color(context, R.color.gupia_text_dim));
        colors.put(EditorTheme.LITERAL, color(context, R.color.gupia_amber));
        colors.put(EditorTheme.OPERATOR, color(context, R.color.gupia_text));
        colors.put(EditorTheme.XML_TAG, color(context, R.color.gupia_red));
        colors.put(EditorTheme.XML_ATTRIBUTE, color(context, R.color.gupia_amber));
        colors.put(EditorTheme.ANNOTATION, color(context, R.color.gupia_purple));
        colors.put(EditorTheme.FUNCTION, color(context, R.color.gupia_blue));
        colors.put(EditorTheme.IDENTIFIER, color(context, R.color.gupia_text));
        colors.put(EditorTheme.VARIABLE, color(context, R.color.gupia_text));
        colors.put(EditorTheme.COMPLETION_BACKGROUND, color(context, R.color.gupia_surface));
        colors.put(EditorTheme.COMPLETION_TEXT, color(context, R.color.gupia_text));
        colors.put(EditorTheme.COMPLETION_TEXT_SECONDARY, color(context, R.color.gupia_text_dim));
        colors.put(EditorTheme.COMPLETION_CURRENT, color(context, R.color.gupia_surface_high));
        return new EditorTheme(BUILT_IN_NAME, colors);
    }

    public static List<EditorTheme> all(Context context) {
        List<EditorTheme> themes = new ArrayList<>();
        themes.add(builtIn(context));
        themes.addAll(custom(context));
        return themes;
    }

    public static List<EditorTheme> custom(Context context) {
        List<EditorTheme> themes = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(Prefs.customColorSchemes(context));
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.optJSONObject(i);
                EditorTheme theme = fromJson(context, object);
                if (theme != null && !BUILT_IN_NAME.equals(theme.name)) {
                    themes.add(theme);
                }
            }
        } catch (JSONException ignored) {
        }
        return themes;
    }

    public static EditorTheme active(Context context) {
        String name = Prefs.colorScheme(context);
        for (EditorTheme theme : all(context)) {
            if (theme.name.equals(name)) {
                return theme;
            }
        }
        return builtIn(context);
    }

    public static void save(Context context, EditorTheme theme) {
        List<EditorTheme> themes = custom(context);
        boolean replaced = false;
        for (int i = 0; i < themes.size(); i++) {
            if (themes.get(i).name.equals(theme.name)) {
                themes.set(i, theme);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            themes.add(theme);
        }
        write(context, themes);
    }

    public static void delete(Context context, String name) {
        List<EditorTheme> themes = custom(context);
        themes.removeIf(theme -> theme.name.equals(name));
        write(context, themes);
        if (name.equals(Prefs.colorScheme(context))) {
            Prefs.setColorScheme(context, BUILT_IN_NAME);
        }
    }

    public static boolean isBuiltIn(String name) {
        return BUILT_IN_NAME.equals(name);
    }

    public static String exportJson(EditorTheme theme) {
        return toJson(theme).toString();
    }

    private static void write(Context context, List<EditorTheme> themes) {
        JSONArray array = new JSONArray();
        for (EditorTheme theme : themes) {
            array.put(toJson(theme));
        }
        Prefs.setCustomColorSchemes(context, array.toString());
    }

    private static JSONObject toJson(EditorTheme theme) {
        JSONObject object = new JSONObject();
        try {
            object.put("format", FORMAT);
            object.put("name", theme.name);
            JSONObject colors = new JSONObject();
            for (String key : EditorTheme.KEYS) {
                colors.put(key, hex(theme.color(key, Color.TRANSPARENT)));
            }
            object.put("colors", colors);
        } catch (JSONException ignored) {
        }
        return object;
    }

    private static EditorTheme fromJson(Context context, JSONObject object) {
        if (object == null) {
            return null;
        }
        String name = object.optString("name", "").trim();
        if (name.isEmpty()) {
            return null;
        }
        EditorTheme defaults = builtIn(context);
        JSONObject colors = object.optJSONObject("colors");
        LinkedHashMap<String, Integer> values = new LinkedHashMap<>();
        for (String key : EditorTheme.KEYS) {
            int fallback = defaults.color(key, Color.TRANSPARENT);
            String value = colors == null ? null : colors.optString(key, null);
            values.put(key, parse(value, fallback));
        }
        return new EditorTheme(name, values);
    }

    private static int color(Context context, int id) {
        return ContextCompat.getColor(context, id);
    }

    private static String hex(int color) {
        return String.format(Locale.ROOT, "#%08X", color);
    }

    private static int parse(String value, int fallback) {
        if (value == null || value.isEmpty()) {
            return fallback;
        }
        try {
            return Color.parseColor(value);
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }
}
