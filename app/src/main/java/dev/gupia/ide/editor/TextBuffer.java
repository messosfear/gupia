package dev.gupia.ide.editor;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;

/**
 * A gap buffer for editor text. Unlike SpannableStringBuilder or a full String
 * snapshot, edits only move the characters around the gap, and saving streams
 * the two live segments straight to disk.
 */
final class TextBuffer {

    private static final int MAX_CHARS = (int) Math.min(32L * 1024 * 1024,
            Math.max(1024L * 1024L, Runtime.getRuntime().maxMemory() / 6));

    private char[] data;
    private int gapStart;
    private int gapEnd;
    private int length;

    private TextBuffer(char[] data, int length) {
        this.data = data;
        this.length = length;
        this.gapStart = length;
        this.gapEnd = data.length;
    }

    static TextBuffer empty() {
        return new TextBuffer(new char[4096], 0);
    }

    static TextBuffer load(File file) throws IOException {
        if (file == null || !file.isFile()) {
            throw new IOException("File not found");
        }
        if (file.length() > MAX_CHARS) {
            throw new IOException("File is too large to edit safely ("
                    + file.length() + " bytes, limit " + MAX_CHARS + ")");
        }
        int initial = (int) Math.min(MAX_CHARS,
                Math.max(4096L, file.length() + 1L));
        char[] data = new char[initial];
        int used = 0;
        try (Reader reader = new InputStreamReader(new FileInputStream(file),
                StandardCharsets.UTF_8)) {
            while (true) {
                if (used == data.length) {
                    if (data.length >= MAX_CHARS) {
                        throw new IOException("File is too large to edit safely");
                    }
                    int next = (int) Math.min(MAX_CHARS,
                            Math.max(data.length + 1024L, data.length * 2L));
                    char[] bigger = new char[next];
                    System.arraycopy(data, 0, bigger, 0, used);
                    data = bigger;
                }
                int read = reader.read(data, used, data.length - used);
                if (read < 0) {
                    break;
                }
                used += read;
            }
        }
        return new TextBuffer(data, used);
    }

    int length() {
        return length;
    }

    char charAt(int offset) {
        if (offset < 0 || offset >= length) {
            throw new IndexOutOfBoundsException("offset " + offset);
        }
        return offset < gapStart ? data[offset] : data[offset + gapEnd - gapStart];
    }

    String substring(int start, int end) {
        int from = Math.max(0, Math.min(start, length));
        int to = Math.max(from, Math.min(end, length));
        StringBuilder out = new StringBuilder(to - from);
        for (int i = from; i < to; i++) {
            out.append(charAt(i));
        }
        return out.toString();
    }

    void insert(int offset, CharSequence text) {
        if (text == null || text.length() == 0) {
            return;
        }
        int at = Math.max(0, Math.min(offset, length));
        int count = text.length();
        ensureGap(count);
        moveGap(at);
        for (int i = 0; i < count; i++) {
            data[gapStart++] = text.charAt(i);
        }
        length += count;
    }

    void delete(int start, int end) {
        int from = Math.max(0, Math.min(start, length));
        int to = Math.max(from, Math.min(end, length));
        if (from == to) {
            return;
        }
        moveGap(from);
        gapEnd += to - from;
        length -= to - from;
    }

    void replace(int start, int end, CharSequence text) {
        int from = Math.max(0, Math.min(start, length));
        int to = Math.max(from, Math.min(end, length));
        delete(from, to);
        insert(from, text);
    }

    int indexOf(String query, int from) {
        if (query == null || query.isEmpty()) {
            return Math.max(0, Math.min(from, length));
        }
        int start = Math.max(0, Math.min(from, length));
        int last = length - query.length();
        for (int i = start; i <= last; i++) {
            if (matches(query, i)) {
                return i;
            }
        }
        return -1;
    }

    int lastIndexOf(String query, int from) {
        if (query == null || query.isEmpty()) {
            return Math.max(0, Math.min(from, length));
        }
        int start = Math.min(from, length - query.length());
        for (int i = start; i >= 0; i--) {
            if (matches(query, i)) {
                return i;
            }
        }
        return -1;
    }

    private boolean matches(String query, int offset) {
        for (int i = 0; i < query.length(); i++) {
            if (charAt(offset + i) != query.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    void writeTo(File file) throws IOException {
        File parent = file.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create " + parent);
        }
        File temp = new File(parent, "." + file.getName() + ".gupia");
        try (Writer writer = new BufferedWriter(new OutputStreamWriter(
                new FileOutputStream(temp), StandardCharsets.UTF_8))) {
            writer.write(data, 0, gapStart);
            int tail = length - gapStart;
            if (tail > 0) {
                writer.write(data, gapEnd, tail);
            }
        }
        if (!temp.renameTo(file)) {
            if (!file.delete() || !temp.renameTo(file)) {
                throw new IOException("Cannot replace " + file);
            }
        }
    }

    private void ensureGap(int needed) {
        if (gapEnd - gapStart >= needed) {
            return;
        }
        long wanted = Math.max((long) length + needed + 1024L,
                (long) data.length * 2L);
        if (wanted > MAX_CHARS) {
            wanted = MAX_CHARS;
        }
        if (wanted < (long) length + needed) {
            throw new IllegalStateException("Text buffer limit exceeded");
        }
        char[] bigger = new char[(int) wanted];
        System.arraycopy(data, 0, bigger, 0, gapStart);
        int tail = length - gapStart;
        if (tail > 0) {
            System.arraycopy(data, gapEnd, bigger, bigger.length - tail, tail);
        }
        gapEnd = bigger.length - tail;
        data = bigger;
    }

    private void moveGap(int offset) {
        if (offset < gapStart) {
            int move = gapStart - offset;
            System.arraycopy(data, offset, data, gapEnd - move, move);
            gapStart -= move;
            gapEnd -= move;
        } else if (offset > gapStart) {
            int move = offset - gapStart;
            System.arraycopy(data, gapEnd, data, gapStart, move);
            gapStart += move;
            gapEnd += move;
        }
    }
}
