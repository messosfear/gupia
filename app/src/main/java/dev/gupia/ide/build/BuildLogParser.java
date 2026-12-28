package dev.gupia.ide.build;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts compiler and tool diagnostics from line-oriented build output.
 * Handles ECJ's multi-line blocks, aapt/file:line: error messages, and the
 * simpler "Error: ..." / "Warning: ..." formats used by dx, D8 and R8.
 */
public final class BuildLogParser {

    private static final Pattern ECJ = Pattern.compile(
            "^\\s*(?:\\d+\\.\\s*)?(ERROR|WARNING)\\s+in\\s+(.+?)"
                    + "(?:\\s+\\(at line (\\d+)\\))?\\s*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FILE = Pattern.compile(
            "^\\s*(.+?):(\\d+)(?::(\\d+))?\\s*:\\s*(error|warning|fatal error)\\s*:\\s*(.*)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern GENERIC = Pattern.compile(
            "^\\s*(ERROR|WARNING|FAILED)\\s*:\\s*(.*)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SEPARATOR = Pattern.compile("^\\s*-{4,}\\s*$");

    private Pending pending;

    public List<BuildIssue> accept(String line) {
        List<BuildIssue> issues = new ArrayList<>();
        if (line == null) {
            return issues;
        }
        String trimmed = line.trim();
        if (SEPARATOR.matcher(trimmed).matches()) {
            finishPending(issues);
            return issues;
        }

        Matcher ecj = ECJ.matcher(line);
        if (ecj.matches()) {
            finishPending(issues);
            pending = new Pending(severity(ecj.group(1)), ecj.group(2),
                    parseInt(ecj.group(3)), 0);
            pending.append(line);
            return issues;
        }

        Matcher file = FILE.matcher(line);
        if (file.matches()) {
            finishPending(issues);
            issues.add(new BuildIssue(severity(file.group(4)), file.group(5), line,
                    file.group(1), parseInt(file.group(2)), parseInt(file.group(3))));
            return issues;
        }

        Matcher generic = GENERIC.matcher(line);
        if (generic.matches()) {
            finishPending(issues);
            issues.add(new BuildIssue(severity(generic.group(1)), generic.group(2), line,
                    null, 0, 0));
            return issues;
        }

        if (pending != null) {
            pending.append(line);
        }
        return issues;
    }

    public List<BuildIssue> finish() {
        List<BuildIssue> issues = new ArrayList<>();
        finishPending(issues);
        return issues;
    }

    public void reset() {
        pending = null;
    }

    private void finishPending(List<BuildIssue> issues) {
        if (pending != null) {
            issues.add(pending.toIssue());
            pending = null;
        }
    }

    private static BuildIssue.Severity severity(String value) {
        return "WARNING".equalsIgnoreCase(value) ? BuildIssue.Severity.WARNING
                : BuildIssue.Severity.ERROR;
    }

    private static int parseInt(String value) {
        if (value == null || value.isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static final class Pending {
        private final BuildIssue.Severity severity;
        private final String path;
        private final int line;
        private final int column;
        private final StringBuilder raw = new StringBuilder();
        private String message;

        Pending(BuildIssue.Severity severity, String path, int line, int column) {
            this.severity = severity;
            this.path = path;
            this.line = line;
            this.column = column;
        }

        void append(String text) {
            raw.append(text == null ? "" : text).append('\n');
            String trimmed = text == null ? "" : text.trim();
            if (!trimmed.isEmpty() && !trimmed.startsWith("^")
                    && !SEPARATOR.matcher(trimmed).matches()) {
                message = trimmed;
            }
        }

        BuildIssue toIssue() {
            String text = message;
            if (text == null || text.isEmpty()) {
                text = raw.toString().trim();
            }
            return new BuildIssue(severity, text, raw.toString(), path, line, column);
        }
    }
}
