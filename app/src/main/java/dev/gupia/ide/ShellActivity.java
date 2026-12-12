package dev.gupia.ide;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dev.gupia.ide.util.Prefs;

/** Small interactive shell running as the app user inside a project folder. */
public class ShellActivity extends AppCompatActivity {

    public static final String EXTRA_PROJECT_PATH = "project_path";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private TextView output;
    private EditText command;
    private Button run;
    private ScrollView scroll;
    private File root;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_shell);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());
        output = findViewById(R.id.shell_output);
        command = findViewById(R.id.shell_command);
        run = findViewById(R.id.shell_run);
        scroll = findViewById(R.id.shell_scroll);

        String path = getIntent().getStringExtra(EXTRA_PROJECT_PATH);
        root = path == null ? Prefs.workspace(this) : new File(path);
        if (root == null || !root.isDirectory()) {
            root = Prefs.workspace(this);
        }
        toolbar.setSubtitle(root.getAbsolutePath());
        append("Gupia shell — " + root.getAbsolutePath());
        append("Commands run as the Gupia app user. Type exit or press Back to leave.");

        run.setOnClickListener(v -> runCommand());
        findViewById(R.id.shell_clear).setOnClickListener(v -> output.setText(""));
        command.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND
                    || actionId == EditorInfo.IME_ACTION_DONE) {
                runCommand();
                return true;
            }
            return false;
        });
    }

    private void runCommand() {
        String line = command.getText() == null ? "" : command.getText().toString();
        if (TextUtils.isEmpty(line.trim())) {
            return;
        }
        command.setText("");
        append("$ " + line);
        run.setEnabled(false);
        executor.execute(() -> {
            int exit = -1;
            try {
                ProcessBuilder builder = new ProcessBuilder("/system/bin/sh", "-c", line);
                builder.directory(root);
                builder.redirectErrorStream(true);
                Process process = builder.start();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getInputStream()))) {
                    String text;
                    while ((text = reader.readLine()) != null) {
                        String out = text;
                        runOnUiThread(() -> append(out));
                    }
                }
                exit = process.waitFor();
            } catch (Exception error) {
                String message = error.getMessage();
                runOnUiThread(() -> append("error: " + message));
            }
            int code = exit;
            runOnUiThread(() -> {
                append("[exit " + code + "]");
                run.setEnabled(true);
            });
        });
    }

    private void append(String text) {
        output.append(text == null ? "" : text);
        output.append("\n");
        if (output.length() > 200000) {
            output.setText(output.getText().subSequence(output.length() - 100000,
                    output.length()));
        }
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
