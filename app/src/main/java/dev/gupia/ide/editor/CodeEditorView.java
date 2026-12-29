package dev.gupia.ide.editor;

import android.content.Context;
import android.graphics.Typeface;
import android.util.AttributeSet;

import androidx.core.content.ContextCompat;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

import dev.gupia.ide.GupiaApp;
import dev.gupia.ide.R;
import dev.gupia.ide.lang.JavaLanguageServer;
import dev.gupia.ide.plugin.LanguageSupport;
import dev.gupia.ide.util.FileUtils;
import io.github.rosemoe.sora.event.ContentChangeEvent;
import io.github.rosemoe.sora.event.SelectionChangeEvent;
import io.github.rosemoe.sora.lang.EmptyLanguage;
import io.github.rosemoe.sora.text.CharPosition;
import io.github.rosemoe.sora.text.Content;
import io.github.rosemoe.sora.widget.CodeEditor;
import io.github.rosemoe.sora.widget.EditorSearcher;
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion;
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme;

/**
 * Sora-based editor adapter. The rest of the IDE talks to this class through a
 * small API that is independent of the underlying editor implementation.
 */
public final class CodeEditorView extends CodeEditor {

    public interface Listener {
        void onModifiedChanged(boolean modified);

        void onCursorChanged(int line, int column);

        void onSaveRequested();
    }

    private File file;
    private File projectRoot;
    private JavaLanguageServer languageServer;
    private LanguageSupport pluginLanguage;
    private Listener listener;
    private boolean modified;
    private boolean loading;
    private int fontSizeSp = 14;
    private SyntaxHighlighter.Language language = SyntaxHighlighter.Language.TEXT;
    private String findQuery = "";

    public CodeEditorView(Context context) {
        this(context, null);
    }

    public CodeEditorView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setTypefaceText(Typeface.MONOSPACE);
        setTextSize(fontSizeSp);
        setLineNumberEnabled(true);
        setWordwrap(false);
        setTabWidth(4);
        setHighlightCurrentLine(true);
        setHighlightBracketPair(true);
        setUndoEnabled(true);
        refreshColorScheme();

        subscribeEvent(ContentChangeEvent.class, (event, unsubscribe) -> {
            if (!loading && event.getAction() != ContentChangeEvent.ACTION_SET_NEW_TEXT) {
                setModified(true);
            }
        });
        subscribeEvent(SelectionChangeEvent.class,
                (event, unsubscribe) -> notifyCursor());
    }

    private EditorColorScheme buildColorScheme() {
        EditorTheme theme = EditorThemeStore.active(getContext());
        EditorColorScheme scheme = new EditorColorScheme();
        scheme.setColor(EditorColorScheme.WHOLE_BACKGROUND,
                theme.color(EditorTheme.BACKGROUND, color(R.color.gupia_bg)));
        scheme.setColor(EditorColorScheme.TEXT_NORMAL,
                theme.color(EditorTheme.TEXT, color(R.color.gupia_text)));
        scheme.setColor(EditorColorScheme.LINE_NUMBER_BACKGROUND,
                theme.color(EditorTheme.GUTTER_BACKGROUND, color(R.color.gupia_gutter)));
        scheme.setColor(EditorColorScheme.LINE_NUMBER,
                theme.color(EditorTheme.LINE_NUMBER, color(R.color.gupia_text_dim)));
        scheme.setColor(EditorColorScheme.LINE_NUMBER_CURRENT,
                theme.color(EditorTheme.LINE_NUMBER_CURRENT, color(R.color.gupia_accent)));
        scheme.setColor(EditorColorScheme.LINE_DIVIDER,
                theme.color(EditorTheme.LINE_DIVIDER, color(R.color.gupia_surface_high)));
        scheme.setColor(EditorColorScheme.CURRENT_LINE,
                theme.color(EditorTheme.CURRENT_LINE, color(R.color.gupia_line_highlight)));
        scheme.setColor(EditorColorScheme.SELECTED_TEXT_BACKGROUND,
                theme.color(EditorTheme.SELECTION, color(R.color.gupia_selection)));
        scheme.setColor(EditorColorScheme.KEYWORD,
                theme.color(EditorTheme.KEYWORD, color(R.color.gupia_red)));
        scheme.setColor(EditorColorScheme.COMMENT,
                theme.color(EditorTheme.COMMENT, color(R.color.gupia_text_dim)));
        scheme.setColor(EditorColorScheme.LITERAL,
                theme.color(EditorTheme.LITERAL, color(R.color.gupia_amber)));
        scheme.setColor(EditorColorScheme.OPERATOR,
                theme.color(EditorTheme.OPERATOR, color(R.color.gupia_text)));
        scheme.setColor(EditorColorScheme.HTML_TAG,
                theme.color(EditorTheme.XML_TAG, color(R.color.gupia_red)));
        scheme.setColor(EditorColorScheme.ATTRIBUTE_NAME,
                theme.color(EditorTheme.XML_ATTRIBUTE, color(R.color.gupia_amber)));
        scheme.setColor(EditorColorScheme.ATTRIBUTE_VALUE,
                theme.color(EditorTheme.LITERAL, color(R.color.gupia_amber)));
        scheme.setColor(EditorColorScheme.ANNOTATION,
                theme.color(EditorTheme.ANNOTATION, color(R.color.gupia_purple)));
        scheme.setColor(EditorColorScheme.FUNCTION_NAME,
                theme.color(EditorTheme.FUNCTION, color(R.color.gupia_blue)));
        scheme.setColor(EditorColorScheme.IDENTIFIER_NAME,
                theme.color(EditorTheme.IDENTIFIER, color(R.color.gupia_text)));
        scheme.setColor(EditorColorScheme.IDENTIFIER_VAR,
                theme.color(EditorTheme.VARIABLE, color(R.color.gupia_text)));
        scheme.setColor(EditorColorScheme.COMPLETION_WND_BACKGROUND,
                theme.color(EditorTheme.COMPLETION_BACKGROUND, color(R.color.gupia_surface)));
        scheme.setColor(EditorColorScheme.COMPLETION_WND_TEXT_PRIMARY,
                theme.color(EditorTheme.COMPLETION_TEXT, color(R.color.gupia_text)));
        scheme.setColor(EditorColorScheme.COMPLETION_WND_TEXT_SECONDARY,
                theme.color(EditorTheme.COMPLETION_TEXT_SECONDARY,
                        color(R.color.gupia_text_dim)));
        scheme.setColor(EditorColorScheme.COMPLETION_WND_ITEM_CURRENT,
                theme.color(EditorTheme.COMPLETION_CURRENT, color(R.color.gupia_surface_high)));
        return scheme;
    }

    public void refreshColorScheme() {
        setColorScheme(buildColorScheme());
        setBackgroundColor(EditorThemeStore.active(getContext())
                .color(EditorTheme.BACKGROUND, color(R.color.gupia_bg)));
    }

    private int color(int id) {
        return ContextCompat.getColor(getContext(), id);
    }

    public void setEditorListener(Listener listener) {
        this.listener = listener;
    }

    public void setLanguageServer(JavaLanguageServer server) {
        languageServer = server;
        if (file != null && language == SyntaxHighlighter.Language.JAVA) {
            super.setEditorLanguage(new ProjectJavaLanguage(server, file));
        }
    }

    public void setProjectRoot(File root) {
        projectRoot = root;
        if (file != null) {
            applyLanguage();
        }
    }

    public void setFile(File file) throws IOException {
        this.file = file;
        pluginLanguage = pluginLanguageFor(file);
        language = detectLanguage(file);
        String text = FileUtils.readText(file);
        loading = true;
        try {
            super.setText(text);
        } finally {
            loading = false;
        }
        applyLanguage();
        super.setSelection(0, 0);
        setModified(false);
        notifyCursor();
    }

    public File file() {
        return file;
    }

    public boolean isModified() {
        return modified;
    }

    public void save() throws IOException {
        if (file == null) {
            return;
        }
        FileUtils.writeText(file, getText().toString());
        setModified(false);
        if (languageServer != null) {
            languageServer.indexFile(file);
        }
    }

    public void setModified(boolean value) {
        if (modified != value) {
            modified = value;
            if (listener != null) {
                listener.onModifiedChanged(value);
            }
        }
    }

    public void setFontSize(int sp) {
        fontSizeSp = Math.max(9, Math.min(30, sp));
        setTextSize(fontSizeSp);
    }

    public void setShowLineNumbers(boolean value) {
        setLineNumberEnabled(value);
    }

    public String languageLabel() {
        if (pluginLanguage != null) {
            return pluginLanguage.label();
        }
        switch (language) {
            case JAVA:
                return "Java";
            case XML:
                return "XML";
            case GRADLE:
                return "Gradle";
            case PROPERTIES:
                return "Properties";
            default:
                return "Text";
        }
    }

    public int getCursorLine() {
        return getCursor().getLeftLine() + 1;
    }

    public int getCursorColumn() {
        return getCursor().getLeftColumn() + 1;
    }

    public int length() {
        return getText().length();
    }

    public int getSelectionStart() {
        return getCursor().getLeft();
    }

    public int getSelectionEnd() {
        return getCursor().getRight();
    }

    public void gotoLine(int lineNumber) {
        int line = Math.max(0, Math.min(lineNumber - 1, getLineCount() - 1));
        super.setSelection(line, 0);
        ensurePositionVisible(line, 0);
    }

    public void requestCompletion() {
        getComponent(EditorAutoCompletion.class).requireCompletion();
    }

    public boolean findNext(String query, boolean backwards) {
        if (query == null || query.isEmpty() || getText().length() == 0) {
            return false;
        }
        String text = getText().toString();
        int start = backwards ? Math.max(0, getSelectionStart() - 1) : getSelectionEnd();
        int index = backwards ? text.lastIndexOf(query, start) : text.indexOf(query, start);
        if (index < 0) {
            index = backwards ? text.lastIndexOf(query) : text.indexOf(query);
        }
        if (index < 0) {
            return false;
        }
        findQuery = query;
        selectRange(index, index + query.length());
        highlightFind(query);
        return true;
    }

    public int replaceCurrent(String query, String replacement) {
        if (query == null || query.isEmpty()) {
            return 0;
        }
        String text = getText().toString();
        int start = getSelectionStart();
        int end = getSelectionEnd();
        if (!text.substring(start, end).equals(query) && !findNext(query, false)) {
            return 0;
        }
        start = getSelectionStart();
        end = getSelectionEnd();
        String with = replacement == null ? "" : replacement;
        getText().replace(start, end, with);
        selectRange(start, start + with.length());
        findQuery = query;
        highlightFind(query);
        return 1;
    }

    public int replaceAll(String query, String replacement) {
        if (query == null || query.isEmpty()) {
            return 0;
        }
        String with = replacement == null ? "" : replacement;
        Content content = getText();
        String text = content.toString();
        int count = 0;
        int index = 0;
        while (true) {
            index = text.indexOf(query, index);
            if (index < 0) {
                break;
            }
            content.replace(index, index + query.length(), with);
            text = content.toString();
            index += with.length();
            count++;
        }
        if (count > 0) {
            findQuery = query;
            highlightFind(query);
        }
        return count;
    }

    public void highlightFind(String query) {
        findQuery = query == null ? "" : query;
        try {
            if (findQuery.isEmpty()) {
                getSearcher().stopSearch();
            } else {
                getSearcher().search(findQuery, new EditorSearcher.SearchOptions(false, false));
            }
        } catch (Exception ignored) {
        }
    }

    private void applyLanguage() {
        if (language == SyntaxHighlighter.Language.JAVA) {
            super.setEditorLanguage(new ProjectJavaLanguage(languageServer, file));
        } else if (pluginLanguage != null) {
            super.setEditorLanguage(new TokenLanguage(pluginLanguage, file, projectRoot));
        } else if (language != SyntaxHighlighter.Language.TEXT) {
            super.setEditorLanguage(new TokenLanguage(language));
        } else {
            super.setEditorLanguage(new EmptyLanguage());
        }
    }

    private void selectRange(int start, int end) {
        int length = getText().length();
        int first = Math.max(0, Math.min(start, length));
        int second = Math.max(0, Math.min(end, length));
        CharPosition left = getText().getIndexer().getCharPosition(Math.min(first, second));
        CharPosition right = getText().getIndexer().getCharPosition(Math.max(first, second));
        super.setSelectionRegion(left.line, left.column, right.line, right.column);
    }

    private void notifyCursor() {
        if (listener != null) {
            listener.onCursorChanged(getCursorLine(), getCursorColumn());
        }
    }

    private LanguageSupport pluginLanguageFor(File file) {
        try {
            return ((GupiaApp) getContext().getApplicationContext())
                    .plugins().languageFor(file);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static SyntaxHighlighter.Language detectLanguage(File file) {
        String name = file == null ? "" : file.getName().toLowerCase(Locale.ROOT);
        if (name.endsWith(".java")) {
            return SyntaxHighlighter.Language.JAVA;
        }
        if (name.endsWith(".xml")) {
            return SyntaxHighlighter.Language.XML;
        }
        if (name.endsWith(".gradle") || name.endsWith(".gradle.kts")) {
            return SyntaxHighlighter.Language.GRADLE;
        }
        if (name.endsWith(".properties")) {
            return SyntaxHighlighter.Language.PROPERTIES;
        }
        return SyntaxHighlighter.Language.TEXT;
    }
}
