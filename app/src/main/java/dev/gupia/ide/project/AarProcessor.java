package dev.gupia.ide.project;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import dev.gupia.ide.util.FileUtils;

/**
 * Unpacks the parts of an AAR that matter for a command-line style build:
 * classes.jar, res, assets, jni, libs and the library manifest.
 */
public final class AarProcessor {

    private AarProcessor() {
    }

    public static void process(File aar, File workDir, Project project,
                               List<File> libraryManifests) throws IOException {
        if (!workDir.exists() && !workDir.mkdirs()) {
            throw new IOException("Cannot create " + workDir);
        }
        try (ZipFile zip = new ZipFile(aar)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory()) {
                    continue;
                }
                if (name.equals("classes.jar")) {
                    File out = new File(workDir, "classes.jar");
                    extract(zip, entry, out);
                    if (!project.dependencyJars.contains(out)) {
                        project.dependencyJars.add(out);
                    }
                } else if (name.startsWith("res/")) {
                    File out = new File(workDir, name);
                    extract(zip, entry, out);
                } else if (name.startsWith("assets/")) {
                    File out = new File(workDir, name);
                    extract(zip, entry, out);
                } else if (name.startsWith("jni/")) {
                    File out = new File(workDir, name);
                    extract(zip, entry, out);
                } else if (name.startsWith("libs/") && name.endsWith(".jar")) {
                    File out = new File(workDir, name);
                    extract(zip, entry, out);
                    if (!project.dependencyJars.contains(out)) {
                        project.dependencyJars.add(out);
                    }
                } else if (name.equals("AndroidManifest.xml")) {
                    File out = new File(workDir, "AndroidManifest.xml");
                    extract(zip, entry, out);
                    libraryManifests.add(out);
                }
            }
        }
        File res = new File(workDir, "res");
        if (res.isDirectory() && !project.dependencyResDirs.contains(res)) {
            project.dependencyResDirs.add(res);
        }
        File assets = new File(workDir, "assets");
        if (assets.isDirectory() && !project.dependencyAssetDirs.contains(assets)) {
            project.dependencyAssetDirs.add(assets);
        }
        File jni = new File(workDir, "jni");
        if (jni.isDirectory() && !project.dependencyJniDirs.contains(jni)) {
            project.dependencyJniDirs.add(jni);
        }
    }

    private static void extract(ZipFile zip, ZipEntry entry, File out) throws IOException {
        File parent = out.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create " + parent);
        }
        try (InputStream in = zip.getInputStream(entry);
             OutputStream stream = new BufferedOutputStream(new FileOutputStream(out))) {
            FileUtils.copy(in, stream);
        }
    }
}
