package dev.gupia.ide;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;

import java.util.List;

import dev.gupia.ide.editor.EditorTheme;
import dev.gupia.ide.editor.EditorThemeStore;
import dev.gupia.ide.util.SafUtils;
import dev.gupia.ide.util.UiUtils;

public class ColorSchemeActivity extends AppCompatActivity {

    private LinearLayout container;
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
        setContentView(R.layout.activity_color_schemes);
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());
        container = findViewById(R.id.schemes_container);
        findViewById(R.id.new_scheme).setOnClickListener(v -> createScheme());
    }

    @Override
    protected void onResume() {
        super.onResume();
        rebuild();
    }

    private void rebuild() {
        container.removeAllViews();
        List<EditorTheme> themes = EditorThemeStore.all(this);
        for (EditorTheme theme : themes) {
            container.addView(row(theme));
        }
    }

    private MaterialCardView row(EditorTheme theme) {
        MaterialCardView card = new MaterialCardView(this);
        card.setCardBackgroundColor(getColor(R.color.gupia_surface));
        card.setStrokeColor(getColor(R.color.gupia_surface_high));
        card.setStrokeWidth(dp(1));
        card.setRadius(dp(14));
        card.setCardElevation(0);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardParams.bottomMargin = dp(10);
        card.setLayoutParams(cardParams);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(12), dp(14), dp(10));

        TextView name = new TextView(this);
        name.setText(theme.name);
        name.setTextColor(getColor(R.color.gupia_text));
        name.setTextSize(15);
        content.addView(name);

        TextView subtitle = new TextView(this);
        subtitle.setText(EditorThemeStore.isBuiltIn(theme.name)
                ? "Built-in palette" : "Custom palette");
        subtitle.setTextColor(getColor(R.color.gupia_text_dim));
        subtitle.setTextSize(11);
        content.addView(subtitle);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actionParams.topMargin = dp(4);
        content.addView(actions, actionParams);

        if (EditorThemeStore.isBuiltIn(theme.name)) {
            actions.addView(button("Duplicate", v -> duplicate(theme)));
        } else {
            actions.addView(button("Edit", v -> edit(theme)));
            actions.addView(button("Export", v -> export(theme)));
            actions.addView(button("Delete", v -> delete(theme)));
        }
        card.addView(content);
        return card;
    }

    private Button button(String label, android.view.View.OnClickListener listener) {
        MaterialButton button = new MaterialButton(this, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        button.setText(label);
        button.setTextSize(11);
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(10), 0, dp(10), 0);
        button.setOnClickListener(listener);
        return button;
    }

    private void createScheme() {
        TextInputEditText input = new TextInputEditText(this);
        input.setSingleLine(true);
        input.setHint("My color scheme");
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setPadding(dp(24), dp(8), dp(24), 0);
        wrapper.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new MaterialAlertDialogBuilder(this)
                .setTitle("New color scheme")
                .setView(wrapper)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton("Create", (dialog, which) -> {
                    String name = text(input);
                    if (name.isEmpty()) {
                        UiUtils.toast(this, "Enter a scheme name");
                        return;
                    }
                    name = uniqueName(name);
                    EditorTheme theme = EditorThemeStore.active(this).copy(name);
                    EditorThemeStore.save(this, theme);
                    edit(theme);
                })
                .show();
    }

    private void duplicate(EditorTheme theme) {
        String name = uniqueName(theme.name + " copy");
        EditorTheme copy = theme.copy(name);
        EditorThemeStore.save(this, copy);
        edit(copy);
    }

    private void edit(EditorTheme theme) {
        Intent intent = new Intent(this, ColorSchemeEditActivity.class);
        intent.putExtra(ColorSchemeEditActivity.EXTRA_NAME, theme.name);
        startActivity(intent);
    }

    private void export(EditorTheme theme) {
        pendingExport = theme;
        exportPicker.launch(theme.name.replaceAll("[^A-Za-z0-9._-]+", "_") + ".json");
    }

    private void delete(EditorTheme theme) {
        UiUtils.confirm(this, "Delete color scheme",
                "Delete " + theme.name + "?", () -> {
                    EditorThemeStore.delete(this, theme.name);
                    rebuild();
                });
    }

    private String uniqueName(String requested) {
        String base = requested.trim();
        if (base.isEmpty()) {
            base = "Color scheme";
        }
        List<EditorTheme> themes = EditorThemeStore.all(this);
        String name = base;
        int index = 2;
        while (contains(themes, name)) {
            name = base + " " + index++;
        }
        return name;
    }

    private boolean contains(List<EditorTheme> themes, String name) {
        for (EditorTheme theme : themes) {
            if (theme.name.equals(name)) {
                return true;
            }
        }
        return false;
    }

    private String text(TextInputEditText input) {
        return input.getText() == null ? "" : input.getText().toString().trim();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
