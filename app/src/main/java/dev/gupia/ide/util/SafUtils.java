package dev.gupia.ide.util;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;

import androidx.documentfile.provider.DocumentFile;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

public final class SafUtils {

    private SafUtils() {
    }

    public static File copyTree(Context context, Uri treeUri, File destination)
            throws IOException {
        DocumentFile root = DocumentFile.fromTreeUri(context, treeUri);
        if (root == null || !root.isDirectory()) {
            throw new IOException("Cannot read the selected folder");
        }
        if (!destination.exists() && !destination.mkdirs()) {
            throw new IOException("Cannot create " + destination);
        }
        copyChildren(context, root, destination);
        return destination;
    }

    private static void copyChildren(Context context, DocumentFile source, File destination)
            throws IOException {
        DocumentFile[] children = source.listFiles();
        for (DocumentFile child : children) {
            String name = child.getName();
            if (name == null || name.equals(".") || name.equals("..")) {
                continue;
            }
            File target = new File(destination, name);
            if (child.isDirectory()) {
                if (!target.exists() && !target.mkdirs()) {
                    throw new IOException("Cannot create " + target);
                }
                copyChildren(context, child, target);
            } else if (child.isFile()) {
                try (InputStream in = context.getContentResolver().openInputStream(child.getUri());
                     OutputStream out = new java.io.FileOutputStream(target)) {
                    if (in == null) {
                        throw new IOException("Cannot read " + name);
                    }
                    FileUtils.copy(in, out);
                }
            }
        }
    }

    public static String displayName(Context context, Uri uri) {
        DocumentFile file = DocumentFile.fromTreeUri(context, uri);
        String name = file == null ? null : file.getName();
        return name == null ? "Imported project" : name;
    }

    public static String fileName(Context context, Uri uri) {
        DocumentFile file = DocumentFile.fromSingleUri(context, uri);
        String name = file == null ? null : file.getName();
        if (name == null) {
            try (Cursor cursor = context.getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    name = cursor.getString(0);
                }
            } catch (Exception ignored) {
            }
        }
        return name == null ? uri.getLastPathSegment() : name;
    }

    /**
     * SAF gives a document id such as "primary:Documents/Projects". Tools such
     * as aapt and dx need a real path, so accept only ids that map to primary
     * external storage.
     */
    public static File treeToFile(Uri uri) {
        try {
            String documentId = DocumentsContract.getTreeDocumentId(uri);
            String[] parts = documentId.split(":", 2);
            if (parts.length == 2 && parts[0].equals("primary")) {
                return new File(Environment.getExternalStorageDirectory(), parts[1]);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static void writeUri(Context context, Uri uri, String text) throws IOException {
        try (OutputStream out = context.getContentResolver().openOutputStream(uri, "wt")) {
            if (out == null) {
                throw new IOException("Cannot write the selected file");
            }
            out.write((text == null ? "" : text).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    public static void copyUri(Context context, Uri uri, File destination) throws IOException {
        File parent = destination.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create " + parent);
        }
        try (InputStream in = context.getContentResolver().openInputStream(uri);
             OutputStream out = new java.io.FileOutputStream(destination)) {
            if (in == null) {
                throw new IOException("Cannot read the selected file");
            }
            FileUtils.copy(in, out);
        }
    }
}
