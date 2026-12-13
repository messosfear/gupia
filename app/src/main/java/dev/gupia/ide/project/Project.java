package dev.gupia.ide.project;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import dev.gupia.ide.util.FileUtils;

public final class Project {

    public File root;
    public ProjectType type = ProjectType.GRADLE;
    public String name;
    public File manifest;
    public String packageName;
    public String namespace;
    public String applicationId;
    public int compileSdk = 35;
    public int minSdk = 24;
    public int targetSdk = 35;
    public int versionCode = 1;
    public String versionName = "1.0";
    public int javaLevel = 7;
    public boolean hasKotlin;

    public final List<File> sourceDirs = new ArrayList<>();
    public final List<File> resDirs = new ArrayList<>();
    public final List<File> assetDirs = new ArrayList<>();
    public final List<File> jniLibDirs = new ArrayList<>();
    public final List<File> libJars = new ArrayList<>();
    public final List<File> localAars = new ArrayList<>();
    public final List<File> dependencyResDirs = new ArrayList<>();
    public final List<File> dependencyAssetDirs = new ArrayList<>();
    public final List<File> dependencyJniDirs = new ArrayList<>();
    public final List<File> dependencyJars = new ArrayList<>();
    public final List<Project> libraryProjects = new ArrayList<>();
    public final List<File> libraryManifests = new ArrayList<>();
    public final Set<String> extraRPackages = new LinkedHashSet<>();
    public final List<Dependency> dependencies = new ArrayList<>();
    public final List<String> loadWarnings = new ArrayList<>();

    public File buildDir() {
        return new File(root, ".gupia/build");
    }

    public File apkOutput() {
        return apkOutput(BuildVariant.DEBUG);
    }

    public File apkOutput(BuildVariant variant) {
        return new File(root, ".gupia/output/" + apkFileName(variant));
    }

    public String apkFileName() {
        return apkFileName(BuildVariant.DEBUG);
    }

    public String apkFileName(BuildVariant variant) {
        return FileUtils.sanitizeFileName(name) + variant.apkSuffix();
    }

    public List<File> allSourceDirs() {
        List<File> result = new ArrayList<>(sourceDirs);
        return result;
    }

    public List<File> allResDirs() {
        List<File> result = new ArrayList<>(resDirs);
        result.addAll(dependencyResDirs);
        return result;
    }

    public List<File> allAssetDirs() {
        List<File> result = new ArrayList<>(assetDirs);
        result.addAll(dependencyAssetDirs);
        return result;
    }

    public List<File> allJniLibDirs() {
        List<File> result = new ArrayList<>(jniLibDirs);
        result.addAll(dependencyJniDirs);
        return result;
    }

    public List<File> allJars() {
        List<File> result = new ArrayList<>(libJars);
        result.addAll(dependencyJars);
        return result;
    }

    public List<String> validate() {
        List<String> errors = new ArrayList<>();
        if (root == null || !root.isDirectory()) {
            errors.add("Project folder does not exist");
            return errors;
        }
        if (manifest == null || !manifest.isFile()) {
            errors.add("AndroidManifest.xml not found");
        }
        if (sourceDirs.isEmpty()) {
            errors.add("No Java source folder found");
        }
        boolean hasSource = false;
        for (File dir : sourceDirs) {
            if (dir.isDirectory()) {
                hasSource = true;
                break;
            }
        }
        if (!hasSource) {
            errors.add("Source folders do not exist");
        }
        return errors;
    }

    public String javaLevelLabel() {
        return javaLevel == 8 ? "Java 8" : "Java 7";
    }
}
