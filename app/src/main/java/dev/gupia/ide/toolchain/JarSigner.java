package dev.gupia.ide.toolchain;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import dev.gupia.ide.util.Base64Util;
import dev.gupia.ide.util.FileUtils;

/**
 * Writes a v1 (JAR) signature. v1 is still useful for devices below API 24 and
 * for tools that only understand JAR signatures; the v2 signature is added
 * afterwards.
 */
public final class JarSigner {

    private static final String SIGNATURE_NAME = "GUPIA";

    private JarSigner() {
    }

    public static File sign(File inputApk, File outputApk, SigningConfig config,
                            LineConsumer log) throws Exception {
        Map<String, byte[]> sections = new LinkedHashMap<>();
        List<String> names = new ArrayList<>();

        try (ZipFile zip = new ZipFile(inputApk)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory() || isSignatureFile(entry.getName())) {
                    continue;
                }
                names.add(entry.getName());
            }
            names.sort(String::compareTo);
            for (String name : names) {
                ZipEntry entry = zip.getEntry(name);
                byte[] digest;
                try (InputStream in = zip.getInputStream(entry)) {
                    digest = digest(in);
                }
                String section = "Name: " + name + "\r\n"
                        + "SHA-256-Digest: " + Base64Util.encode(digest) + "\r\n\r\n";
                sections.put(name, section.getBytes(StandardCharsets.UTF_8));
            }

            StringBuilder manifest = new StringBuilder();
            manifest.append("Manifest-Version: 1.0\r\n");
            manifest.append("Created-By: Gupia 1.0\r\n");
            manifest.append("\r\n");
            for (byte[] section : sections.values()) {
                manifest.append(new String(section, StandardCharsets.UTF_8));
            }
            byte[] manifestBytes = manifest.toString().getBytes(StandardCharsets.UTF_8);

            StringBuilder sf = new StringBuilder();
            sf.append("Signature-Version: 1.0\r\n");
            sf.append("Created-By: Gupia 1.0\r\n");
            sf.append("SHA-256-Digest-Manifest: ")
                    .append(Base64Util.encode(digest(manifestBytes))).append("\r\n");
            sf.append("\r\n");
            for (byte[] section : sections.values()) {
                sf.append("Name: ").append(sectionName(section)).append("\r\n");
                sf.append("SHA-256-Digest: ")
                        .append(Base64Util.encode(digest(section))).append("\r\n\r\n");
            }
            byte[] sfBytes = sf.toString().getBytes(StandardCharsets.UTF_8);
            byte[] signature = Pkcs7.sign(sfBytes, config.privateKey, config.certificate);

            try (ZipOutputStream out = new ZipOutputStream(new BufferedOutputStream(
                    new FileOutputStream(outputApk)))) {
                addBytes(out, "META-INF/MANIFEST.MF", manifestBytes);
                addBytes(out, "META-INF/" + SIGNATURE_NAME + ".SF", sfBytes);
                addBytes(out, "META-INF/" + SIGNATURE_NAME + ".RSA", signature);

                entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (entry.isDirectory() || isSignatureFile(entry.getName())) {
                        continue;
                    }
                    ZipEntry copy = new ZipEntry(entry.getName());
                    copy.setTime(0);
                    copy.setMethod(entry.getMethod() == ZipEntry.STORED
                            ? ZipEntry.STORED : ZipEntry.DEFLATED);
                    if (copy.getMethod() == ZipEntry.STORED) {
                        copy.setSize(entry.getSize());
                        copy.setCompressedSize(entry.getSize());
                        copy.setCrc(entry.getCrc());
                    }
                    out.putNextEntry(copy);
                    try (InputStream in = zip.getInputStream(entry)) {
                        FileUtils.copy(in, out);
                    }
                    out.closeEntry();
                }
            }
        }
        if (log != null) {
            log.line("v1 signature written (" + sections.size() + " entries)");
        }
        return outputApk;
    }

    private static String sectionName(byte[] section) {
        String text = new String(section, StandardCharsets.UTF_8);
        int start = text.indexOf("Name: ") + 6;
        int end = text.indexOf("\r\n", start);
        return text.substring(start, end);
    }

    private static boolean isSignatureFile(String name) {
        String upper = name.toUpperCase(java.util.Locale.ROOT);
        return upper.equals("META-INF/MANIFEST.MF")
                || (upper.startsWith("META-INF/") && (upper.endsWith(".SF")
                || upper.endsWith(".RSA") || upper.endsWith(".DSA")
                || upper.endsWith(".EC")));
    }

    private static byte[] digest(byte[] data) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(data);
    }

    private static byte[] digest(InputStream in) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[64 * 1024];
        int read;
        while ((read = in.read(buffer)) != -1) {
            digest.update(buffer, 0, read);
        }
        return digest.digest();
    }

    private static void addBytes(ZipOutputStream out, String name, byte[] data)
            throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(0);
        entry.setMethod(ZipEntry.DEFLATED);
        out.putNextEntry(entry);
        out.write(data);
        out.closeEntry();
    }
}
