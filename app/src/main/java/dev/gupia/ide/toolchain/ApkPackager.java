package dev.gupia.ide.toolchain;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import dev.gupia.ide.project.Project;
import dev.gupia.ide.util.FileUtils;

/**
 * Assembles the final unsigned APK: aapt's resource archive, dex files, and
 * any native libraries from the project.
 */
public final class ApkPackager {

    private ApkPackager() {
    }

    public static File packageApk(Project project, File resourcesAp, List<File> dexFiles,
                                  File outputAp, LineConsumer log) throws IOException {
        File parent = outputAp.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create " + parent);
        }
        Set<String> written = new HashSet<>();
        try (ZipFile resources = new ZipFile(resourcesAp);
             ZipOutputStream out = new ZipOutputStream(new BufferedOutputStream(
                     new FileOutputStream(outputAp)))) {
            Enumeration<? extends ZipEntry> entries = resources.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName();
                if (name.startsWith("META-INF/") && (name.endsWith(".RSA")
                        || name.endsWith(".DSA") || name.endsWith(".EC")
                        || name.endsWith(".SF") || name.equals("META-INF/MANIFEST.MF"))) {
                    continue;
                }
                ZipEntry copy = new ZipEntry(name);
                copy.setTime(0);
                boolean store = entry.getMethod() == ZipEntry.STORED
                        || "resources.arsc".equals(name);
                copy.setMethod(store ? ZipEntry.STORED : ZipEntry.DEFLATED);
                if (store) {
                    copy.setSize(entry.getSize());
                    copy.setCompressedSize(entry.getSize());
                    copy.setCrc(entry.getCrc());
                }
                out.putNextEntry(copy);
                try (InputStream in = resources.getInputStream(entry)) {
                    FileUtils.copy(in, out);
                }
                out.closeEntry();
                written.add(name);
            }

            for (int i = 0; i < dexFiles.size(); i++) {
                File dex = dexFiles.get(i);
                String name = i == 0 ? "classes.dex" : "classes" + (i + 1) + ".dex";
                addFile(out, dex, name, ZipEntry.DEFLATED, written);
            }

            for (File dir : project.allJniLibDirs()) {
                addNativeDir(out, dir, written, log);
            }
        }
        return outputAp;
    }

    private static void addNativeDir(ZipOutputStream out, File dir, Set<String> written,
                                     LineConsumer log) throws IOException {
        if (dir == null || !dir.isDirectory()) {
            return;
        }
        File[] abis = dir.listFiles();
        if (abis == null) {
            return;
        }
        for (File abi : abis) {
            if (!abi.isDirectory()) {
                continue;
            }
            File[] libs = abi.listFiles();
            if (libs == null) {
                continue;
            }
            for (File lib : libs) {
                if (!lib.isFile() || !lib.getName().endsWith(".so")) {
                    continue;
                }
                String name = "lib/" + abi.getName() + "/" + lib.getName();
                addFile(out, lib, name, ZipEntry.STORED, written);
            }
        }
        // Also accept a flat libs/<abi> layout where the directory itself is the ABI.
        String name = dir.getName();
        if (name.startsWith("arm") || name.equals("x86") || name.equals("x86_64")
                || name.equals("mips")) {
            File[] libs = dir.listFiles();
            if (libs != null) {
                for (File lib : libs) {
                    if (lib.isFile() && lib.getName().endsWith(".so")) {
                        addFile(out, lib, "lib/" + name + "/" + lib.getName(),
                                ZipEntry.STORED, written);
                    }
                }
            }
        }
    }

    private static void addFile(ZipOutputStream out, File file, String name, int method,
                                Set<String> written) throws IOException {
        if (written.contains(name)) {
            return;
        }
        byte[] bytes = FileUtils.readBytes(file);
        CRC32 crc = new CRC32();
        crc.update(bytes);
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(0);
        entry.setMethod(method);
        if (method == ZipEntry.STORED) {
            entry.setSize(bytes.length);
            entry.setCompressedSize(bytes.length);
            entry.setCrc(crc.getValue());
        }
        out.putNextEntry(entry);
        out.write(bytes);
        out.closeEntry();
        written.add(name);
    }
}
