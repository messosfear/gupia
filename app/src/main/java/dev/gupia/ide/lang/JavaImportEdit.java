package dev.gupia.ide.lang;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Works out where a new import belongs and whether the class is already
 * available without one.
 */
public final class JavaImportEdit {

    private static final Pattern PACKAGE = Pattern.compile(
            "(?m)^\\s*package\\s+([\\w.]+)\\s*;");
    private static final Pattern IMPORT = Pattern.compile(
            "(?m)^\\s*import\\s+(?:static\\s+)?([\\w.*$]+)\\s*;");

    private JavaImportEdit() {
    }

    public static boolean needsImport(String source, String fqn) {
        String name = canonical(fqn);
        if (source == null || name.isEmpty()) {
            return false;
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0) {
            return false;
        }
        String pkg = name.substring(0, dot);
        String simple = name.substring(dot + 1);
        if ("java.lang".equals(pkg) || pkg.equals(packageName(source))) {
            return false;
        }
        Matcher matcher = IMPORT.matcher(source);
        while (matcher.find()) {
            String imported = matcher.group(1);
            if (imported.equals(name) || imported.equals(pkg + ".*")
                    || imported.endsWith("." + simple)) {
                return false;
            }
        }
        return true;
    }

    public static Insertion insertion(String source, String fqn) {
        String statement = "import " + canonical(fqn) + ";";
        String[] lines = source == null ? new String[]{""} : source.split("\n", -1);
        int lastImport = -1;
        int packageLine = -1;
        for (int i = 0; i < lines.length; i++) {
            String trimmed = lines[i].trim();
            if (trimmed.startsWith("package ")) {
                packageLine = i;
            }
            if (trimmed.startsWith("import ")) {
                lastImport = i;
            }
        }
        if (lastImport >= 0) {
            return new Insertion(lastImport, endColumn(lines[lastImport]),
                    "\n" + statement);
        }
        if (packageLine >= 0) {
            return new Insertion(packageLine, endColumn(lines[packageLine]),
                    "\n" + statement);
        }
        return new Insertion(0, 0, statement + "\n");
    }

    public static String canonical(String fqn) {
        return fqn == null ? "" : fqn.replace('$', '.');
    }

    private static String packageName(String source) {
        Matcher matcher = PACKAGE.matcher(source);
        return matcher.find() ? matcher.group(1) : "";
    }

    private static int endColumn(String line) {
        int length = line.length();
        if (length > 0 && line.charAt(length - 1) == '\r') {
            return length - 1;
        }
        return length;
    }

    public static final class Insertion {
        public final int line;
        public final int column;
        public final String text;

        Insertion(int line, int column, String text) {
            this.line = line;
            this.column = column;
            this.text = text;
        }

        public boolean before(int line, int column) {
            return this.line < line || (this.line == line && this.column <= column);
        }

        public int linesAdded() {
            int count = 0;
            for (int i = 0; i < text.length(); i++) {
                if (text.charAt(i) == '\n') {
                    count++;
                }
            }
            return count;
        }
    }
}
