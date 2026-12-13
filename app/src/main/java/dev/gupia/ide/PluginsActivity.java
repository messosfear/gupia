package dev.gupia.ide;

import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.io.File;
import java.util.List;

import dev.gupia.ide.plugin.PluginInfo;
import dev.gupia.ide.plugin.PluginManager;
import dev.gupia.ide.util.FileUtils;
import dev.gupia.ide.util.SafUtils;
import dev.gupia.ide.util.UiUtils;

/** Lists built-in and external plugins, and installs plugin folders. */
public class PluginsActivity extends AppCompatActivity {

    private PluginManager plugins;
    private LinearLayout list;
    private TextView status;

    private final ActivityResultLauncher<Uri> installLauncher = registerForActivityResult(
            new ActivityResultContracts.OpenDocumentTree(), this::installPlugin);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_plugins);
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());
        list = findViewById(R.id.plugin_list);
        status = findViewById(R.id.plugin_status);
        plugins = ((GupiaApp) getApplication()).plugins();

        findViewById(R.id.plugin_reload).setOnClickListener(v -> {
            plugins.reload();
            refresh();
            UiUtils.toast(this, "Plugins reloaded");
        });
        findViewById(R.id.plugin_install).setOnClickListener(v -> installLauncher.launch(null));
        refresh();
    }

    private void installPlugin(Uri uri) {
        if (uri == null) {
            return;
        }
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {
        }
        File parent = plugins.pluginDir();
        String name = FileUtils.sanitizeFileName(SafUtils.displayName(this, uri));
        if (name.isEmpty() || name.equals("Imported project")) {
            name = "plugin";
        }
        File target = new File(parent, name);
        int suffix = 2;
        while (target.exists()) {
            target = new File(parent, name + "-" + suffix++);
        }
        File destination = target;
        UiUtils.toast(this, "Installing plugin…");
        ((GupiaApp) getApplication()).background().execute(() -> {
            try {
                SafUtils.copyTree(this, uri, destination);
                runOnUiThread(() -> {
                    plugins.reload();
                    refresh();
                    UiUtils.toast(this, "Plugin installed");
                });
            } catch (Exception error) {
                runOnUiThread(() -> UiUtils.toast(this,
                        "Install failed: " + error.getMessage()));
            }
        });
    }

    private void refresh() {
        list.removeAllViews();
        List<PluginInfo> infos = plugins.plugins();
        status.setText(infos.size() + " plugin(s) · " + plugins.pluginDir().getAbsolutePath());
        for (PluginInfo info : infos) {
            list.addView(createPluginView(info));
        }
        if (infos.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No plugins installed.");
            empty.setTextColor(getColor(R.color.gupia_text_dim));
            empty.setPadding(0, dp(20), 0, 0);
            list.addView(empty);
        }
    }

    private View createPluginView(PluginInfo info) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackgroundColor(getColor(R.color.gupia_surface));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        cardParams.bottomMargin = dp(8);
        card.setLayoutParams(cardParams);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText(info.name + (info.version.isEmpty() ? "" : "  v" + info.version));
        title.setTextColor(getColor(R.color.gupia_text));
        title.setTextSize(15);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        MaterialSwitch toggle = new MaterialSwitch(this);
        toggle.setChecked(info.enabled);
        toggle.setOnCheckedChangeListener((button, checked) -> {
            plugins.setEnabled(info.id, checked);
            refresh();
        });
        header.addView(toggle);
        card.addView(header);

        TextView detail = new TextView(this);
        String source = info.builtIn ? "Built in" : "External";
        detail.setText(source + " · " + info.id
                + (info.languages.isEmpty() ? "" : "\nLanguages: " + join(info.languages))
                + (info.commands.isEmpty() ? "" : "\nCommands: " + join(info.commands)));
        detail.setTextColor(getColor(R.color.gupia_text_dim));
        detail.setTextSize(12);
        detail.setPadding(0, dp(4), 0, 0);
        card.addView(detail);

        if (info.description != null && !info.description.isEmpty()) {
            TextView description = new TextView(this);
            description.setText(info.description);
            description.setTextColor(getColor(R.color.gupia_text_dim));
            description.setTextSize(12);
            description.setPadding(0, dp(6), 0, 0);
            card.addView(description);
        }
        if (info.error != null && !info.error.isEmpty()) {
            TextView error = new TextView(this);
            error.setText("Error: " + info.error);
            error.setTextColor(getColor(R.color.gupia_error));
            error.setTextSize(12);
            error.setPadding(0, dp(6), 0, 0);
            card.addView(error);
        }
        return card;
    }

    private String join(List<String> values) {
        StringBuilder builder = new StringBuilder();
        for (String value : values) {
            if (builder.length() > 0) {
                builder.append(", ");
            }
            builder.append(value);
        }
        return builder.toString();
    }

    private int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }
}
