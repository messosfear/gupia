package dev.gupia.ide;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.textfield.TextInputEditText;

import java.util.LinkedHashMap;
import java.util.Map;

import dev.gupia.ide.editor.ColorPickerDialog;
import dev.gupia.ide.editor.EditorTheme;
import dev.gupia.ide.editor.EditorThemeStore;
import dev.gupia.ide.util.Prefs;
import dev.gupia.ide.util.SafUtils;
import dev.gupia.ide.util.UiUtils;

public class ColorSchemeEditActivity extends AppCompatActivity {

    public static final String EXTRA_NAME = "theme_name";

    private TextInputEditText nameInput;
    private LinearLayout colorsContainer;
    private final Map<String, EditText> inputs = new LinkedHashMap<>();
    private final Map<String, View> swatches = new LinkedHashMap<>();
    private EditorTheme theme;
    private String originalName;
    private EditorTheme pendingExport;

    private final ActivityResultLauncher<String> exportPicker = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/json"), uri -> {
                if (uri == null || pendingExport == null) {
                    return;
                }
                try {
                    SafUtils.writeUri(this, uri, EditorThemeStore.exportJson(pendingExport));
                    UiUtils.toast(this, "Exported " + pendingExport.name);
                } catch (Exception e) {
                    UiUtils.toast(this, "Export failed: " + e.getMessage());
                } finally {
                    pendingExport = null;
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_color_scheme_edit);
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());
        nameInput = findViewById(R.id.scheme_name);
        colorsContainer = findViewById(R.id.colors_container);

        String name = getIntent().getStringExtra(EXTRA_NAME);
        theme = findTheme(name);
        if (theme == null || EditorThemeStore.isBuiltIn(theme.name)) {
            theme = EditorThemeStore.active(this).copy("Custom scheme");
        }
        originalName = theme.name;
        nameInput.setText(theme.name);
        buildRows();
        findViewById(R.id.save_scheme).setOnClickListener(v -> save());
        findViewById(R.id.export_scheme).setOnClickListener(v -> export());
    }

    private EditorTheme findTheme(String name) {
        if (name == null) {
            return null;
        }
        for (EditorTheme item : EditorThemeStore.all(this)) {
            if (item.name.equals(name)) {
                return item;
            }
        }
        return null;
    }

    private void buildRows() {
        colorsContainer.removeAllViews();
        inputs.clear();
        swatches.clear();
        for (String key : EditorTheme.KEYS) {
            colorsContainer.addView(row(key));
        }
    }

    private View row(String key) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(5), 0, dp(5));

        TextView label = new TextView(this);
        label.setText(EditorTheme.label(key));
        label.setTextColor(getColor(R.color.gupia_text));
        label.setTextSize(13);
        row.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        View swatch = new View(this);
        int size = dp(28);
        LinearLayout.LayoutParams swatchParams = new LinearLayout.LayoutParams(size, size);
        swatchParams.setMargins(dp(8), 0, dp(8), 0);
        row.addView(swatch, swatchParams);
        swatches.put(key, swatch);

        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(12);
        input.setTextColor(getColor(R.color.gupia_text));
        input.setBackgroundColor(getColor(R.color.gupia_surface_high));
        input.setPadding(dp(8), dp(6), dp(8), dp(6));
        int color = theme.color(key, Color.TRANSPARENT);
        input.setText(hex(color));
        setSwatch(swatch, color);
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
                dp(112), ViewGroup.LayoutParams.WRAP_CONTENT);
        row.addView(input, inputParams);
        inputs.put(key, input);

        swatch.setOnClickListener(v -> pick(key, input, swatch));
        input.setOnClickListener(v -> pick(key, input, swatch));
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                try {
                    setSwatch(swatch, Color.parseColor(s.toString().trim()));
                } catch (IllegalArgumentException ignored) {
                }
            }
        });
        return row;
    }

    private void pick(String key, EditText input, View swatch) {
        int initial;
        try {
            initial = Color.parseColor(input.getText().toString().trim());
        } catch (IllegalArgumentException e) {
            initial = theme.color(key, Color.TRANSPARENT);
        }
        ColorPickerDialog.show(this, initial, color -> {
            input.setText(hex(color));
            setSwatch(swatch, color);
        });
    }

    private void save() {
        EditorTheme edited = readTheme();
        if (edited == null) {
            return;
        }
        if (!edited.name.equals(originalName)) {
            for (EditorTheme item : EditorThemeStore.all(this)) {
                if (!item.name.equals(originalName) && item.name.equals(edited.name)) {
                    UiUtils.toast(this, "A color scheme with that name already exists");
                    return;
                }
            }
            if (!EditorThemeStore.isBuiltIn(originalName)) {
                EditorThemeStore.delete(this, originalName);
            }
        }
        EditorThemeStore.save(this, edited);
        Prefs.setColorScheme(this, edited.name);
        UiUtils.toast(this, "Saved " + edited.name);
        finish();
    }

    private void export() {
        EditorTheme edited = readTheme();
        if (edited == null) {
            return;
        }
        pendingExport = edited;
        exportPicker.launch(edited.name.replaceAll("[^A-Za-z0-9._-]+", "_") + ".json");
    }

    private EditorTheme readTheme() {
        String name = nameInput.getText() == null ? "" : nameInput.getText().toString().trim();
        if (name.isEmpty()) {
            UiUtils.toast(this, "Enter a scheme name");
            return null;
        }
        if (EditorThemeStore.isBuiltIn(name)) {
            UiUtils.toast(this, "Choose a different name");
            return null;
        }
        LinkedHashMap<String, Integer> colors = new LinkedHashMap<>();
        for (String key : EditorTheme.KEYS) {
            EditText input = inputs.get(key);
            try {
                colors.put(key, Color.parseColor(input.getText().toString().trim()));
            } catch (IllegalArgumentException e) {
                UiUtils.toast(this, "Invalid color for " + EditorTheme.label(key));
                return null;
            }
        }
        return new EditorTheme(name, colors);
    }

    private void setSwatch(View view, int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(6));
        drawable.setStroke(dp(1), 0x55FFFFFF);
        view.setBackground(drawable);
    }

    private String hex(int color) {
        return String.format("#%08X", color);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
