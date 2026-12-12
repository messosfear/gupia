package dev.gupia.ide;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.textfield.TextInputEditText;

import java.io.File;
import java.util.List;

import dev.gupia.ide.project.Project;
import dev.gupia.ide.project.ProjectCreator;
import dev.gupia.ide.project.ProjectEntry;
import dev.gupia.ide.project.ProjectScanner;
import dev.gupia.ide.project.ProjectType;
import dev.gupia.ide.ui.ProjectListAdapter;
import dev.gupia.ide.util.FileUtils;
import dev.gupia.ide.util.Prefs;
import dev.gupia.ide.util.SafUtils;
import dev.gupia.ide.util.UiUtils;

public class MainActivity extends AppCompatActivity {

    private MaterialToolbar toolbar;
    private RecyclerView projectList;
    private View emptyState;
    private TextView storageBanner;
    private ProjectListAdapter adapter;
    private AlertDialog progressDialog;

    private final ActivityResultLauncher<Uri> importLauncher = registerForActivityResult(
            new ActivityResultContracts.OpenDocumentTree(), this::onImportFolder);

    private final ActivityResultLauncher<String> storagePermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(),
                    granted -> updateStorageUi());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        toolbar = findViewById(R.id.toolbar);
        projectList = findViewById(R.id.project_list);
        emptyState = findViewById(R.id.empty_state);
        storageBanner = findViewById(R.id.storage_banner);
        ExtendedFloatingActionButton fab = findViewById(R.id.fab_new);

        toolbar.inflateMenu(R.menu.menu_main);
        toolbar.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.action_new) {
                showNewProjectDialog();
                return true;
            }
            if (id == R.id.action_import) {
                importLauncher.launch(null);
                return true;
            }
            if (id == R.id.action_refresh) {
                refreshProjects();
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
            return false;
        });

        fab.setOnClickListener(v -> showNewProjectDialog());
        projectList.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ProjectListAdapter(new ProjectListAdapter.Listener() {
            @Override
            public void onOpen(ProjectEntry entry) {
                openProject(entry.root);
            }

            @Override
            public void onLongPress(ProjectEntry entry) {
                showProjectOptions(entry);
            }
        });
        projectList.setAdapter(adapter);
        storageBanner.setOnClickListener(v -> requestStorageAccess());
        updateStorageUi();
        refreshProjects();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateStorageUi();
        refreshProjects();
    }

    private void updateStorageUi() {
        boolean granted = hasStorageAccess();
        storageBanner.setVisibility(granted ? View.GONE : View.VISIBLE);
        toolbar.setSubtitle(Prefs.workspace(this).getAbsolutePath());
    }

    private boolean hasStorageAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        }
        return ContextCompat.checkSelfPermission(this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestStorageAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
        } else {
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        }
    }

    private void refreshProjects() {
        File workspace = ((GupiaApp) getApplication()).ensureWorkspace();
        List<ProjectEntry> entries = ProjectScanner.scan(workspace);
        adapter.submit(entries);
        emptyState.setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);
        toolbar.setSubtitle(workspace.getAbsolutePath());
    }

    private void openProject(File root) {
        Intent intent = new Intent(this, EditorActivity.class);
        intent.putExtra(EditorActivity.EXTRA_PROJECT_PATH, root.getAbsolutePath());
        startActivity(intent);
    }

    private void showNewProjectDialog() {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_new_project, null);
        TextInputEditText name = view.findViewById(R.id.input_name);
        TextInputEditText pkg = view.findViewById(R.id.input_package);
        name.setText("MyApp");
        pkg.setText("com.example.myapp");
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.new_project)
                .setView(view)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.create, null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String projectName = name.getText() == null ? ""
                            : name.getText().toString().trim();
                    String packageName = pkg.getText() == null ? ""
                            : pkg.getText().toString().trim();
                    if (TextUtils.isEmpty(projectName)) {
                        name.setError("Required");
                        return;
                    }
                    if (TextUtils.isEmpty(packageName) || !packageName.contains(".")) {
                        pkg.setError("Use a package like com.example.app");
                        return;
                    }
                    ProjectType type = ((android.widget.RadioButton)
                            view.findViewById(R.id.type_eclipse)).isChecked()
                            ? ProjectType.ECLIPSE : ProjectType.GRADLE;
                    dialog.dismiss();
                    createProject(projectName, packageName, type);
                }));
        dialog.show();
    }

    private void createProject(String name, String packageName, ProjectType type) {
        File workspace = ((GupiaApp) getApplication()).ensureWorkspace();
        progressDialog = new MaterialAlertDialogBuilder(this)
                .setMessage("Creating project…")
                .setCancelable(false)
                .create();
        progressDialog.show();
        ((GupiaApp) getApplication()).background().execute(() -> {
            try {
                Project project = ProjectCreator.create(workspace, name, packageName, type);
                runOnUiThread(() -> {
                    dismissProgress();
                    refreshProjects();
                    openProject(project.root);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    dismissProgress();
                    UiUtils.toast(this, e.getMessage());
                });
            }
        });
    }

    private void onImportFolder(Uri uri) {
        if (uri == null) {
            return;
        }
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {
        }
        File workspace = ((GupiaApp) getApplication()).ensureWorkspace();
        String name = FileUtils.sanitizeFileName(SafUtils.displayName(this, uri));
        File destination = new File(workspace, name);
        int suffix = 2;
        while (destination.exists()) {
            destination = new File(workspace, name + "-" + suffix++);
        }
        File target = destination;
        progressDialog = new MaterialAlertDialogBuilder(this)
                .setMessage("Importing…")
                .setCancelable(false)
                .create();
        progressDialog.show();
        ((GupiaApp) getApplication()).background().execute(() -> {
            try {
                SafUtils.copyTree(this, uri, target);
                runOnUiThread(() -> {
                    dismissProgress();
                    refreshProjects();
                    if (ProjectScanner.looksLikeProject(target)) {
                        openProject(target);
                    } else {
                        UiUtils.toast(this, "Imported to " + target.getName());
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    dismissProgress();
                    UiUtils.toast(this, "Import failed: " + e.getMessage());
                });
            }
        });
    }

    private void showProjectOptions(ProjectEntry entry) {
        String[] options = {"Open", "Rename", "Delete"};
        new MaterialAlertDialogBuilder(this)
                .setTitle(entry.name)
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        openProject(entry.root);
                    } else if (which == 1) {
                        renameProject(entry);
                    } else {
                        deleteProject(entry);
                    }
                })
                .show();
    }

    private void renameProject(ProjectEntry entry) {
        EditText input = new EditText(this);
        input.setText(entry.name);
        input.setSingleLine(true);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.rename)
                .setView(input)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.rename, (dialog, which) -> {
                    String name = FileUtils.sanitizeFileName(input.getText().toString());
                    if (name.isEmpty() || name.equals(entry.name)) {
                        return;
                    }
                    File target = new File(entry.root.getParentFile(), name);
                    if (target.exists()) {
                        UiUtils.toast(this, "A project with that name already exists");
                        return;
                    }
                    if (entry.root.renameTo(target)) {
                        refreshProjects();
                    } else {
                        UiUtils.toast(this, "Rename failed");
                    }
                })
                .show();
    }

    private void deleteProject(ProjectEntry entry) {
        UiUtils.confirm(this, "Delete project",
                "Delete " + entry.name + " and all of its files?", () -> {
                    if (FileUtils.deleteRecursive(entry.root)) {
                        refreshProjects();
                    } else {
                        UiUtils.toast(this, "Could not delete the project");
                    }
                });
    }

    private void dismissProgress() {
        if (progressDialog != null && progressDialog.isShowing()) {
            progressDialog.dismiss();
        }
        progressDialog = null;
    }
}
