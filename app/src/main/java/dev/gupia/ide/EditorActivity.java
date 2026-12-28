package dev.gupia.ide;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.gupia.ide.build.BuildCancelledException;
import dev.gupia.ide.build.BuildEngine;
import dev.gupia.ide.build.BuildIssue;
import dev.gupia.ide.build.BuildListener;
import dev.gupia.ide.build.BuildLogParser;
import dev.gupia.ide.editor.CodeEditorView;
import dev.gupia.ide.lang.JavaLanguageServer;
import dev.gupia.ide.plugin.PluginCommand;
import dev.gupia.ide.plugin.PluginCommandContext;
import dev.gupia.ide.project.BuildVariant;
import dev.gupia.ide.project.Project;
import dev.gupia.ide.project.ProjectLoader;
import dev.gupia.ide.toolchain.AndroidToolchain;
import dev.gupia.ide.toolchain.KeyStoreManager;
import dev.gupia.ide.toolchain.SigningConfig;
import dev.gupia.ide.ui.BuildIssueAdapter;
import dev.gupia.ide.ui.FileTreeAdapter;
import dev.gupia.ide.util.FileUtils;
import dev.gupia.ide.util.Prefs;
import dev.gupia.ide.util.SafUtils;
import dev.gupia.ide.util.UiUtils;

public class EditorActivity extends AppCompatActivity {

    public static final String EXTRA_PROJECT_PATH = "project_path";

    private File root;
    private final ActivityResultLauncher<String[]> importFileLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(),
                    this::onImportFile);
    private File importTargetFolder;
    private Project project;
    private JavaLanguageServer languageServer;
    private File androidJar;
    private MaterialToolbar toolbar;
    private DrawerLayout drawer;
    private LinearLayout tabsBar;
    private FrameLayout editorContainer;
    private TextView noFile;
    private LinearLayout consolePanel;
    private TextView consoleText;
    private ScrollView consoleScroll;
    private View consoleProblemsContainer;
    private TextView consoleProblemsEmpty;
    private RecyclerView consoleProblemsList;
    private Button consoleOutput;
    private Button consoleProblems;
    private BuildIssueAdapter issueAdapter;
    private final BuildLogParser buildLogParser = new BuildLogParser();
    private ProgressBar buildProgress;
    private TextView statusFile;
    private TextView statusPosition;
    private TextView statusLanguage;
    private LinearLayout findBar;
    private EditText findInput;
    private EditText replaceInput;
    private FileTreeAdapter treeAdapter;
    private CodeEditorView editor;
    private Tab activeTab;
    private final Map<String, Tab> tabs = new LinkedHashMap<>();
    private final Map<Integer, PluginCommand> pluginCommands = new LinkedHashMap<>();
    private final SpannableStringBuilder consoleBuffer = new SpannableStringBuilder();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<String> pendingConsoleLines = new ArrayList<>();
    private final Object consoleQueueLock = new Object();
    private final Runnable consoleFlushRunnable = this::flushConsoleQueue;
    private boolean consoleFlushScheduled;
    private boolean building;
    private boolean consoleVisible;
    private File lastApk;
    private Button buildCancel;
    private volatile BuildEngine activeBuild;
    private volatile boolean cancelRequested;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_editor);
        String path = getIntent().getStringExtra(EXTRA_PROJECT_PATH);
        if (path == null) {
            finish();
            return;
        }
        root = new File(path);
        if (!root.isDirectory()) {
            UiUtils.toast(this, "Project folder not found");
            finish();
            return;
        }
        toolbar = findViewById(R.id.toolbar);
        drawer = findViewById(R.id.drawer);
        tabsBar = findViewById(R.id.tabs);
        editorContainer = findViewById(R.id.editor_container);
        noFile = findViewById(R.id.no_file);
        consolePanel = findViewById(R.id.console_panel);
        consoleText = findViewById(R.id.console_text);
        consoleScroll = findViewById(R.id.console_scroll);
        consoleProblemsContainer = findViewById(R.id.console_problems_container);
        consoleProblemsEmpty = findViewById(R.id.console_problems_empty);
        consoleProblemsList = findViewById(R.id.console_problems_list);
        consoleOutput = findViewById(R.id.console_output);
        consoleProblems = findViewById(R.id.console_problems);
        buildProgress = findViewById(R.id.build_progress);
        statusFile = findViewById(R.id.status_file);
        statusPosition = findViewById(R.id.status_position);
        statusLanguage = findViewById(R.id.status_language);
        findBar = findViewById(R.id.find_bar);
        findInput = findViewById(R.id.find_input);
        replaceInput = findViewById(R.id.replace_input);
        TextView projectTitle = findViewById(R.id.project_title);
        TextView projectSubtitle = findViewById(R.id.project_subtitle);
        projectTitle.setText(root.getName());
        projectSubtitle.setText(root.getAbsolutePath());

        toolbar.inflateMenu(R.menu.menu_editor);
        addPluginCommands();
        toolbar.setNavigationOnClickListener(v -> drawer.openDrawer(GravityCompat.START));
        toolbar.setOnMenuItemClickListener(this::onMenu);

        RecyclerView fileTree = findViewById(R.id.file_tree);
        fileTree.setLayoutManager(new LinearLayoutManager(this));
        treeAdapter = new FileTreeAdapter(new FileTreeAdapter.Listener() {
            @Override
            public void onFile(File file) {
                openFile(file);
            }

            @Override
            public void onFileLongPress(File file) {
                showFileOptions(file);
            }
        });
        fileTree.setAdapter(treeAdapter);
        treeAdapter.setRoot(root);

        findViewById(R.id.new_file).setOnClickListener(v -> newFileDialog(currentDirectory()));
        findViewById(R.id.new_folder).setOnClickListener(v -> newFolderDialog(currentDirectory()));
        findViewById(R.id.refresh_tree).setOnClickListener(v -> refreshTree());
        findViewById(R.id.console_clear).setOnClickListener(v -> clearConsole());
        findViewById(R.id.console_close).setOnClickListener(v -> hideConsole());
        buildCancel = findViewById(R.id.console_cancel);
        buildCancel.setOnClickListener(v -> cancelBuild());
        findViewById(R.id.console_copy).setOnClickListener(v -> copyBuildLog());
        issueAdapter = new BuildIssueAdapter(this::showIssueActions);
        consoleProblemsList.setLayoutManager(new LinearLayoutManager(this));
        consoleProblemsList.setAdapter(issueAdapter);
        consoleOutput.setOnClickListener(v -> showConsoleOutput());
        consoleProblems.setOnClickListener(v -> showConsoleProblems());
        findViewById(R.id.find_close).setOnClickListener(v -> hideFindBar());
        findViewById(R.id.find_next).setOnClickListener(v ->
                editor.findNext(findInput.getText().toString(), false));
        findViewById(R.id.find_prev).setOnClickListener(v ->
                editor.findNext(findInput.getText().toString(), true));
        findViewById(R.id.replace_one).setOnClickListener(v -> {
            if (editor != null) {
                editor.replaceCurrent(findInput.getText().toString(),
                        replaceInput.getText().toString());
            }
        });
        findViewById(R.id.replace_all).setOnClickListener(v -> {
            if (editor != null) {
                int count = editor.replaceAll(findInput.getText().toString(),
                        replaceInput.getText().toString());
                UiUtils.toast(this, "Replaced " + count);
            }
        });
        findInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (editor != null) {
                    editor.highlightFind(s.toString());
                }
            }
        });

        consoleText.setText("", TextView.BufferType.SPANNABLE);
        updateBuildControls();
        loadProject();
    }

    private boolean onMenu(MenuItem item) {
        int id = item.getItemId();
        PluginCommand pluginCommand = pluginCommands.get(id);
        if (pluginCommand != null) {
            runPluginCommand(pluginCommand);
            return true;
        }
        if (id == R.id.action_save) {
            saveCurrent();
            return true;
        }
        if (id == R.id.action_build) {
            showBuildVariantDialog(false);
            return true;
        }
        if (id == R.id.action_cancel_build) {
            cancelBuild();
            return true;
        }
        if (id == R.id.action_install) {
            if (lastApk != null && lastApk.isFile()) {
                installApk(lastApk);
            } else {
                showBuildVariantDialog(true);
            }
            return true;
        }
        if (id == R.id.action_find) {
            showFindBar();
            return true;
        }
        if (id == R.id.action_undo) {
            if (editor != null) {
                editor.undo();
            }
            return true;
        }
        if (id == R.id.action_redo) {
            if (editor != null) {
                editor.redo();
            }
            return true;
        }
        if (id == R.id.action_goto) {
            gotoLine();
            return true;
        }
        if (id == R.id.action_add_library) {
            addLibraryProject();
            return true;
        }
        if (id == R.id.action_reindex) {
            indexProject();
            return true;
        }
        if (id == R.id.action_plugins) {
            startActivity(new Intent(this, PluginsActivity.class));
            return true;
        }
        if (id == R.id.action_settings) {
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        }
        if (id == R.id.action_about) {
            showAbout();
            return true;
        }
        return false;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem cancel = menu.findItem(R.id.action_cancel_build);
        if (cancel != null) {
            cancel.setVisible(building);
        }
        MenuItem build = menu.findItem(R.id.action_build);
        if (build != null) {
            build.setEnabled(!building);
        }
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshPluginCommands();
        for (Tab tab : tabs.values()) {
            tab.view.refreshColorScheme();
        }
    }

    private void refreshPluginCommands() {
        if (toolbar == null) {
            return;
        }
        for (Integer id : pluginCommands.keySet()) {
            toolbar.getMenu().removeItem(id);
        }
        pluginCommands.clear();
        addPluginCommands();
    }

    private void addPluginCommands() {
        int id = 0x01000000;
        for (PluginCommand command : ((GupiaApp) getApplication()).plugins().commands()) {
            int itemId = id++;
            toolbar.getMenu().add(Menu.NONE, itemId, 100, command.title());
            pluginCommands.put(itemId, command);
        }
    }

    private void runPluginCommand(PluginCommand command) {
        try {
            command.run(new PluginCommandContext(this, root));
        } catch (Exception error) {
            UiUtils.toast(this, "Plugin command failed: " + error.getMessage());
        }
    }

    private void loadProject() {
        ((GupiaApp) getApplication()).background().execute(() -> {
            try {
                Project loaded = ProjectLoader.load(root);
                File androidJar = null;
                try {
                    androidJar = ((GupiaApp) getApplication()).toolchain()
                            .androidJar(loaded.compileSdk);
                } catch (Exception ignored) {
                }
                JavaLanguageServer server = new JavaLanguageServer(root,
                        loaded.allSourceDirs(), androidJar, loaded.allJars());
                File jar = androidJar;
                runOnUiThread(() -> {
                    project = loaded;
                    languageServer = server;
                    this.androidJar = jar;
                    toolbar.setTitle(loaded.name);
                    treeAdapter.setRoot(root);
                    for (Tab tab : tabs.values()) {
                        tab.view.setLanguageServer(server);
                    }
                    openStartFile();
                });
                server.index();
            } catch (Exception e) {
                runOnUiThread(() -> {
                    UiUtils.toast(this, "Cannot open project: " + e.getMessage());
                    finish();
                });
            }
        });
    }

    private void indexProject() {
        if (project == null) {
            return;
        }
        UiUtils.toast(this, "Indexing…");
        JavaLanguageServer server = new JavaLanguageServer(root, project.allSourceDirs(),
                androidJar, project.allJars());
        languageServer = server;
        for (Tab tab : tabs.values()) {
            tab.view.setLanguageServer(server);
        }
        ((GupiaApp) getApplication()).background().execute(() -> {
            server.index();
            runOnUiThread(() -> UiUtils.toast(this, "Index ready"));
        });
    }

    private void openStartFile() {
        List<File> javaFiles = FileUtils.find(root, ".java", 2000);
        for (File file : javaFiles) {
            if (file.getName().equals("MainActivity.java")) {
                openFile(file);
                return;
            }
        }
        if (!javaFiles.isEmpty()) {
            openFile(javaFiles.get(0));
        }
    }

    private void openFile(File file) {
        if (file == null || !file.isFile()) {
            return;
        }
        Tab existing = tabs.get(file.getAbsolutePath());
        if (existing != null) {
            selectTab(existing);
            return;
        }
        if (!FileUtils.isProbablyText(file)) {
            UiUtils.toast(this, "This looks like a binary file");
            return;
        }
        CodeEditorView view = new CodeEditorView(this);
        view.setLanguageServer(languageServer);
        view.setProjectRoot(root);
        view.setFontSize(Prefs.fontSize(this));
        view.setShowLineNumbers(Prefs.lineNumbers(this));
        view.setEditorListener(new CodeEditorView.Listener() {
            @Override
            public void onModifiedChanged(boolean modified) {
                if (activeTab != null) {
                    updateTabVisual(activeTab);
                }
            }

            @Override
            public void onCursorChanged(int line, int column) {
                statusPosition.setText("Ln " + line + ", Col " + column);
            }

            @Override
            public void onSaveRequested() {
                saveCurrent();
            }
        });
        try {
            view.setFile(file);
        } catch (IOException e) {
            UiUtils.toast(this, "Cannot read " + file.getName() + ": " + e.getMessage());
            return;
        }
        view.setVisibility(View.GONE);
        editorContainer.addView(view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        Tab tab = new Tab(file, view);
        tab.tabView = createTabView(tab);
        tabs.put(file.getAbsolutePath(), tab);
        tabsBar.addView(tab.tabView);
        selectTab(tab);
        drawer.closeDrawer(GravityCompat.START);
    }

    private View createTabView(Tab tab) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        layout.setPadding(dp(12), 0, dp(6), 0);
        layout.setMinimumWidth(dp(110));
        layout.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView title = new TextView(this);
        title.setTextSize(12);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        title.setTextColor(ContextCompat.getColor(this, R.color.gupia_text));
        layout.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView close = new ImageView(this);
        close.setImageResource(R.drawable.ic_close);
        close.setPadding(dp(6), dp(6), dp(6), dp(6));
        layout.addView(close, new LinearLayout.LayoutParams(dp(26), dp(26)));
        close.setOnClickListener(v -> closeTab(tab));
        layout.setOnClickListener(v -> selectTab(tab));
        tab.title = title;
        tab.close = close;
        tab.tabView = layout;
        updateTabVisual(tab);
        return layout;
    }

    private void updateTabVisual(Tab tab) {
        if (tab.title == null) {
            return;
        }
        String name = tab.file.getName();
        if (tab.view.isModified()) {
            name += " •";
        }
        tab.title.setText(name);
        boolean selected = tab == activeTab;
        tab.title.setTextColor(ContextCompat.getColor(this,
                selected ? R.color.gupia_accent : R.color.gupia_text_dim));
        tab.tabView.setBackgroundColor(ContextCompat.getColor(this,
                selected ? R.color.gupia_surface_high : R.color.gupia_surface));
    }

    private void selectTab(Tab tab) {
        if (tab == null) {
            return;
        }
        for (Tab other : tabs.values()) {
            other.view.setVisibility(other == tab ? View.VISIBLE : View.GONE);
            updateTabVisual(other);
        }
        activeTab = tab;
        editor = tab.view;
        noFile.setVisibility(View.GONE);
        editor.requestFocus();
        updateTabVisual(tab);
        statusFile.setText(FileUtils.relativePath(root, tab.file));
        statusLanguage.setText(editor.languageLabel());
        toolbar.setSubtitle(FileUtils.relativePath(root, tab.file));
        statusPosition.setText("Ln " + editor.getCursorLine() + ", Col "
                + editor.getCursorColumn());
    }

    private void closeTab(Tab tab) {
        if (tab.view.isModified()) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(tab.file.getName())
                    .setMessage(getString(R.string.unsaved_changes, tab.file.getName()))
                    .setNegativeButton(R.string.cancel, null)
                    .setNeutralButton("Discard", (dialog, which) -> removeTab(tab))
                    .setPositiveButton(R.string.save, (dialog, which) -> {
                        try {
                            tab.view.save();
                            removeTab(tab);
                        } catch (IOException e) {
                            UiUtils.toast(this, "Save failed: " + e.getMessage());
                        }
                    })
                    .show();
        } else {
            removeTab(tab);
        }
    }

    private void removeTab(Tab tab) {
        tabs.remove(tab.file.getAbsolutePath());
        tabsBar.removeView(tab.tabView);
        editorContainer.removeView(tab.view);
        tab.view.release();
        if (tab == activeTab) {
            activeTab = null;
            editor = null;
            if (tabs.isEmpty()) {
                noFile.setVisibility(View.VISIBLE);
                statusFile.setText("");
                statusLanguage.setText("");
                statusPosition.setText("");
                toolbar.setSubtitle("");
            } else {
                Tab last = null;
                for (Tab candidate : tabs.values()) {
                    last = candidate;
                }
                selectTab(last);
            }
        }
    }

    private void saveCurrent() {
        if (editor == null) {
            UiUtils.toast(this, "No file is open");
            return;
        }
        try {
            editor.save();
            updateTabVisual(activeTab);
            UiUtils.toast(this, "Saved " + activeTab.file.getName());
        } catch (IOException e) {
            UiUtils.toast(this, "Save failed: " + e.getMessage());
        }
    }

    private boolean saveAll() {
        for (Tab tab : tabs.values()) {
            if (tab.view.isModified()) {
                try {
                    tab.view.save();
                    updateTabVisual(tab);
                } catch (IOException e) {
                    UiUtils.toast(this, "Cannot save " + tab.file.getName());
                    return false;
                }
            }
        }
        return true;
    }

    private void showFindBar() {
        if (findBar.getVisibility() == View.VISIBLE) {
            hideFindBar();
            return;
        }
        findBar.setVisibility(View.VISIBLE);
        findInput.requestFocus();
        UiUtils.showKeyboard(this, findInput);
    }

    private void hideFindBar() {
        findBar.setVisibility(View.GONE);
        if (editor != null) {
            editor.highlightFind("");
        }
        UiUtils.hideKeyboard(this, findInput);
    }

    private void showConsole() {
        consoleVisible = true;
        consolePanel.setVisibility(View.VISIBLE);
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams)
                consolePanel.getLayoutParams();
        params.height = dp(270);
        consolePanel.setLayoutParams(params);
        showConsoleOutput();
        updateBuildControls();
    }

    private void showConsoleOutput() {
        consoleScroll.setVisibility(View.VISIBLE);
        consoleProblemsContainer.setVisibility(View.GONE);
        consoleOutput.setTextColor(ContextCompat.getColor(this, R.color.gupia_accent));
        consoleProblems.setTextColor(ContextCompat.getColor(this, R.color.gupia_text_dim));
    }

    private void showConsoleProblems() {
        consoleScroll.setVisibility(View.GONE);
        consoleProblemsContainer.setVisibility(View.VISIBLE);
        consoleProblemsEmpty.setVisibility(issueAdapter.size() == 0 ? View.VISIBLE : View.GONE);
        consoleProblemsList.setVisibility(issueAdapter.size() == 0 ? View.GONE : View.VISIBLE);
        consoleOutput.setTextColor(ContextCompat.getColor(this, R.color.gupia_text_dim));
        consoleProblems.setTextColor(ContextCompat.getColor(this, R.color.gupia_accent));
    }

    private void hideConsole() {
        consoleVisible = false;
        consolePanel.setVisibility(View.GONE);
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams)
                consolePanel.getLayoutParams();
        params.height = 0;
        consolePanel.setLayoutParams(params);
    }

    private void appendConsole(String line) {
        appendConsoleLine(line);
        refreshConsole();
    }

    private void appendConsoleLine(String line) {
        int start = consoleBuffer.length();
        consoleBuffer.append(line == null ? "" : line).append('\n');
        String lower = line == null ? "" : line.toLowerCase();
        if (lower.contains("error") || lower.startsWith("failed")) {
            consoleBuffer.setSpan(new ForegroundColorSpan(
                            ContextCompat.getColor(this, R.color.gupia_error)),
                    start, consoleBuffer.length(), 0);
        } else if (lower.contains("warning")) {
            consoleBuffer.setSpan(new ForegroundColorSpan(
                            ContextCompat.getColor(this, R.color.gupia_warning)),
                    start, consoleBuffer.length(), 0);
        }
        if (consoleBuffer.length() > 200000) {
            consoleBuffer.delete(0, 50000);
        }
        for (BuildIssue issue : buildLogParser.accept(line)) {
            addBuildIssue(issue);
        }
    }

    private void addBuildIssue(BuildIssue issue) {
        issueAdapter.add(issue);
        updateProblemCount();
    }

    private void finishBuildIssues() {
        for (BuildIssue issue : buildLogParser.finish()) {
            addBuildIssue(issue);
        }
    }

    private void updateProblemCount() {
        consoleProblems.setText("Problems (" + issueAdapter.size() + ")");
        if (consoleProblemsContainer.getVisibility() == View.VISIBLE) {
            showConsoleProblems();
        }
    }

    private void refreshConsole() {
        consoleText.setText(consoleBuffer);
        consoleScroll.post(() -> consoleScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void clearConsole() {
        synchronized (consoleQueueLock) {
            pendingConsoleLines.clear();
            consoleFlushScheduled = false;
        }
        handler.removeCallbacks(consoleFlushRunnable);
        consoleBuffer.clear();
        consoleText.setText("");
        buildLogParser.reset();
        issueAdapter.setIssues(null);
        updateProblemCount();
        showConsoleOutput();
    }

    /**
     * Called from the build worker. Logs are coalesced so a chatty compiler
     * cannot flood the main looper with one UI update per line.
     */
    private void postConsole(String line) {
        synchronized (consoleQueueLock) {
            pendingConsoleLines.add(line == null ? "" : line);
            if (consoleFlushScheduled) {
                return;
            }
            consoleFlushScheduled = true;
        }
        handler.postDelayed(consoleFlushRunnable, 50);
    }

    private void flushConsoleQueue() {
        List<String> lines;
        synchronized (consoleQueueLock) {
            consoleFlushScheduled = false;
            if (pendingConsoleLines.isEmpty()) {
                return;
            }
            lines = new ArrayList<>(pendingConsoleLines);
            pendingConsoleLines.clear();
        }
        for (String line : lines) {
            appendConsoleLine(line);
        }
        refreshConsole();
    }

    private void flushConsoleQueueNow() {
        handler.removeCallbacks(consoleFlushRunnable);
        flushConsoleQueue();
    }

    private void showBuildVariantDialog(boolean installAfter) {
        if (building) {
            UiUtils.toast(this, "A build is already running");
            return;
        }
        if (project == null) {
            UiUtils.toast(this, "Project is still loading");
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("Build variant")
                .setItems(new String[]{
                        "Debug — debuggable, signed with the generated debug key",
                        "Release — not debuggable, signed with your keystore"
                }, (dialog, which) -> buildProject(
                        which == 0 ? BuildVariant.DEBUG : BuildVariant.RELEASE,
                        installAfter))
                .show();
    }

    private boolean hasReleaseKeystore() {
        String path = Prefs.keystorePath(this);
        return path != null && !path.isEmpty() && new File(path).isFile();
    }

    private void showReleaseKeystoreRequired() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Release signing required")
                .setMessage("Release builds must be signed with your own keystore. "
                        + "Import a PKCS#12 or JKS keystore in Settings, then build again.")
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.settings, (dialog, which) ->
                        startActivity(new Intent(this, SettingsActivity.class)))
                .show();
    }

    private void buildProject(BuildVariant variant, boolean installAfter) {
        if (building) {
            UiUtils.toast(this, "A build is already running");
            return;
        }
        if (project == null) {
            UiUtils.toast(this, "Project is still loading");
            return;
        }
        if (variant == BuildVariant.RELEASE && !hasReleaseKeystore()) {
            showReleaseKeystoreRequired();
            return;
        }
        if (!saveAll()) {
            return;
        }
        showConsole();
        clearConsole();
        appendConsole("> Building " + project.name + " (" + variant.label + ")");
        building = true;
        cancelRequested = false;
        activeBuild = null;
        buildProgress.setProgress(0);
        updateBuildControls();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ((GupiaApp) getApplication()).buildExecutor().execute(() -> {
            try {
                Project fresh = ProjectLoader.load(root);
                AndroidToolchain toolchain = ((GupiaApp) getApplication()).toolchain();
                if (!toolchain.isReady()) {
                    postConsole("Extracting bundled toolchain…");
                    toolchain.installIfNeeded((message, percent) -> {
                        postConsole(message);
                        handler.post(() -> buildProgress.setProgress(
                                Math.min(10, percent / 10)));
                    });
                }
                if (cancelRequested) {
                    runOnUiThread(this::showBuildCancelled);
                    return;
                }
                SigningConfig signing;
                if (variant == BuildVariant.DEBUG) {
                    signing = KeyStoreManager.defaultConfig(EditorActivity.this);
                } else {
                    try {
                        signing = KeyStoreManager.userConfig(EditorActivity.this);
                    } catch (Exception e) {
                        throw new IllegalStateException("Release signing failed: "
                                + e.getMessage(), e);
                    }
                }
                postConsole("Signing: " + (variant == BuildVariant.DEBUG
                        ? "generated debug key" : "release keystore"));
                BuildEngine engine = new BuildEngine(toolchain, signing, getCacheDir(),
                        Prefs.ecjProceedOnError(this), variant, Prefs.shrink(this),
                        Prefs.dexer(this), Prefs.ecjFlags(this));
                activeBuild = engine;
                if (cancelRequested) {
                    engine.cancel();
                }
                engine.build(fresh, new BuildListener() {
                    @Override
                    public void onLog(String line) {
                        postConsole(line);
                    }

                    @Override
                    public void onStep(String name, int percent) {
                        postConsole("[" + percent + "%] " + name);
                        handler.post(() -> buildProgress.setProgress(percent));
                    }

                    @Override
                    public void onSuccess(File apk, String summary) {
                        runOnUiThread(() -> {
                            flushConsoleQueueNow();
                            completeBuild();
                            boolean newClasspath = project == null
                                    || fresh.allJars().size() > project.allJars().size();
                            project = fresh;
                            lastApk = apk;
                            appendConsole(summary);
                            appendConsole("APK: " + apk.getAbsolutePath());
                            showBuildResult(apk);
                            if (newClasspath) {
                                indexProject();
                            }
                            if (installAfter) {
                                installApk(apk);
                            }
                        });
                    }

                    @Override
                    public void onFailure(Exception error) {
                        runOnUiThread(() -> {
                            flushConsoleQueueNow();
                            completeBuild();
                            if (error instanceof BuildCancelledException) {
                                reportCancelled();
                            } else {
                                showBuildError(error);
                            }
                        });
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    boolean cancelled = cancelRequested || e instanceof InterruptedException;
                    flushConsoleQueueNow();
                    completeBuild();
                    if (cancelled) {
                        reportCancelled();
                    } else {
                        showBuildError(e);
                    }
                });
            }
        });
    }

    private void cancelBuild() {
        if (!building || cancelRequested) {
            return;
        }
        cancelRequested = true;
        BuildEngine engine = activeBuild;
        if (engine != null) {
            engine.cancel();
        }
        appendConsole(getString(R.string.cancelling));
        updateBuildControls();
    }

    private void completeBuild() {
        finishBuildIssues();
        building = false;
        activeBuild = null;
        cancelRequested = false;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        updateBuildControls();
    }

    private void showBuildCancelled() {
        completeBuild();
        reportCancelled();
    }

    private void reportCancelled() {
        appendConsole(getString(R.string.build_cancelled));
        UiUtils.toast(this, getString(R.string.build_cancelled));
    }

    private void updateBuildControls() {
        if (buildCancel != null) {
            buildCancel.setVisibility(building ? View.VISIBLE : View.GONE);
            buildCancel.setEnabled(building && !cancelRequested);
        }
        if (toolbar != null) {
            MenuItem cancel = toolbar.getMenu().findItem(R.id.action_cancel_build);
            if (cancel != null) {
                cancel.setVisible(building);
            }
            MenuItem build = toolbar.getMenu().findItem(R.id.action_build);
            if (build != null) {
                build.setEnabled(!building);
            }
        }
        invalidateOptionsMenu();
    }

    private void showBuildError(Exception error) {
        String message = error.getMessage();
        if (message == null || message.isEmpty()) {
            message = error.getClass().getSimpleName();
        }
        appendConsole("FAILED: " + message);
        if (issueAdapter.size() > 0) {
            showConsoleProblems();
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.build_failed)
                .setMessage(message)
                .setNeutralButton(R.string.copy_log, (dialog, which) -> copyBuildLog())
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    private void showIssueActions(BuildIssue issue) {
        File file = issue.resolveFile(root);
        String copyText = issue.raw.isEmpty() ? issue.displayMessage() : issue.raw;
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
                .setTitle(issue.severity == BuildIssue.Severity.ERROR
                        ? "Build error" : "Build warning")
                .setMessage(copyText)
                .setPositiveButton("Copy error", (dialog, which) ->
                        copyToClipboard("Build error", copyText));
        if (file != null && file.isFile()) {
            builder.setNeutralButton("Open file", (dialog, which) -> {
                openFile(file);
                if (editor != null && issue.line > 0) {
                    editor.gotoLine(issue.line);
                }
            });
        }
        if (issue.filePath != null) {
            String path = file == null ? issue.filePath : file.getAbsolutePath();
            builder.setNegativeButton("Copy path", (dialog, which) ->
                    copyToClipboard("File path", path));
        }
        builder.show();
    }

    private void copyToClipboard(String label, String text) {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(
                Context.CLIPBOARD_SERVICE);
        if (clipboard == null) {
            return;
        }
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text));
        UiUtils.toast(this, "Copied");
    }

    private void copyBuildLog() {
        String log = consoleBuffer.toString();
        if (log.trim().isEmpty()) {
            UiUtils.toast(this, getString(R.string.no_build_log));
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) getSystemService(
                Context.CLIPBOARD_SERVICE);
        if (clipboard == null) {
            UiUtils.toast(this, getString(R.string.no_build_log));
            return;
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("Gupia build log", log));
        UiUtils.toast(this, getString(R.string.log_copied));
    }

    private void showBuildResult(File apk) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.build_success)
                .setMessage(apk.getAbsolutePath() + "\n" + FileUtils.humanSize(apk.length()))
                .setNegativeButton(R.string.close, null)
                .setNeutralButton("Share", (dialog, which) -> shareApk(apk))
                .setPositiveButton(R.string.install, (dialog, which) -> installApk(apk))
                .show();
    }

    private File exportApk(File apk) throws IOException {
        File dir = getExternalFilesDir("output");
        if (dir == null) {
            dir = new File(getFilesDir(), "output");
        }
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Cannot create " + dir);
        }
        File target = new File(dir, apk.getName());
        FileUtils.copyFile(apk, target);
        return target;
    }

    private void installApk(File apk) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    && !getPackageManager().canRequestPackageInstalls()) {
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.install)
                        .setMessage(R.string.install_unknown_sources)
                        .setNegativeButton(R.string.cancel, null)
                        .setPositiveButton(R.string.settings, (dialog, which) -> {
                            try {
                                startActivity(new Intent(
                                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                        Uri.parse("package:" + getPackageName())));
                            } catch (Exception ignored) {
                            }
                        })
                        .show();
                return;
            }
            File target = exportApk(apk);
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", target);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            UiUtils.toast(this, "Install failed: " + e.getMessage());
        }
    }

    private void shareApk(File apk) {
        try {
            File target = exportApk(apk);
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", target);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("application/vnd.android.package-archive");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, "Share APK"));
        } catch (Exception e) {
            UiUtils.toast(this, "Share failed: " + e.getMessage());
        }
    }

    private void addLibraryProject() {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_input, null);
        TextInputEditText input = view.findViewById(R.id.input);
        input.setHint("../LibraryProject");
        new MaterialAlertDialogBuilder(this)
                .setTitle("Add ADT library")
                .setMessage("Enter a project folder containing AndroidManifest.xml "
                        + "or src/main/AndroidManifest.xml. Gupia writes "
                        + "android.library.reference.N to project.properties.")
                .setView(view)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton("Add", (dialog, which) -> {
                    String value = input.getText() == null ? ""
                            : input.getText().toString().trim();
                    if (value.isEmpty()) {
                        return;
                    }
                    File library = new File(value);
                    if (!library.isAbsolute()) {
                        library = new File(root, value);
                    }
                    try {
                        ProjectLoader.addLibraryReference(root, library);
                        UiUtils.toast(this, "Library added");
                        loadProject();
                    } catch (IOException e) {
                        UiUtils.toast(this, "Cannot add library: " + e.getMessage());
                    }
                })
                .show();
    }

    private void gotoLine() {
        if (editor == null) {
            return;
        }
        EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        new MaterialAlertDialogBuilder(this)
                .setTitle("Go to line")
                .setView(input)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.ok, (dialog, which) -> {
                    try {
                        int target = Integer.parseInt(input.getText().toString().trim());
                        editor.gotoLine(target);
                    } catch (NumberFormatException ignored) {
                    }
                })
                .show();
    }

    private void showAbout() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Gupia")
                .setMessage("On-device Android IDE.\n\nBuild pipeline: aapt → ECJ → R8/dx → "
                        + "zipalign → v1/v2 signing.\n\nBundled tools keep their original "
                        + "licenses: aapt, dx and R8/D8 (Apache 2.0), Eclipse ECJ (EPL).")
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    private File currentDirectory() {
        if (activeTab != null && activeTab.file.getParentFile() != null) {
            return activeTab.file.getParentFile();
        }
        return root;
    }

    private void newFileDialog(File parent) {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_input, null);
        TextInputEditText input = view.findViewById(R.id.input);
        input.setHint("MainActivity.java");
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.new_file)
                .setView(view)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.create, (dialog, which) -> {
                    String name = input.getText() == null ? ""
                            : input.getText().toString().trim();
                    if (name.isEmpty()) {
                        return;
                    }
                    File file = new File(parent, name);
                    try {
                        if (!file.exists()) {
                            FileUtils.writeText(file, "");
                        }
                        refreshTree();
                        openFile(file);
                    } catch (IOException e) {
                        UiUtils.toast(this, "Cannot create file: " + e.getMessage());
                    }
                })
                .show();
    }

    private void newFolderDialog(File parent) {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_input, null);
        TextInputEditText input = view.findViewById(R.id.input);
        input.setHint("folder");
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.new_folder)
                .setView(view)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.create, (dialog, which) -> {
                    String name = input.getText() == null ? ""
                            : input.getText().toString().trim();
                    if (name.isEmpty()) {
                        return;
                    }
                    File dir = new File(parent, name);
                    if (!dir.exists() && !dir.mkdirs()) {
                        UiUtils.toast(this, "Cannot create folder");
                        return;
                    }
                    refreshTree();
                })
                .show();
    }

    private void showFileOptions(File file) {
        List<String> options = new ArrayList<>();
        if (file.isDirectory()) {
            options.add("New file here");
            options.add("New folder here");
            options.add("Import file here");
        } else {
            options.add("Open");
        }
        options.add("Rename");
        options.add("Delete");
        new MaterialAlertDialogBuilder(this)
                .setTitle(file.getName())
                .setItems(options.toArray(new String[0]), (dialog, which) -> {
                    String choice = options.get(which);
                    if (choice.equals("Open")) {
                        openFile(file);
                    } else if (choice.equals("New file here")) {
                        newFileDialog(file);
                    } else if (choice.equals("New folder here")) {
                        newFolderDialog(file);
                    } else if (choice.equals("Import file here")) {
                        importTargetFolder = file;
                        importFileLauncher.launch(new String[]{"*/*"});
                    } else if (choice.equals("Rename")) {
                        renameFile(file);
                    } else if (choice.equals("Delete")) {
                        deleteFile(file);
                    }
                })
                .show();
    }

    private void onImportFile(Uri uri) {
        if (uri == null || importTargetFolder == null) {
            return;
        }
        String rawName = SafUtils.fileName(this, uri);
        String name = rawName == null ? "" : new File(rawName).getName();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) {
            name = "imported-file";
        }
        File target = new File(importTargetFolder, name);
        if (target.exists()) {
            UiUtils.confirm(this, "Replace file",
                    target.getName() + " already exists. Replace it?", () ->
                            copyImportedFile(uri, target));
        } else {
            copyImportedFile(uri, target);
        }
    }

    private void copyImportedFile(Uri uri, File target) {
        try {
            SafUtils.copyUri(this, uri, target);
            refreshTree();
            UiUtils.toast(this, "Imported " + target.getName());
        } catch (IOException e) {
            UiUtils.toast(this, "Import failed: " + e.getMessage());
        }
    }

    private void renameFile(File file) {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_input, null);
        TextInputEditText input = view.findViewById(R.id.input);
        input.setText(file.getName());
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.rename)
                .setView(view)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.rename, (dialog, which) -> {
                    String name = input.getText() == null ? ""
                            : input.getText().toString().trim();
                    if (name.isEmpty() || name.equals(file.getName())) {
                        return;
                    }
                    File target = new File(file.getParentFile(), name);
                    if (target.exists()) {
                        UiUtils.toast(this, "Already exists");
                        return;
                    }
                    Tab open = tabs.get(file.getAbsolutePath());
                    if (open != null) {
                        removeTab(open);
                    }
                    if (file.renameTo(target)) {
                        refreshTree();
                    } else {
                        UiUtils.toast(this, "Rename failed");
                    }
                })
                .show();
    }

    private void deleteFile(File file) {
        UiUtils.confirm(this, "Delete", "Delete " + file.getName() + "?", () -> {
            Tab open = tabs.get(file.getAbsolutePath());
            if (open != null) {
                removeTab(open);
            }
            if (FileUtils.deleteRecursive(file)) {
                refreshTree();
            } else {
                UiUtils.toast(this, "Delete failed");
            }
        });
    }

    private void refreshTree() {
        treeAdapter.refresh();
    }

    @Override
    public void onBackPressed() {
        if (drawer.isDrawerOpen(GravityCompat.START)) {
            drawer.closeDrawer(GravityCompat.START);
            return;
        }
        if (consoleVisible) {
            hideConsole();
            return;
        }
        if (findBar.getVisibility() == View.VISIBLE) {
            hideFindBar();
            return;
        }
        if (activeTab != null && activeTab.view.isModified()) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(activeTab.file.getName())
                    .setMessage(getString(R.string.unsaved_changes, activeTab.file.getName()))
                    .setNegativeButton(R.string.cancel, null)
                    .setNeutralButton("Discard", (dialog, which) -> finish())
                    .setPositiveButton(R.string.save, (dialog, which) -> {
                        try {
                            activeTab.view.save();
                            finish();
                        } catch (IOException e) {
                            UiUtils.toast(this, "Save failed: " + e.getMessage());
                        }
                    })
                    .show();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (Prefs.autoSave(this) && !building) {
            saveAll();
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(consoleFlushRunnable);
        for (Tab tab : tabs.values()) {
            tab.view.release();
        }
        tabs.clear();
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics()));
    }

    private final class Tab {
        final File file;
        final CodeEditorView view;
        View tabView;
        TextView title;
        ImageView close;

        Tab(File file, CodeEditorView view) {
            this.file = file;
            this.view = view;
        }
    }
}
