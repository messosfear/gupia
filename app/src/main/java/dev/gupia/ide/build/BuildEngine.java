package dev.gupia.ide.build;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import dev.gupia.ide.project.BuildVariant;
import dev.gupia.ide.project.DependencyResolver;
import dev.gupia.ide.project.ManifestMerger;
import dev.gupia.ide.project.Project;
import dev.gupia.ide.toolchain.Aapt;
import dev.gupia.ide.toolchain.ApkPackager;
import dev.gupia.ide.toolchain.ApkSigner;
import dev.gupia.ide.toolchain.BuildTools;
import dev.gupia.ide.toolchain.D8Dexer;
import dev.gupia.ide.toolchain.Dexer;
import dev.gupia.ide.toolchain.DxDexer;
import dev.gupia.ide.toolchain.EcjCompiler;
import dev.gupia.ide.toolchain.LineConsumer;
import dev.gupia.ide.toolchain.R8Dexer;
import dev.gupia.ide.toolchain.SigningConfig;
import dev.gupia.ide.toolchain.ToolException;
import dev.gupia.ide.util.FileUtils;

/**
 * End-to-end APK build: resources, Java, dex, package, align, sign. Every step
 * is the same command line tool that a desktop build uses, just executed on the
 * device.
 */
public final class BuildEngine {

    private final BuildTools tools;
    private final SigningConfig signing;
    private final File cacheDir;
    private final boolean proceedOnError;
    private final BuildVariant variant;
    private final boolean shrink;
    private final Dexer dexer;
    private final String ecjFlags;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private volatile Thread worker;

    public BuildEngine(BuildTools tools, SigningConfig signing, File cacheDir) {
        this(tools, signing, cacheDir, false, BuildVariant.DEBUG, false);
    }

    public BuildEngine(BuildTools tools, SigningConfig signing, File cacheDir,
                       boolean proceedOnError) {
        this(tools, signing, cacheDir, proceedOnError, BuildVariant.DEBUG, false);
    }

    public BuildEngine(BuildTools tools, SigningConfig signing, File cacheDir,
                       boolean proceedOnError, BuildVariant variant) {
        this(tools, signing, cacheDir, proceedOnError, variant, false);
    }

    public BuildEngine(BuildTools tools, SigningConfig signing, File cacheDir,
                       boolean proceedOnError, BuildVariant variant, boolean shrink) {
        this(tools, signing, cacheDir, proceedOnError, variant, shrink, Dexer.DX);
    }

    public BuildEngine(BuildTools tools, SigningConfig signing, File cacheDir,
                       boolean proceedOnError, BuildVariant variant, boolean shrink,
                       Dexer dexer) {
        this(tools, signing, cacheDir, proceedOnError, variant, shrink, dexer, "");
    }

    public BuildEngine(BuildTools tools, SigningConfig signing, File cacheDir,
                       boolean proceedOnError, BuildVariant variant, boolean shrink,
                       Dexer dexer, String ecjFlags) {
        this.tools = tools;
        this.signing = signing;
        this.cacheDir = cacheDir;
        this.proceedOnError = proceedOnError;
        this.variant = variant == null ? BuildVariant.DEBUG : variant;
        this.shrink = shrink;
        this.dexer = dexer == null ? Dexer.DX : dexer;
        this.ecjFlags = ecjFlags == null ? "" : ecjFlags;
    }

    public void cancel() {
        cancelled.set(true);
        Thread running = worker;
        if (running != null) {
            running.interrupt();
        }
    }

    public void build(Project project, BuildListener listener) {
        worker = Thread.currentThread();
        Thread.interrupted();
        try {
            File apk = run(project, listener);
            if (listener != null) {
                listener.onSuccess(apk, "Built " + FileUtils.humanSize(apk.length()));
            }
        } catch (BuildCancelledException e) {
            if (listener != null) {
                listener.onFailure(e);
            }
        } catch (Exception e) {
            if (listener != null) {
                if (cancelled.get() || e instanceof InterruptedException) {
                    listener.onFailure(new BuildCancelledException());
                } else {
                    listener.onFailure(e);
                }
            }
        } finally {
            worker = null;
            Thread.interrupted();
        }
    }

    private File run(Project project, BuildListener listener)
            throws Exception {
        LineConsumer logger = listener == null ? line -> { } : listener::onLog;
        List<String> validation = project.validate();
        if (!validation.isEmpty()) {
            throw new ToolException(validation.get(0));
        }
        step(listener, "Preparing", 2);
        log(logger, "Project: " + project.name + " (" + project.type.label + ")");
        log(logger, "Package: " + project.packageName + "  minSdk " + project.minSdk
                + "  targetSdk " + project.targetSdk);
        log(logger, "Variant: " + variant.label
                + (variant.debuggable ? " (debuggable)" : " (not debuggable)"));
        for (String warning : project.loadWarnings) {
            log(logger, "Warning: " + warning);
        }
        for (Project library : project.libraryProjects) {
            log(logger, "Library: " + library.root.getAbsolutePath());
        }
        checkCancelled();

        File buildDir = project.buildDir();
        if (buildDir.exists()) {
            FileUtils.deleteRecursive(buildDir);
        }
        mkdirs(buildDir);
        File genDir = new File(buildDir, "gen");
        File classesDir = new File(buildDir, "classes");
        File dexDir = new File(buildDir, "dex");
        File assetsDir = new File(buildDir, "merged-assets");
        File resourcesAp = new File(buildDir, "resources.ap_");
        mkdirs(genDir, classesDir, dexDir, assetsDir);

        step(listener, "Resolving dependencies", 5);
        DependencyResolver resolver = new DependencyResolver(cacheDir, logger);
        resolver.resolve(project, buildDir);
        checkCancelled();
        if (project.manifest == null || !project.manifest.isFile()) {
            throw new ToolException("AndroidManifest.xml not found");
        }
        File variantManifest = new File(buildDir, "variant/AndroidManifest.xml");
        ManifestMerger.applyDebuggable(project.manifest, variantManifest,
                variant.debuggable);
        project.manifest = variantManifest;

        step(listener, "Merging assets", 10);
        mergeAssets(project, assetsDir, logger);
        checkCancelled();

        step(listener, "Compiling resources", 18);
        log(logger, "aapt: " + project.allResDirs().size() + " resource folders");
        Aapt.packageResources(tools, project, genDir, resourcesAp, assetsDir, logger);
        checkCancelled();

        List<File> sources = collectSources(project, genDir);
        if (sources.isEmpty()) {
            throw new ToolException("No Java source files found");
        }
        int level = Math.min(project.javaLevel, 7);
        if (project.javaLevel > 7) {
            log(logger, "Note: compiling with Java 7 source level. The bundled ECJ "
                    + "and dx do not support Java 8.");
        }
        step(listener, "Compiling Java", 35);
        log(logger, "ecj: " + sources.size() + " source files"
                + (proceedOnError ? " (-proceedOnError)" : "")
                + (ecjFlags.trim().isEmpty() ? "" : " (custom flags: " + ecjFlags + ")"));
        boolean ok = EcjCompiler.compile(tools.ecjClassLoader(), tools.androidJar(project.compileSdk),
                tools.lambdaStubs(), project.allJars(), sources, classesDir, level,
                proceedOnError, ecjFlags, logger);
        if (!ok && !proceedOnError) {
            throw new ToolException("Java compilation failed. See the output above.");
        }
        if (!ok) {
            if (FileUtils.find(classesDir, ".class", 200).isEmpty()) {
                throw new ToolException("Java compilation failed and no class files were produced.");
            }
            log(logger, "Warning: ECJ reported errors. Continuing because "
                    + "-proceedOnError is enabled; the APK may be incomplete.");
        }
        checkCancelled();

        List<File> dexInputs = new ArrayList<>();
        dexInputs.add(classesDir);
        dexInputs.addAll(project.allJars());
        List<File> dexFiles;
        if (shrink && R8Dexer.isSupported()) {
            step(listener, "Shrinking and dexing", 55);
            log(logger, "r8: " + R8Dexer.VERSION + " shrinking "
                    + dexInputs.size() + " input(s)");
            try {
                dexFiles = R8Dexer.dex(tools.r8ClassLoader(),
                        tools.androidJar(project.compileSdk), dexInputs, dexDir,
                        project.minSdk, project.manifest, projectRules(project), logger);
                log(logger, "r8: " + dexFiles.size() + " dex file(s)");
                log(logger, "dexer: r8");
            } catch (ToolException | IOException e) {
                log(logger, "r8: " + e.getMessage());
                log(logger, "r8: falling back to unshrunk dexing");
                dexFiles = dexWithMode(dexer, tools, project, dexInputs, dexDir, logger);
            }
        } else {
            step(listener, "Dexing", 60);
            if (shrink) {
                log(logger, "r8: shrinking requires Android 8.0; dexing without shrinking");
            } else {
                log(logger, "shrink: skipped");
            }
            dexFiles = dexWithMode(dexer, tools, project, dexInputs, dexDir, logger);
        }
        checkCancelled();

        step(listener, "Packaging", 75);
        File unsigned = new File(buildDir, "unsigned.apk");
        ApkPackager.packageApk(project, resourcesAp, dexFiles, unsigned, logger);
        log(logger, "unsigned: " + FileUtils.humanSize(unsigned.length()));
        checkCancelled();

        step(listener, "Signing", 85);
        File signed = new File(buildDir, "signed.apk");
        ApkSigner.sign(unsigned, signed, signing, tools, logger);
        log(logger, "signed: " + FileUtils.humanSize(signed.length()));
        checkCancelled();

        File output = project.apkOutput(variant);
        mkdirs(output.getParentFile());
        FileUtils.copyFile(signed, output);
        step(listener, "Done", 100);
        log(logger, "APK: " + output.getAbsolutePath());
        return output;
    }

    private List<File> dexWithMode(Dexer mode, BuildTools tools, Project project,
                                   List<File> dexInputs, File dexDir,
                                   LineConsumer logger) throws Exception {
        if (mode == Dexer.DX) {
            return dexWithDx(tools, project, dexInputs, dexDir, logger);
        }
        if (!R8Dexer.isSupported()) {
            if (mode == Dexer.D8) {
                log(logger, "d8: requires Android 8.0; falling back to dx");
            }
            return dexWithDx(tools, project, dexInputs, dexDir, logger);
        }
        return dexWithD8Fallback(tools, project, dexInputs, dexDir, logger);
    }

    private List<File> dexWithD8Fallback(BuildTools tools, Project project,
                                         List<File> dexInputs, File dexDir,
                                         LineConsumer logger) throws Exception {
        try {
            List<File> dexFiles = D8Dexer.dex(tools.r8ClassLoader(),
                    tools.androidJar(project.compileSdk), dexInputs, dexDir,
                    project.minSdk, logger);
            log(logger, "d8: " + dexFiles.size() + " dex file(s)");
            log(logger, "dexer: d8");
            return dexFiles;
        } catch (ToolException | IOException e) {
            log(logger, "d8: " + e.getMessage());
            log(logger, "d8: falling back to dx");
        }
        return dexWithDx(tools, project, dexInputs, dexDir, logger);
    }

    private List<File> dexWithDx(BuildTools tools, Project project,
                                 List<File> dexInputs, File dexDir,
                                 LineConsumer logger) throws Exception {
        List<File> dexFiles = DxDexer.dex(tools.dxClassLoader(), dexInputs, dexDir,
                project.minSdk, logger);
        log(logger, "dx: " + dexFiles.size() + " dex file(s)");
        log(logger, "dexer: dx");
        return dexFiles;
    }

    private File projectRules(Project project) {
        File direct = new File(project.root, "proguard-rules.pro");
        if (direct.isFile()) {
            return direct;
        }
        File parent = project.root.getParentFile();
        if (parent != null) {
            File shared = new File(parent, "proguard-rules.pro");
            if (shared.isFile()) {
                return shared;
            }
        }
        return null;
    }

    private List<File> collectSources(Project project, File genDir) {
        Set<File> dirs = new LinkedHashSet<>(project.sourceDirs);
        for (Project library : project.libraryProjects) {
            dirs.addAll(library.sourceDirs);
        }
        List<File> sources = new ArrayList<>();
        for (File dir : dirs) {
            if (dir.isDirectory()) {
                sources.addAll(FileUtils.find(dir, ".java", 20000));
            }
        }
        if (genDir.isDirectory()) {
            sources.addAll(FileUtils.find(genDir, ".java", 2000));
        }
        return sources;
    }

    private void mergeAssets(Project project, File out, LineConsumer log) throws IOException {
        if (out.exists()) {
            FileUtils.deleteRecursive(out);
        }
        mkdirs(out);
        for (File dir : project.allAssetDirs()) {
            if (dir != null && dir.isDirectory()) {
                copyTree(dir, out, log);
            }
        }
    }

    private void copyTree(File from, File to, LineConsumer log) throws IOException {
        File[] children = from.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            File destination = new File(to, child.getName());
            if (child.isDirectory()) {
                if (!destination.exists() && !destination.mkdirs()) {
                    throw new IOException("Cannot create " + destination);
                }
                copyTree(child, destination, log);
            } else if (!destination.exists()) {
                FileUtils.copyFile(child, destination);
            }
        }
    }

    private void checkCancelled() throws BuildCancelledException {
        if (cancelled.get() || Thread.currentThread().isInterrupted()) {
            throw new BuildCancelledException();
        }
    }

    private void step(BuildListener listener, String name, int percent) {
        if (listener != null) {
            listener.onStep(name, percent);
        }
    }

    private void log(LineConsumer logger, String line) {
        if (logger != null) {
            logger.line(line);
        }
    }

    private void mkdirs(File... dirs) throws IOException {
        for (File dir : dirs) {
            if (dir != null && !dir.exists() && !dir.mkdirs()) {
                throw new IOException("Cannot create " + dir);
            }
        }
    }
}
