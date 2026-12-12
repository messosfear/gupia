package dev.gupia.ide.plugin.builtin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dev.gupia.ide.plugin.CompletionItem;
import dev.gupia.ide.plugin.CompletionRequest;
import dev.gupia.ide.plugin.HighlightSink;
import dev.gupia.ide.plugin.LanguageSupport;
import dev.gupia.ide.plugin.TokenStyle;
import dev.gupia.ide.plugin.TokenType;
import dev.gupia.ide.util.FileUtils;

/** Lightweight Kotlin editor support: highlighting, keywords and declarations. */
public final class KotlinLanguageSupport implements LanguageSupport {

    private static final Set<String> KEYWORDS = new HashSet<>(Arrays.asList(
            "as", "break", "class", "continue", "do", "else", "false", "for", "fun",
            "if", "in", "interface", "is", "null", "object", "package", "return",
            "super", "this", "throw", "true", "try", "typealias", "typeof", "val",
            "var", "when", "while", "by", "catch", "constructor", "delegate", "dynamic",
            "field", "file", "finally", "get", "import", "init", "param", "property",
            "receiver", "set", "setparam", "where", "actual", "abstract", "annotation",
            "companion", "const", "crossinline", "data", "enum", "expect", "external",
            "final", "infix", "inline", "inner", "internal", "lateinit", "noinline",
            "open", "operator", "out", "override", "private", "protected", "public",
            "reified", "sealed", "suspend", "tailrec", "vararg", "field", "it"));

    private static final String[] COMMON = {
            "String", "Int", "Long", "Short", "Byte", "Double", "Float", "Boolean",
            "Char", "Unit", "Any", "Nothing", "Array", "List", "MutableList", "Set",
            "MutableSet", "Map", "MutableMap", "Pair", "Triple", "Sequence",
            "println", "print", "listOf", "mutableListOf", "setOf", "mutableSetOf",
            "mapOf", "mutableMapOf", "arrayOf", "emptyList", "emptyMap",
            "Activity", "AppCompatActivity", "Context", "Intent", "Bundle", "View",
            "TextView", "Button", "Toast", "Log", "R", "StringBuilder", "Regex",
            "run", "let", "apply", "also", "takeIf", "takeUnless", "require",
            "check", "error", "TODO", "lazy", "remember", "mutableStateOf"
    };

    private static final Pattern DECLARATION = Pattern.compile(
            "\\b(class|interface|object|fun|val|var)\\s+([A-Za-z_][A-Za-z0-9_]*)");

    private File cachedRoot;
    private long cachedAt;
    private List<CompletionItem> cachedSymbols = Collections.emptyList();

    @Override
    public String id() {
        return "gupia.kotlin";
    }

    @Override
    public String label() {
        return "Kotlin";
    }

    @Override
    public boolean supports(File file) {
        String name = file == null ? "" : file.getName().toLowerCase(Locale.ROOT);
        return name.endsWith(".kt") || name.endsWith(".kts");
    }

    @Override
    public void highlight(String text, HighlightSink sink) {
        if (text == null || text.isEmpty()) {
            return;
        }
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
                int depth = 1;
                int end = i + 2;
                while (end < n && depth > 0) {
                    if (text.startsWith("/*", end)) {
                        depth++;
                        end += 2;
                    } else if (text.startsWith("*/", end)) {
                        depth--;
                        end += 2;
                    } else {
                        end++;
                    }
                }
                sink.span(i, end, TokenType.COMMENT, TokenStyle.ITALIC);
                i = end;
            } else if (text.startsWith("\"\"\"", i)) {
                int end = text.indexOf("\"\"\"", i + 3);
                end = end < 0 ? n : end + 3;
                sink.span(i, end, TokenType.STRING, TokenStyle.NORMAL);
                i = end;
            } else if (c == '"' || c == '\'') {
                int end = scanString(text, i, c);
                sink.span(i, end, TokenType.STRING, TokenStyle.NORMAL);
                i = end;
            } else if (c == '@' && i + 1 < n && isIdentifierStart(text.charAt(i + 1))) {
                int end = i + 1;
                while (end < n && isIdentifierPart(text.charAt(end))) {
                    end++;
                }
                sink.span(i, end, TokenType.ANNOTATION, TokenStyle.NORMAL);
                i = end;
            } else if (Character.isDigit(c)) {
                int end = scanNumber(text, i);
                sink.span(i, end, TokenType.NUMBER, TokenStyle.NORMAL);
                i = end;
            } else if (isIdentifierStart(c)) {
                int end = i + 1;
                while (end < n && isIdentifierPart(text.charAt(end))) {
                    end++;
                }
                String word = text.substring(i, end);
                if (KEYWORDS.contains(word)) {
                    sink.span(i, end, TokenType.KEYWORD, TokenStyle.BOLD);
                } else if (Character.isUpperCase(c)
                        && !word.equals(word.toUpperCase(Locale.ROOT))) {
                    sink.span(i, end, TokenType.TYPE, TokenStyle.NORMAL);
                }
                i = end;
            } else {
                i++;
            }
        }
    }

    private static boolean isIdentifierStart(char c) {
        return Character.isLetter(c) || c == '_';
    }

    private static boolean isIdentifierPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }

    private static int scanString(String text, int start, char quote) {
        int n = text.length();
        int i = start + 1;
        while (i < n) {
            char c = text.charAt(i++);
            if (c == '\\' && i < n) {
                i++;
            } else if (c == quote) {
                break;
            } else if (c == '\n' && quote == '"') {
                break;
            }
        }
        return i;
    }

    private static int scanNumber(String text, int start) {
        int n = text.length();
        int i = start + 1;
        while (i < n) {
            char c = text.charAt(i);
            if (Character.isLetterOrDigit(c) || c == '_' || c == '.') {
                i++;
            } else {
                break;
            }
        }
        return i;
    }

    @Override
    public List<CompletionItem> complete(CompletionRequest request) {
        if (request == null || request.text == null) {
            return Collections.emptyList();
        }
        int cursor = Math.max(0, Math.min(request.cursor, request.text.length()));
        int start = cursor;
        while (start > 0) {
            char c = request.text.charAt(start - 1);
            if (Character.isLetterOrDigit(c) || c == '_' || c == '$') {
                start--;
            } else {
                break;
            }
        }
        String prefix = request.text.substring(start, cursor);
        if (prefix.isEmpty()) {
            return Collections.emptyList();
        }
        String lower = prefix.toLowerCase(Locale.ROOT);
        Map<String, CompletionItem> found = new LinkedHashMap<>();
        for (String keyword : KEYWORDS) {
            if (keyword.startsWith(lower)) {
                found.put(keyword, new CompletionItem(keyword, "Kotlin keyword", "keyword"));
            }
        }
        for (String name : COMMON) {
            if (name.toLowerCase(Locale.ROOT).startsWith(lower)) {
                found.put(name, new CompletionItem(name, "Kotlin / Android", "class"));
            }
        }
        addDeclarations(request.text, lower, found);
        if (request.projectRoot != null) {
            for (CompletionItem item : projectSymbols(request.projectRoot)) {
                if (item.label.toLowerCase(Locale.ROOT).startsWith(lower)) {
                    found.put(item.label, item);
                }
            }
        }
        List<CompletionItem> result = new ArrayList<>(found.values());
        result.sort((a, b) -> {
            boolean aStarts = a.label.toLowerCase(Locale.ROOT).startsWith(lower);
            boolean bStarts = b.label.toLowerCase(Locale.ROOT).startsWith(lower);
            if (aStarts != bStarts) {
                return aStarts ? -1 : 1;
            }
            return a.label.compareToIgnoreCase(b.label);
        });
        return result.size() > 150 ? new ArrayList<>(result.subList(0, 150)) : result;
    }

    private void addDeclarations(String text, String lower, Map<String, CompletionItem> found) {
        Matcher matcher = DECLARATION.matcher(text);
        while (matcher.find()) {
            String kind = matcher.group(1);
            String name = matcher.group(2);
            if (name.toLowerCase(Locale.ROOT).startsWith(lower)) {
                found.put(name, new CompletionItem(name, kind, kind.equals("class")
                        || kind.equals("interface") || kind.equals("object") ? "class" : "method"));
            }
        }
    }

    private List<CompletionItem> projectSymbols(File root) {
        long now = System.currentTimeMillis();
        if (root.equals(cachedRoot) && now - cachedAt < 5000) {
            return cachedSymbols;
        }
        List<CompletionItem> symbols = new ArrayList<>();
        Map<String, CompletionItem> unique = new LinkedHashMap<>();
        for (File file : FileUtils.find(root, ".kt", 2000)) {
            if (file.length() > 1024 * 1024) {
                continue;
            }
            try {
                addDeclarations(FileUtils.readText(file), "", unique);
            } catch (IOException ignored) {
            }
        }
        for (File file : FileUtils.find(root, ".kts", 500)) {
            if (file.length() > 1024 * 1024) {
                continue;
            }
            try {
                addDeclarations(FileUtils.readText(file), "", unique);
            } catch (IOException ignored) {
            }
        }
        symbols.addAll(unique.values());
        cachedRoot = root;
        cachedAt = now;
        cachedSymbols = symbols;
        return symbols;
    }
}
