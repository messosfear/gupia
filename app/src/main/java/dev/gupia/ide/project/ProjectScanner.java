package dev.gupia.ide.project;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class ProjectScanner {

    private ProjectScanner() {
    }

    public static List<ProjectEntry> scan(File workspace) {
        List<ProjectEntry> result = new ArrayList<>();
        File[] children = workspace == null ? null : workspace.listFiles();
        if (children == null) {
            return result;
        }
        for (File child : children) {
            if (!child.isDirectory() || child.getName().startsWith(".")) {
                continue;
            }
            if (!looksLikeProject(child)) {
                continue;
            }
            result.add(new ProjectEntry(child, child.getName(), ProjectLoader.detect(child),
                    lastModified(child)));
        }
        result.sort(Comparator.comparingLong((ProjectEntry entry) -> entry.modified).reversed());
        return result;
    }

    public static boolean looksLikeProject(File dir) {
        return new File(dir, "AndroidManifest.xml").isFile()
                || new File(dir, "src/main/AndroidManifest.xml").isFile()
                || new File(dir, "build.gradle").isFile()
                || new File(dir, "build.gradle.kts").isFile()
                || new File(dir, "settings.gradle").isFile();
    }

    private static long lastModified(File root) {
        long best = root.lastModified();
        File manifest = new File(root, "AndroidManifest.xml");
        if (!manifest.isFile()) {
            manifest = new File(root, "src/main/AndroidManifest.xml");
        }
        if (manifest.isFile()) {
            best = Math.max(best, manifest.lastModified());
        }
        File build = new File(root, "build.gradle");
        if (build.isFile()) {
            best = Math.max(best, build.lastModified());
        }
        return best;
    }
}
