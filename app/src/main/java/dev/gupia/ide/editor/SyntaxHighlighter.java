package dev.gupia.ide.editor;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import dev.gupia.ide.plugin.TokenStyle;
import dev.gupia.ide.plugin.TokenType;

public final class SyntaxHighlighter {

    public enum Language {
        JAVA, XML, GRADLE, PROPERTIES, TEXT
    }

    public interface TokenSink {
        void span(int start, int end, TokenType type, TokenStyle style);
    }

    private static final Set<String> JAVA_KEYWORDS = new HashSet<>(Arrays.asList(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char",
            "class", "const", "continue", "default", "do", "double", "else", "enum",
            "extends", "final", "finally", "float", "for", "goto", "if", "implements",
            "import", "instanceof", "int", "interface", "long", "native", "new",
            "package", "private", "protected", "public", "return", "short", "static",
            "strictfp", "super", "switch", "synchronized", "this", "throw", "throws",
            "transient", "try", "void", "volatile", "while", "true", "false", "null",
            "var", "record", "sealed", "permits", "yield"));

    private static final Set<String> GRADLE_KEYWORDS = new HashSet<>(Arrays.asList(
            "plugins", "android", "dependencies", "repositories", "buildscript",
            "allprojects", "subprojects", "apply", "implementation", "api", "compile",
            "testImplementation", "androidTestImplementation", "runtimeOnly", "classpath",
            "namespace", "compileSdk", "minSdk", "targetSdk", "versionCode", "versionName",
            "defaultConfig", "buildTypes", "release", "debug", "compileOptions",
            "sourceCompatibility", "targetCompatibility", "sourceSets", "packaging",
            "true", "false", "null"));

    private SyntaxHighlighter() {
    }

    public static void highlight(String text, Language language, TokenSink sink) {
        if (text == null || text.isEmpty()) {
            return;
        }
        switch (language) {
            case JAVA:
                highlightJava(text, sink);
                break;
            case XML:
                highlightXml(text, sink);
                break;
            case GRADLE:
                highlightGradle(text, sink);
                break;
            case PROPERTIES:
                highlightProperties(text, sink);
                break;
            default:
                break;
        }
    }

    private static void highlightJava(String text, TokenSink sink) {
        int n = text.length();
        int i = 0;
        while (i < n) {
            char c = text.charAt(i);
            char next = i + 1 < n ? text.charAt(i + 1) : '\0';
            if (c == '/' && next == '/') {
                int end = text.indexOf('\n', i);
                if (end < 0) {
                    end = n;
                }
                sink.span(i, end, TokenType.COMMENT, TokenStyle.ITALIC);
                i = end;
            } else if (c == '/' && next == '*') {
                int end = text.indexOf("*/", i + 2);
                end = end < 0 ? n : end + 2;
                sink.span(i, end, TokenType.COMMENT, TokenStyle.ITALIC);
                i = end;
            } else if (c == '"' || c == '\'') {
                int end = scanString(text, i, c);
                sink.span(i, end, TokenType.STRING, TokenStyle.NORMAL);
                i = end;
            } else if (c == '@' && i + 1 < n && Character.isJavaIdentifierStart(text.charAt(i + 1))) {
                int end = i + 1;
                while (end < n && Character.isJavaIdentifierPart(text.charAt(end))) {
                    end++;
                }
                sink.span(i, end, TokenType.ANNOTATION, TokenStyle.NORMAL);
                i = end;
            } else if (Character.isDigit(c)) {
                int end = scanNumber(text, i);
                sink.span(i, end, TokenType.NUMBER, TokenStyle.NORMAL);
                i = end;
            } else if (Character.isJavaIdentifierStart(c)) {
                int end = i + 1;
                while (end < n && Character.isJavaIdentifierPart(text.charAt(end))) {
                    end++;
                }
                String word = text.substring(i, end);
                if (JAVA_KEYWORDS.contains(word)) {
                    sink.span(i, end, TokenType.KEYWORD, TokenStyle.BOLD);
                } else if (Character.isUpperCase(c) && !word.equals(word.toUpperCase(Locale.ROOT))) {
                    sink.span(i, end, TokenType.TYPE, TokenStyle.NORMAL);
                }
                i = end;
            } else {
                i++;
            }
        }
    }

    private static void highlightGradle(String text, TokenSink sink) {
        int n = text.length();
        int i = 0;
        while (i < n) {
            char c = text.charAt(i);
            char next = i + 1 < n ? text.charAt(i + 1) : '\0';
            if (c == '/' && next == '/') {
                int end = text.indexOf('\n', i);
                end = end < 0 ? n : end;
                sink.span(i, end, TokenType.COMMENT, TokenStyle.ITALIC);
                i = end;
            } else if (c == '/' && next == '*') {
                int end = text.indexOf("*/", i + 2);
                end = end < 0 ? n : end + 2;
                sink.span(i, end, TokenType.COMMENT, TokenStyle.ITALIC);
                i = end;
            } else if (c == '"' || c == '\'') {
                int end = scanString(text, i, c);
                sink.span(i, end, TokenType.STRING, TokenStyle.NORMAL);
                i = end;
            } else if (Character.isDigit(c)) {
                int end = scanNumber(text, i);
                sink.span(i, end, TokenType.NUMBER, TokenStyle.NORMAL);
                i = end;
            } else if (Character.isJavaIdentifierStart(c)) {
                int end = i + 1;
                while (end < n && Character.isJavaIdentifierPart(text.charAt(end))) {
                    end++;
                }
                String word = text.substring(i, end);
                if (GRADLE_KEYWORDS.contains(word)) {
                    sink.span(i, end, TokenType.KEYWORD, TokenStyle.BOLD);
                }
                i = end;
            } else {
                i++;
            }
        }
    }

    private static void highlightXml(String text, TokenSink sink) {
        int n = text.length();
        int i = 0;
        while (i < n) {
            char c = text.charAt(i);
            if (c == '<') {
                if (text.startsWith("<!--", i)) {
                    int end = text.indexOf("-->", i + 4);
                    end = end < 0 ? n : end + 3;
                    sink.span(i, end, TokenType.COMMENT, TokenStyle.ITALIC);
                    i = end;
                } else if (text.startsWith("<![CDATA[", i)) {
                    int end = text.indexOf("]]>", i + 9);
                    end = end < 0 ? n : end + 3;
                    sink.span(i, end, TokenType.STRING, TokenStyle.NORMAL);
                    i = end;
                } else {
                    int end = text.indexOf('>', i);
                    if (end < 0) {
                        end = n - 1;
                    }
                    highlightTag(text, i, end + 1, sink);
                    i = end + 1;
                }
            } else {
                i++;
            }
        }
    }

    private static void highlightTag(String text, int start, int end, TokenSink sink) {
        int i = start;
        sink.span(i, Math.min(i + 1, end), TokenType.TAG, TokenStyle.BOLD);
        i++;
        if (i < end && text.charAt(i) == '/') {
            sink.span(i, i + 1, TokenType.TAG, TokenStyle.BOLD);
            i++;
        }
        if (i < end && text.charAt(i) == '?') {
            i++;
        }
        int nameStart = i;
        while (i < end && (Character.isLetterOrDigit(text.charAt(i)) || text.charAt(i) == '_'
                || text.charAt(i) == ':' || text.charAt(i) == '-' || text.charAt(i) == '.')) {
            i++;
        }
        if (i > nameStart) {
            sink.span(nameStart, i, TokenType.TAG, TokenStyle.BOLD);
        }
        while (i < end) {
            char c = text.charAt(i);
            if (c == '"' || c == '\'') {
                int stringEnd = scanString(text, i, c);
                stringEnd = Math.min(stringEnd, end);
                sink.span(i, stringEnd, TokenType.STRING, TokenStyle.NORMAL);
                i = stringEnd;
            } else if (Character.isLetter(c) || c == '_' || c == ':') {
                int attrStart = i;
                while (i < end && (Character.isLetterOrDigit(text.charAt(i))
                        || text.charAt(i) == '_' || text.charAt(i) == ':' || text.charAt(i) == '-')) {
                    i++;
                }
                sink.span(attrStart, i, TokenType.ATTRIBUTE, TokenStyle.NORMAL);
            } else {
                i++;
            }
        }
    }

    private static void highlightProperties(String text, TokenSink sink) {
        int start = 0;
        while (start < text.length()) {
            int end = text.indexOf('\n', start);
            if (end < 0) {
                end = text.length();
            }
            int i = start;
            while (i < end && Character.isWhitespace(text.charAt(i))) {
                i++;
            }
            if (i < end && (text.charAt(i) == '#' || text.charAt(i) == '!')) {
                sink.span(i, end, TokenType.COMMENT, TokenStyle.ITALIC);
            } else {
                int split = i;
                while (split < end && text.charAt(split) != '=' && text.charAt(split) != ':') {
                    split++;
                }
                if (split > i) {
                    sink.span(i, split, TokenType.KEY, TokenStyle.NORMAL);
                }
                if (split < end) {
                    sink.span(split, Math.min(split + 1, end), TokenType.TAG, TokenStyle.NORMAL);
                }
            }
            start = end + 1;
        }
    }

    private static int scanString(String text, int start, char quote) {
        int i = start + 1;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\\') {
                i += 2;
                continue;
            }
            i++;
            if (c == quote) {
                break;
            }
        }
        return Math.min(i, text.length());
    }

    private static int scanNumber(String text, int start) {
        int i = start;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (Character.isLetterOrDigit(c) || c == '.' || c == '_') {
                i++;
            } else {
                break;
            }
        }
        return i;
    }
}
