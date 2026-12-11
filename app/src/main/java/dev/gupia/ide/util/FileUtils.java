package dev.gupia.ide.util;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class FileUtils {

    private FileUtils() {
    }

    public static String readText(File file) throws IOException {
        return new String(readBytes(file), StandardCharsets.UTF_8);
    }

    public static byte[] readBytes(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            return readAll(in);
        }
    }

    public static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(1024, in.available()));
        copy(in, out);
        return out.toByteArray();
    }

    public static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
    }

    public static void writeText(File file, String text) throws IOException {
        writeBytes(file, text.getBytes(StandardCharsets.UTF_8));
    }

    public static void writeBytes(File file, byte[] bytes) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create directory " + parent);
        }
        File temp = new File(file.getParentFile(), "." + file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(bytes);
            out.getFD().sync();
        }
        if (!temp.renameTo(file)) {
            if (!file.delete() || !temp.renameTo(file)) {
                throw new IOException("Cannot replace " + file);
            }
        }
    }

    public static void copyFile(File from, File to) throws IOException {
        File parent = to.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create directory " + parent);
        }
        try (InputStream in = new FileInputStream(from);
             OutputStream out = new FileOutputStream(to)) {
            copy(in, out);
        }
    }

    public static void copyDir(File from, File to) throws IOException {
        if (from.isDirectory()) {
            if (!to.exists() && !to.mkdirs()) {
                throw new IOException("Cannot create directory " + to);
            }
            File[] children = from.listFiles();
            if (children != null) {
                for (File child : children) {
                    copyDir(child, new File(to, child.getName()));
                }
            }
        } else {
            copyFile(from, to);
        }
    }

    public static boolean deleteRecursive(File file) {
        if (file == null || !file.exists()) {
            return true;
        }
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursive(child);
                }
            }
        }
        return file.delete();
    }

    public static List<File> listSorted(File dir) {
        List<File> result = new ArrayList<>();
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) {
            return result;
        }
        Arrays.sort(files, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                if (a.isDirectory() != b.isDirectory()) {
                    return a.isDirectory() ? -1 : 1;
                }
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        result.addAll(Arrays.asList(files));
        return result;
    }

    public static List<File> find(File root, String extension, int max) {
        List<File> result = new ArrayList<>();
        findInto(root, extension, max, result);
        return result;
    }

    private static void findInto(File dir, String extension, int max, List<File> result) {
        if (dir == null || result.size() >= max) {
            return;
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (result.size() >= max) {
                return;
            }
            if (file.isDirectory()) {
                if (!isBuildDir(file)) {
                    findInto(file, extension, max, result);
                }
            } else if (extension == null || file.getName().endsWith(extension)) {
                result.add(file);
            }
        }
    }

    public static boolean isBuildDir(File file) {
        String name = file.getName();
        return name.equals("build") || name.equals(".gupia") || name.equals(".gradle")
                || name.equals("bin") || name.equals(".git") || name.equals("gen");
    }

    public static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    public static String nameWithoutExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? name : name.substring(0, dot);
    }

    public static String relativePath(File root, File file) {
        String rootPath = root.getAbsolutePath();
        String path = file.getAbsolutePath();
        if (path.startsWith(rootPath)) {
            path = path.substring(rootPath.length());
            if (path.startsWith(File.separator)) {
                path = path.substring(1);
            }
        }
        return path.replace(File.separatorChar, '/');
    }

    public static boolean isInside(File root, File file) {
        try {
            String rootPath = root.getCanonicalPath();
            String filePath = file.getCanonicalPath();
            return filePath.equals(rootPath) || filePath.startsWith(rootPath + File.separator);
        } catch (IOException e) {
            return false;
        }
    }

    public static String sanitizeFileName(String input) {
        String cleaned = input.trim().replaceAll("[^A-Za-z0-9._-]", "_");
        return cleaned.isEmpty() ? "untitled" : cleaned;
    }

    public static String humanSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double value = bytes;
        String[] units = {"KB", "MB", "GB"};
        for (String unit : units) {
            value /= 1024.0;
            if (value < 1024.0 || unit.equals("GB")) {
                return String.format(Locale.ROOT, "%.1f %s", value, unit);
            }
        }
        return bytes + " B";
    }

    public static boolean isProbablyText(File file) {
        String ext = extension(file.getName());
        switch (ext) {
            case "java":
            case "xml":
            case "gradle":
            case "properties":
            case "txt":
            case "md":
            case "json":
            case "kt":
            case "kts":
            case "pro":
            case "cfg":
            case "html":
            case "css":
            case "js":
            case "sh":
            case "bat":
            case "smali":
                return true;
            default:
                return false;
        }
    }
}
