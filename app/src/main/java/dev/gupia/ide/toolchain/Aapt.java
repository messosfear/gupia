package dev.gupia.ide.toolchain;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import dev.gupia.ide.project.Project;

/**
 * Thin wrapper around the bundled aapt binary. aapt compiles resources and
 * generates R.java, which is the same first half of the normal Android build.
 */
public final class Aapt {

    private Aapt() {
    }

    public static File packageResources(BuildTools tools, Project project, File genDir,
                                        File outputAp, File mergedAssets,
                                        LineConsumer log) throws IOException, ToolException {
        File aapt = tools.aapt();
        File androidJar = tools.androidJar(project.compileSdk);
        if (!genDir.exists() && !genDir.mkdirs()) {
            throw new IOException("Cannot create " + genDir);
        }
        File parent = outputAp.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create " + parent);
        }

        List<String> args = new ArrayList<>();
        args.add("package");
        args.add("-f");
        args.add("-m");
        args.add("-J");
        args.add(genDir.getAbsolutePath());
        args.add("-M");
        args.add(project.manifest.getAbsolutePath());
        List<File> resDirs = project.allResDirs();
        if (resDirs.isEmpty()) {
            File empty = new File(project.buildDir(), "empty-res");
            if (!empty.exists() && !empty.mkdirs()) {
                throw new IOException("Cannot create " + empty);
            }
            resDirs = new ArrayList<>();
            resDirs.add(empty);
        }
        for (File dir : resDirs) {
            if (dir.isDirectory()) {
                args.add("-S");
                args.add(dir.getAbsolutePath());
            }
        }
        args.add("-I");
        args.add(androidJar.getAbsolutePath());
        args.add("-F");
        args.add(outputAp.getAbsolutePath());
        args.add("--min-sdk-version");
        args.add(String.valueOf(project.minSdk));
        args.add("--target-sdk-version");
        args.add(String.valueOf(project.targetSdk));
        args.add("--version-code");
        args.add(String.valueOf(project.versionCode));
        args.add("--version-name");
        args.add(project.versionName);
        if (project.namespace != null && !project.namespace.equals(project.packageName)) {
            args.add("--custom-package");
            args.add(project.namespace);
        }
        if (!project.extraRPackages.isEmpty()) {
            StringBuilder extra = new StringBuilder();
            for (String pkg : project.extraRPackages) {
                if (extra.length() > 0) {
                    extra.append(':');
                }
                extra.append(pkg);
            }
            args.add("--extra-packages");
            args.add(extra.toString());
        }
        if (resDirs.size() > 1 || !project.extraRPackages.isEmpty()) {
            args.add("--auto-add-overlay");
        }
        if (mergedAssets != null && mergedAssets.isDirectory()) {
            args.add("-A");
            args.add(mergedAssets.getAbsolutePath());
        }

        int exit = NativeTool.run(aapt, args, project.buildDir(), tools.nativeLibraryDir(),
                log, 10 * 60 * 1000L);
        if (exit != 0) {
            throw new ToolException("aapt failed with exit code " + exit);
        }
        if (!outputAp.isFile()) {
            throw new ToolException("aapt did not produce resources");
        }
        return outputAp;
    }
}
