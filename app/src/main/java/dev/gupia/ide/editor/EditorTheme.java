package dev.gupia.ide.editor;

import java.util.LinkedHashMap;
import java.util.Map;

/** A named set of editor colors. Keys are stable names used in exported JSON. */
public final class EditorTheme {

    public static final String BACKGROUND = "background";
    public static final String TEXT = "text";
    public static final String GUTTER_BACKGROUND = "gutter_background";
    public static final String LINE_NUMBER = "line_number";
    public static final String LINE_NUMBER_CURRENT = "line_number_current";
    public static final String LINE_DIVIDER = "line_divider";
    public static final String CURRENT_LINE = "current_line";
    public static final String SELECTION = "selection";
    public static final String KEYWORD = "keyword";
    public static final String COMMENT = "comment";
    public static final String LITERAL = "literal";
    public static final String OPERATOR = "operator";
    public static final String XML_TAG = "xml_tag";
    public static final String XML_ATTRIBUTE = "xml_attribute";
    public static final String ANNOTATION = "annotation";
    public static final String FUNCTION = "function";
    public static final String IDENTIFIER = "identifier";
    public static final String VARIABLE = "variable";
    public static final String COMPLETION_BACKGROUND = "completion_background";
    public static final String COMPLETION_TEXT = "completion_text";
    public static final String COMPLETION_TEXT_SECONDARY = "completion_text_secondary";
    public static final String COMPLETION_CURRENT = "completion_current";

    public static final String[] KEYS = {
            BACKGROUND, TEXT, GUTTER_BACKGROUND, LINE_NUMBER, LINE_NUMBER_CURRENT,
            LINE_DIVIDER, CURRENT_LINE, SELECTION, KEYWORD, COMMENT, LITERAL, OPERATOR,
            XML_TAG, XML_ATTRIBUTE, ANNOTATION, FUNCTION, IDENTIFIER, VARIABLE,
            COMPLETION_BACKGROUND,
            COMPLETION_TEXT, COMPLETION_TEXT_SECONDARY, COMPLETION_CURRENT
    };

    public final String name;
    private final LinkedHashMap<String, Integer> colors;

    public EditorTheme(String name, Map<String, Integer> colors) {
        this.name = name;
        this.colors = new LinkedHashMap<>();
        if (colors != null) {
            this.colors.putAll(colors);
        }
    }

    public int color(String key, int fallback) {
        Integer value = colors.get(key);
        return value == null ? fallback : value;
    }

    public EditorTheme withColor(String key, int color) {
        LinkedHashMap<String, Integer> copy = new LinkedHashMap<>(colors);
        copy.put(key, color);
        return new EditorTheme(name, copy);
    }

    public EditorTheme copy(String newName) {
        return new EditorTheme(newName, colors);
    }

    public Map<String, Integer> colors() {
        return new LinkedHashMap<>(colors);
    }

    public static String label(String key) {
        switch (key) {
            case BACKGROUND: return "Background";
            case TEXT: return "Normal text";
            case GUTTER_BACKGROUND: return "Gutter background";
            case LINE_NUMBER: return "Line numbers";
            case LINE_NUMBER_CURRENT: return "Current line number";
            case LINE_DIVIDER: return "Line divider";
            case CURRENT_LINE: return "Current line highlight";
            case SELECTION: return "Selection";
            case KEYWORD: return "Keyword";
            case COMMENT: return "Comment";
            case LITERAL: return "Literal";
            case OPERATOR: return "Operator";
            case XML_TAG: return "XML tag";
            case XML_ATTRIBUTE: return "XML attribute";
            case ANNOTATION: return "Annotation";
            case FUNCTION: return "Function name";
            case IDENTIFIER: return "Identifier";
            case VARIABLE: return "Variable";
            case COMPLETION_BACKGROUND: return "Completion background";
            case COMPLETION_TEXT: return "Completion text";
            case COMPLETION_TEXT_SECONDARY: return "Completion secondary text";
            case COMPLETION_CURRENT: return "Completion selected item";
            default: return key;
        }
    }
}
