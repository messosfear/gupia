package dev.gupia.ide.build;

import java.io.File;

/** A warning or error extracted from compiler/tool output. */
public final class BuildIssue {

    public enum Severity {
        ERROR,
        WARNING
    }

    public final Severity severity;
    public final String message;
    public final String raw;
    public final String filePath;
    public final int line;
    public final int column;

    public BuildIssue(Severity severity, String message, String raw, String filePath,
                      int line, int column) {
        this.severity = severity == null ? Severity.ERROR : severity;
        this.message = message == null ? "" : message.trim();
        this.raw = raw == null ? "" : raw.trim();
        this.filePath = filePath == null || filePath.trim().isEmpty()
                ? null : filePath.trim();
        this.line = Math.max(0, line);
        this.column = Math.max(0, column);
    }

    public String displayMessage() {
        return message.isEmpty() ? raw : message;
    }

    public String location() {
        if (filePath == null) {
            return "";
        }
        return line > 0 ? filePath + ":" + line : filePath;
    }

    public File resolveFile(File projectRoot) {
        if (filePath == null) {
            return null;
        }
        String path = filePath;
        if (path.startsWith("file://")) {
            path = path.substring("file://".length());
        }
        File file = new File(path);
        if (!file.isAbsolute() && projectRoot != null) {
            file = new File(projectRoot, path);
        }
        return file;
    }
}
