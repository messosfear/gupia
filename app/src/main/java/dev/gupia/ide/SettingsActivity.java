package dev.gupia.ide;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.text.Editable;
import android.text.TextWatcher;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;

import java.io.File;
import java.util.List;

import dev.gupia.ide.editor.EditorTheme;
import dev.gupia.ide.editor.EditorThemeStore;
import dev.gupia.ide.toolchain.AndroidToolchain;
import dev.gupia.ide.toolchain.Dexer;
import dev.gupia.ide.toolchain.KeyStoreManager;
import dev.gupia.ide.util.Prefs;
import dev.gupia.ide.util.SafUtils;
import dev.gupia.ide.util.UiUtils;

public class SettingsActivity extends AppCompatActivity {

    private TextView workspaceValue;
    private TextView sdkValue;
    private TextView toolchainStatus;
    private TextView keystoreValue;
    private TextView pluginStatus;
    private TextView fontSizeValue;
    private SeekBar fontSize;
    private MaterialSwitch autoSave;
    private MaterialSwitch lineNumbers;
    private MaterialSwitch ecjProceedOnError;
    private MaterialSwitch shrinkEnabled;
    private View dexerGroup;
    private Spinner dexerMode;
    private Spinner javaLevel;
    private Spinner colorScheme;
    private TextInputEditText ecjFlags;
    private TextInputEditText storePassword;
    private TextInputEditText keyAlias;
    private TextInputEditText keyPassword;
    private File pendingKeystore;
    private AlertDialog progressDialog;
    private boolean updatingColorScheme;

    private final ActivityResultLauncher<Uri> workspacePicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocumentTree(), uri -> {
                if (uri == null) {
                    return;
                }
                File dir = SafUtils.treeToFile(uri);
                if (dir == null) {
                    UiUtils.toast(this, "Choose a folder on internal storage");
                    return;
                }
                if (!dir.exists() && !dir.mkdirs()) {
                    UiUtils.toast(this, "Cannot write to " + dir);
                    return;
                }
                Prefs.setWorkspace(this, dir);
                updateValues();
            });

    private final ActivityResultLauncher<Uri> sdkPicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocumentTree(), uri -> {
                if (uri == null) {
                    return;
                }
                File dir = SafUtils.treeToFile(uri);
                if (dir == null) {
                    UiUtils.toast(this, "Choose a folder on internal storage");
                    return;
                }
                Prefs.setSdkDir(this, dir);
                updateValues();
            });

    private final ActivityResultLauncher<String[]> keystorePicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri == null) {
                    return;
                }
                try {
                    String name = uri.getLastPathSegment();
                    if (name == null) {
                        name = "keystore.p12";
                    }
                    if (name.contains("/")) {
                        name = name.substring(name.lastIndexOf('/') + 1);
                    }
                    File target = new File(getFilesDir(), "keys/" + name);
                    SafUtils.copyUri(this, uri, target);
                    pendingKeystore = target;
                    keystoreValue.setText(target.getAbsolutePath());
                } catch (Exception e) {
                    UiUtils.toast(this, "Cannot read keystore: " + e.getMessage());
                }
            });

    private final ActivityResultLauncher<String> storagePermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> updateValues());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        workspaceValue = findViewById(R.id.workspace_value);
        sdkValue = findViewById(R.id.sdk_value);
        toolchainStatus = findViewById(R.id.toolchain_status);
        keystoreValue = findViewById(R.id.keystore_value);
        pluginStatus = findViewById(R.id.plugin_status);
        fontSizeValue = findViewById(R.id.font_size_value);
        fontSize = findViewById(R.id.font_size);
        autoSave = findViewById(R.id.auto_save);
        lineNumbers = findViewById(R.id.line_numbers);
        ecjProceedOnError = findViewById(R.id.ecj_proceed_on_error);
        shrinkEnabled = findViewById(R.id.shrink_enabled);
        dexerGroup = findViewById(R.id.dexer_group);
        dexerMode = findViewById(R.id.dexer_mode);
        javaLevel = findViewById(R.id.java_level);
        colorScheme = findViewById(R.id.color_scheme);
        ecjFlags = findViewById(R.id.ecj_flags);
        storePassword = findViewById(R.id.store_password);
        keyAlias = findViewById(R.id.key_alias);
        keyPassword = findViewById(R.id.key_password);

        findViewById(R.id.choose_workspace).setOnClickListener(v -> workspacePicker.launch(null));
        findViewById(R.id.storage_permission).setOnClickListener(v -> requestStorage());
        findViewById(R.id.choose_sdk).setOnClickListener(v -> sdkPicker.launch(null));
        findViewById(R.id.clear_sdk).setOnClickListener(v -> {
            Prefs.setSdkDir(this, null);
            updateValues();
        });
        findViewById(R.id.choose_keystore).setOnClickListener(v -> keystorePicker.launch(
                new String[]{"application/x-pkcs12", "application/octet-stream", "*/*"}));
        findViewById(R.id.use_debug_key).setOnClickListener(v -> {
            KeyStoreManager.clearUserKeystore(this);
            pendingKeystore = null;
            keystoreValue.setText("Generated debug key (not for Play Store)");
            storePassword.setText("");
            keyAlias.setText("");
            keyPassword.setText("");
        });
        findViewById(R.id.install_toolchain).setOnClickListener(v -> installToolchain());
        findViewById(R.id.save_signing).setOnClickListener(v -> saveSigning());
        findViewById(R.id.manage_plugins).setOnClickListener(v ->
                startActivity(new Intent(this, PluginsActivity.class)));
        findViewById(R.id.manage_color_schemes).setOnClickListener(v ->
                startActivity(new Intent(this, ColorSchemeActivity.class)));

        ArrayAdapter<String> dexers = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Auto (D8 on Android 8.0+)", "D8", "dx"});
        dexerMode.setAdapter(dexers);
        dexerMode.setSelection(Prefs.dexer(this).ordinal());
        dexerMode.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view,
                                       int position, long id) {
                Prefs.setDexer(SettingsActivity.this, Dexer.values()[position]);
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
            }
        });

        ArrayAdapter<String> levels = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Java 7 (bundled ECJ limit)"});
        javaLevel.setAdapter(levels);
        colorScheme.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view,
                                       int position, long id) {
                if (updatingColorScheme) {
                    return;
                }
                List<EditorTheme> themes = EditorThemeStore.all(SettingsActivity.this);
                if (position >= 0 && position < themes.size()) {
                    Prefs.setColorScheme(SettingsActivity.this, themes.get(position).name);
                }
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
            }
        });

        javaLevel.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view,
                                       int position, long id) {
                Prefs.setJavaLevel(SettingsActivity.this, 7);
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
            }
        });

        fontSize.setMax(16);
        fontSize.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int size = 9 + progress;
                fontSizeValue.setText(size + " sp");
                if (fromUser) {
                    Prefs.setFontSize(SettingsActivity.this, size);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        autoSave.setOnCheckedChangeListener((buttonView, isChecked) ->
                Prefs.setAutoSave(this, isChecked));
        lineNumbers.setOnCheckedChangeListener((buttonView, isChecked) ->
                Prefs.setLineNumbers(this, isChecked));
        ecjProceedOnError.setOnCheckedChangeListener((buttonView, isChecked) ->
                Prefs.setEcjProceedOnError(this, isChecked));
        shrinkEnabled.setOnCheckedChangeListener((buttonView, isChecked) -> {
            Prefs.setShrink(this, isChecked);
            updateDexerVisibility();
        });
        ecjFlags.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                Prefs.setEcjFlags(SettingsActivity.this, s.toString());
            }
        });

        updateValues();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pluginStatus != null) {
            updateValues();
        }
    }

    private void updateValues() {
        workspaceValue.setText(Prefs.workspace(this).getAbsolutePath());
        File sdk = Prefs.sdkDir(this);
        sdkValue.setText(sdk == null ? "Bundled android.jar"
                : sdk.getAbsolutePath());
        AndroidToolchain toolchain = ((GupiaApp) getApplication()).toolchain();
        toolchainStatus.setText(toolchain.status());
        String keystore = Prefs.keystorePath(this);
        if (pendingKeystore != null) {
            keystoreValue.setText(pendingKeystore.getAbsolutePath());
        } else {
            keystoreValue.setText(keystore == null || keystore.isEmpty()
                    ? "Generated debug key (not for Play Store)" : keystore);
        }
        int size = Prefs.fontSize(this);
        fontSize.setProgress(size - 9);
        fontSizeValue.setText(size + " sp");
        autoSave.setChecked(Prefs.autoSave(this));
        lineNumbers.setChecked(Prefs.lineNumbers(this));
        ecjProceedOnError.setChecked(Prefs.ecjProceedOnError(this));
        shrinkEnabled.setChecked(Prefs.shrink(this));
        dexerMode.setSelection(Prefs.dexer(this).ordinal());
        updateDexerVisibility();
        javaLevel.setSelection(Prefs.javaLevel(this) >= 8 ? 1 : 0);
        updateColorSchemeSpinner();
        ecjFlags.setText(Prefs.ecjFlags(this));
        keyAlias.setText(Prefs.keyAlias(this));
        pluginStatus.setText(((GupiaApp) getApplication()).plugins().plugins().size()
                + " plugin(s) installed. Manage built-in and external plugins.");
    }

    private void updateColorSchemeSpinner() {
        updatingColorScheme = true;
        List<EditorTheme> themes = EditorThemeStore.all(this);
        String[] names = new String[themes.size()];
        int selected = 0;
        String active = Prefs.colorScheme(this);
        for (int i = 0; i < themes.size(); i++) {
            names[i] = themes.get(i).name;
            if (themes.get(i).name.equals(active)) {
                selected = i;
            }
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, names);
        colorScheme.setAdapter(adapter);
        colorScheme.setSelection(selected, false);
        updatingColorScheme = false;
    }

    private void updateDexerVisibility() {
        dexerGroup.setVisibility(Prefs.shrink(this) ? View.GONE : View.VISIBLE);
    }

    private void saveSigning() {
        String path = pendingKeystore != null ? pendingKeystore.getAbsolutePath()
                : Prefs.keystorePath(this);
        String storePass = text(storePassword);
        String alias = text(keyAlias);
        String keyPass = text(keyPassword);
        if (path == null || path.isEmpty()) {
            KeyStoreManager.clearUserKeystore(this);
            UiUtils.toast(this, "Using the generated debug key");
            return;
        }
        if (storePass.isEmpty()) {
            UiUtils.toast(this, "Enter the keystore password");
            return;
        }
        if (keyPass.isEmpty()) {
            keyPass = storePass;
        }
        try {
            KeyStoreManager.load(new File(path), storePass, alias, keyPass);
            KeyStoreManager.rememberUserKeystore(this, path, storePass, alias, keyPass);
            pendingKeystore = null;
            UiUtils.toast(this, "Signing settings saved");
        } catch (Exception e) {
            UiUtils.toast(this, "Cannot open keystore: " + e.getMessage());
        }
    }

    private String text(TextInputEditText input) {
        return input.getText() == null ? "" : input.getText().toString();
    }

    private void installToolchain() {
        progressDialog = new MaterialAlertDialogBuilder(this)
                .setTitle("Installing toolchain")
                .setMessage("Extracting aapt, android.jar, ECJ and dx…")
                .setCancelable(false)
                .create();
        progressDialog.show();
        ((GupiaApp) getApplication()).background().execute(() -> {
            try {
                ((GupiaApp) getApplication()).toolchain().installIfNeeded(
                        (message, percent) -> runOnUiThread(() ->
                                progressDialog.setMessage(message + " (" + percent + "%)")));
                runOnUiThread(() -> {
                    dismissProgress();
                    updateValues();
                    UiUtils.toast(this, "Toolchain installed");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    dismissProgress();
                    updateValues();
                    UiUtils.toast(this, "Install failed: " + e.getMessage());
                });
            }
        });
    }

    private void requestStorage() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
        } else {
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        }
    }

    private void dismissProgress() {
        if (progressDialog != null && progressDialog.isShowing()) {
            progressDialog.dismiss();
        }
        progressDialog = null;
    }
}
