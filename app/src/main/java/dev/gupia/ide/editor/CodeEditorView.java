package dev.gupia.ide.editor;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.ActionMode;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.Scroller;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

import dev.gupia.ide.GupiaApp;
import dev.gupia.ide.R;
import dev.gupia.ide.lang.JavaCompletion;
import dev.gupia.ide.lang.JavaLanguageServer;
import dev.gupia.ide.plugin.CompletionItem;
import dev.gupia.ide.plugin.CompletionRequest;
import dev.gupia.ide.plugin.LanguageSupport;
import dev.gupia.ide.plugin.TokenStyle;
import dev.gupia.ide.plugin.TokenType;

/**
 * A custom text editor. Text is held in a gap buffer and only visible lines are
 * converted to strings, so large files do not need a full Spannable or a
 * full-text undo snapshot for every keystroke.
 */
public final class CodeEditorView extends View {

    public interface Listener {
        void onModifiedChanged(boolean modified);

        void onCursorChanged(int line, int column);

        void onSaveRequested();
    }

    private static final int UNDO_LIMIT_CHARS = 2 * 1024 * 1024;
    private static final int UNDO_LIMIT_EDITS = 200;
    private static final int HIGHLIGHT_LINE_LIMIT = 5000;
    private static final int COMPLETION_WINDOW = 120000;
    private static final int ACTION_CUT = 1;
    private static final int ACTION_COPY = 2;
    private static final int ACTION_PASTE = 3;
    private static final int ACTION_SELECT_ALL = 4;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint measurePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gutterPaint = new Paint();
    private final Paint dividerPaint = new Paint();
    private final Paint gutterTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint();
    private final Paint selectionPaint = new Paint();
    private final Paint findPaint = new Paint();
    private final Paint cursorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final SyntaxHighlighter.Colors colors = new SyntaxHighlighter.Colors();
    private final Deque<Edit> undoStack = new ArrayDeque<>();
    private final Deque<Edit> redoStack = new ArrayDeque<>();
    private final Scroller scroller;
    private final GestureDetector gestureDetector;

    private TextBuffer buffer = TextBuffer.empty();
    private File file;
    private SyntaxHighlighter.Language language = SyntaxHighlighter.Language.TEXT;
    private JavaLanguageServer languageServer;
    private LanguageSupport pluginLanguage;
    private File projectRoot;
    private Listener listener;
    private boolean modified;
    private boolean showLineNumbers = true;
    private int fontSizeSp = 14;
    private int lineHeight;
    private float charWidth;
    private int[] lineStarts = new int[64];
    private int lineCount = 1;
    private int maxLineChars;
    private int offsetX;
    private int offsetY;
    private int selectionAnchor;
    private int cursor;
    private boolean selecting;
    private String findQuery = "";
    private int undoChars;

    private int composingStart = -1;
    private int composingEnd = -1;
    private int composingBaseStart;
    private int composingBaseEnd;
    private String composingBaseRemoved = "";

    private boolean cursorVisible = true;
    private ActionMode selectionActionMode;
    private PopupWindow completionPopup;
    private ListView completionList;
    private int completionStart;

    private final Runnable completionRunnable = this::showCompletions;
    private final Runnable blinkRunnable = new Runnable() {
        @Override
        public void run() {
            cursorVisible = !cursorVisible;
            invalidate();
            handler.postDelayed(this, 520);
        }
    };

    public CodeEditorView(Context context) {
        this(context, null);
    }

    public CodeEditorView(Context context, AttributeSet attrs) {
        super(context, attrs);
        scroller = new Scroller(context);
        gestureDetector = new GestureDetector(context, new GestureListener());
        init();
    }

    private void init() {
        setFocusable(true);
        setFocusableInTouchMode(true);
        setClickable(true);
        setLongClickable(true);
        setBackgroundColor(color(R.color.gupia_bg));
        setPadding(0, dp(8), dp(8), dp(8));

        textPaint.setTypeface(Typeface.MONOSPACE);
        measurePaint.setTypeface(Typeface.MONOSPACE);
        gutterTextPaint.setTypeface(Typeface.MONOSPACE);
        gutterTextPaint.setTextAlign(Paint.Align.RIGHT);
        gutterPaint.setColor(color(R.color.gupia_gutter));
        dividerPaint.setColor(color(R.color.gupia_surface_high));
        gutterTextPaint.setColor(color(R.color.gupia_text_dim));
        linePaint.setColor(color(R.color.gupia_line_highlight));
        selectionPaint.setColor(color(R.color.gupia_selection));
        findPaint.setColor(color(R.color.gupia_selection));
        cursorPaint.setColor(color(R.color.gupia_accent));

        colors.keyword = color(R.color.gupia_red);
        colors.string = color(R.color.gupia_amber);
        colors.comment = color(R.color.gupia_text_dim);
        colors.number = color(R.color.gupia_blue);
        colors.annotation = color(R.color.gupia_purple);
        colors.type = color(R.color.gupia_blue);
        colors.tag = color(R.color.gupia_red);
        colors.attribute = color(R.color.gupia_amber);
        colors.key = color(R.color.gupia_blue);
        colors.plain = color(R.color.gupia_text);
        textPaint.setColor(colors.plain);

        updateTextMetrics();
        rebuildMetrics();
    }

    private int color(int id) {
        return ContextCompat.getColor(getContext(), id);
    }

    public void setEditorListener(Listener listener) {
        this.listener = listener;
    }

    public void setLanguageServer(JavaLanguageServer server) {
        this.languageServer = server;
    }

    public void setProjectRoot(File root) {
        this.projectRoot = root;
    }

    public void setFile(File file) throws IOException {
        this.file = file;
        pluginLanguage = pluginLanguageFor(file);
        setLanguageFor(file);
        buffer = TextBuffer.load(file);
        selectionAnchor = 0;
        cursor = 0;
        offsetX = 0;
        offsetY = 0;
        composingStart = -1;
        composingEnd = -1;
        findQuery = "";
        clearUndo();
        setModified(false);
        rebuildMetrics();
        dismissCompletion();
        notifyCursor();
        invalidate();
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
        buffer.writeTo(file);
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
        updateTextMetrics();
        rebuildMetrics();
        ensureCursorVisible();
        invalidate();
    }

    public void setShowLineNumbers(boolean value) {
        showLineNumbers = value;
        invalidate();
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
        return lineForOffset(cursor) + 1;
    }

    public int getCursorColumn() {
        int line = lineForOffset(cursor);
        return cursor - lineStart(line) + 1;
    }

    public int length() {
        return buffer.length();
    }

    public int getSelectionStart() {
        return Math.min(selectionAnchor, cursor);
    }

    public int getSelectionEnd() {
        return Math.max(selectionAnchor, cursor);
    }

    public void setSelection(int offset) {
        setSelection(offset, offset);
    }

    public void setSelection(int start, int end) {
        int first = Math.max(0, Math.min(start, buffer.length()));
        int second = Math.max(0, Math.min(end, buffer.length()));
        selectionAnchor = first;
        cursor = second;
        ensureCursorVisible();
        notifyCursor();
        invalidate();
    }

    public void gotoLine(int lineNumber) {
        int line = Math.max(0, Math.min(lineNumber - 1, lineCount - 1));
        setSelection(lineStart(line));
    }

    public void requestCompletion() {
        handler.removeCallbacks(completionRunnable);
        showCompletions();
    }

    public void undo() {
        if (undoStack.isEmpty()) {
            return;
        }
        Edit edit = undoStack.pop();
        undoChars -= edit.size();
        applyEdit(edit, true);
        redoStack.push(edit);
        while (redoStack.size() > UNDO_LIMIT_EDITS) {
            redoStack.removeLast();
        }
    }

    public void redo() {
        if (redoStack.isEmpty()) {
            return;
        }
        Edit edit = redoStack.pop();
        applyEdit(edit, false);
        pushUndo(edit, false);
    }

    public boolean findNext(String query, boolean backwards) {
        if (query == null || query.isEmpty() || buffer.length() == 0) {
            return false;
        }
        int start = backwards ? Math.max(0, getSelectionStart() - 1) : getSelectionEnd();
        int index = backwards ? buffer.lastIndexOf(query, start)
                : buffer.indexOf(query, start);
        if (index < 0) {
            index = backwards ? buffer.lastIndexOf(query, buffer.length())
                    : buffer.indexOf(query, 0);
        }
        if (index < 0) {
            return false;
        }
        findQuery = query;
        setSelection(index, index + query.length());
        return true;
    }

    public int replaceCurrent(String query, String replacement) {
        if (query == null || query.isEmpty()) {
            return 0;
        }
        int start = getSelectionStart();
        int end = getSelectionEnd();
        if (!buffer.substring(start, end).equals(query) && !findNext(query, false)) {
            return 0;
        }
        start = getSelectionStart();
        end = getSelectionEnd();
        replaceRange(start, end, replacement == null ? "" : replacement, true);
        findQuery = query;
        return 1;
    }

    public int replaceAll(String query, String replacement) {
        if (query == null || query.isEmpty()) {
            return 0;
        }
        String with = replacement == null ? "" : replacement;
        int count = 0;
        int index = 0;
        while (true) {
            index = buffer.indexOf(query, index);
            if (index < 0) {
                break;
            }
            replaceRange(index, index + query.length(), with, true);
            index += with.length();
            count++;
        }
        findQuery = query;
        return count;
    }

    public void highlightFind(String query) {
        findQuery = query == null ? "" : query;
        invalidate();
    }

    private void applyEdit(Edit edit, boolean undo) {
        if (undo) {
            buffer.replace(edit.offset, edit.offset + edit.inserted.length(), edit.removed);
            selectionAnchor = edit.selectionBeforeStart;
            cursor = edit.selectionBeforeEnd;
        } else {
            buffer.replace(edit.offset, edit.offset + edit.removed.length(), edit.inserted);
            selectionAnchor = edit.selectionAfterStart;
            cursor = edit.selectionAfterEnd;
        }
        rebuildMetrics();
        setModified(true);
        ensureCursorVisible();
        scheduleCompletion();
        invalidate();
        notifyCursor();
    }

    private void pushUndo(Edit edit) {
        pushUndo(edit, true);
    }

    private void pushUndo(Edit edit, boolean clearRedo) {
        undoStack.push(edit);
        undoChars += edit.size();
        while (undoStack.size() > UNDO_LIMIT_EDITS
                || (undoChars > UNDO_LIMIT_CHARS && undoStack.size() > 1)) {
            Edit removed = undoStack.removeLast();
            undoChars -= removed.size();
        }
        if (clearRedo) {
            redoStack.clear();
        }
    }

    private void clearUndo() {
        undoStack.clear();
        redoStack.clear();
        undoChars = 0;
    }

    private void replaceSelection(CharSequence text, boolean record) {
        replaceRange(getSelectionStart(), getSelectionEnd(), text, record);
    }

    private void replaceRange(int start, int end, CharSequence text, boolean record) {
        finishSelectionActionMode();
        int first = Math.max(0, Math.min(start, buffer.length()));
        int last = Math.max(first, Math.min(end, buffer.length()));
        String inserted = text == null ? "" : text.toString();
        boolean keepUndo = record && last - first <= UNDO_LIMIT_CHARS
                && inserted.length() <= UNDO_LIMIT_CHARS;
        String removed = keepUndo ? buffer.substring(first, last) : "";
        int beforeStart = getSelectionStart();
        int beforeEnd = getSelectionEnd();
        buffer.replace(first, last, inserted);
        selectionAnchor = first + inserted.length();
        cursor = selectionAnchor;
        rebuildMetrics();
        if (keepUndo) {
            pushUndo(new Edit(first, removed, inserted, beforeStart, beforeEnd,
                    selectionAnchor, cursor));
        }
        setModified(true);
        ensureCursorVisible();
        scheduleCompletion();
        invalidate();
        notifyCursor();
    }

    private void scheduleCompletion() {
        handler.removeCallbacks(completionRunnable);
        if ((pluginLanguage != null || (language == SyntaxHighlighter.Language.JAVA
                && languageServer != null)) && file != null) {
            handler.postDelayed(completionRunnable, 380);
        }
    }

    private LanguageSupport pluginLanguageFor(File file) {
        if (file == null) {
            return null;
        }
        Context context = getContext().getApplicationContext();
        if (context instanceof GupiaApp) {
            return ((GupiaApp) context).plugins().languageFor(file);
        }
        return null;
    }

    private void notifyCursor() {
        if (listener != null) {
            listener.onCursorChanged(getCursorLine(), getCursorColumn());
        }
    }

    private void setLanguageFor(File file) {
        String ext = file == null ? "" : extension(file.getName());
        switch (ext) {
            case "java":
                language = SyntaxHighlighter.Language.JAVA;
                break;
            case "xml":
                language = SyntaxHighlighter.Language.XML;
                break;
            case "gradle":
                language = SyntaxHighlighter.Language.GRADLE;
                break;
            case "properties":
                language = SyntaxHighlighter.Language.PROPERTIES;
                break;
            default:
                language = SyntaxHighlighter.Language.TEXT;
                break;
        }
    }

    private static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private void updateTextMetrics() {
        float px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, fontSizeSp,
                getResources().getDisplayMetrics());
        textPaint.setTextSize(px);
        measurePaint.setTextSize(px);
        gutterTextPaint.setTextSize(px);
        Paint.FontMetricsInt metrics = textPaint.getFontMetricsInt();
        lineHeight = Math.max(dp(12), metrics.descent - metrics.ascent + dp(2));
        charWidth = Math.max(1f, textPaint.measureText("M"));
    }

    private void rebuildMetrics() {
        int needed = Math.max(64, lineCount + 1);
        if (lineStarts.length < needed) {
            lineStarts = new int[needed * 2];
        }
        lineStarts[0] = 0;
        lineCount = 1;
        maxLineChars = 0;
        int currentWidth = 0;
        int length = buffer.length();
        for (int i = 0; i < length; i++) {
            char c = buffer.charAt(i);
            if (c == '\n') {
                maxLineChars = Math.max(maxLineChars, currentWidth);
                if (lineCount == lineStarts.length) {
                    int[] bigger = new int[lineStarts.length * 2];
                    System.arraycopy(lineStarts, 0, bigger, 0, lineCount);
                    lineStarts = bigger;
                }
                lineStarts[lineCount++] = i + 1;
                currentWidth = 0;
            } else {
                currentWidth += c == '\t' ? 4 : 1;
            }
        }
        maxLineChars = Math.max(maxLineChars, currentWidth);
        clampScroll();
    }

    private int lineStart(int line) {
        int index = Math.max(0, Math.min(line, lineCount - 1));
        return lineStarts[index];
    }

    private int lineEnd(int line) {
        int index = Math.max(0, Math.min(line, lineCount - 1));
        if (index + 1 < lineCount) {
            return Math.max(lineStarts[index], lineStarts[index + 1] - 1);
        }
        return buffer.length();
    }

    private int lineForOffset(int offset) {
        int value = Math.max(0, Math.min(offset, buffer.length()));
        int low = 0;
        int high = lineCount - 1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            int start = lineStarts[mid];
            int end = mid + 1 < lineCount ? lineStarts[mid + 1] - 1 : buffer.length();
            if (value < start) {
                high = mid - 1;
            } else if (value > end) {
                low = mid + 1;
            } else {
                return mid;
            }
        }
        return Math.max(0, Math.min(low, lineCount - 1));
    }

    private int offsetForColumn(int line, int column) {
        int start = lineStart(line);
        int end = lineEnd(line);
        return Math.max(start, Math.min(start + column, end));
    }

    private int offsetAt(float x, float y) {
        int gutter = showLineNumbers ? gutterWidth() : 0;
        int left = getPaddingLeft() + gutter + dp(8);
        int line = (int) ((y + offsetY - getPaddingTop()) / Math.max(1, lineHeight));
        line = Math.max(0, Math.min(line, lineCount - 1));
        float contentX = x - left + offsetX;
        int start = lineStart(line);
        int end = lineEnd(line);
        float advance = 0;
        for (int i = start; i < end; i++) {
            float width = charWidth(buffer.charAt(i));
            if (contentX < advance + width / 2f) {
                return i;
            }
            advance += width;
        }
        return end;
    }

    private float advance(int start, int end) {
        if (end <= start) {
            return 0;
        }
        String text = buffer.substring(start, end);
        if (text.indexOf('\t') >= 0) {
            text = text.replace("\t", "    ");
        }
        return measurePaint.measureText(text);
    }

    private float charWidth(char c) {
        return measurePaint.measureText(c == '\t' ? "    " : String.valueOf(c));
    }

    private int gutterWidth() {
        if (!showLineNumbers) {
            return 0;
        }
        int digits = Math.max(2, String.valueOf(Math.max(1, lineCount)).length());
        return dp(10) + (int) gutterTextPaint.measureText("9") * digits + dp(8);
    }

    private int contentLeft() {
        return getPaddingLeft() + gutterWidth() + dp(8);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        int left = contentLeft();
        int top = getPaddingTop() - offsetY;
        int first = Math.max(0, (offsetY - getPaddingTop()) / Math.max(1, lineHeight));
        int last = Math.min(lineCount - 1, first + height / Math.max(1, lineHeight) + 2);

        int selectionStart = getSelectionStart();
        int selectionEnd = getSelectionEnd();
        int cursorLine = lineForOffset(cursor);

        if (cursorLine >= first && cursorLine <= last) {
            int y = top + cursorLine * lineHeight;
            canvas.drawRect(left, y, width, y + lineHeight, linePaint);
        }

        canvas.save();
        canvas.clipRect(left, 0, width, height);
        if (selectionStart < selectionEnd) {
            drawRange(canvas, selectionStart, selectionEnd, selectionPaint, first, last);
        }
        if (findQuery != null && !findQuery.isEmpty()) {
            drawFindMatches(canvas, first, last);
        }
        for (int line = first; line <= last; line++) {
            int start = lineStart(line);
            int end = lineEnd(line);
            if (start >= end) {
                continue;
            }
            String raw = buffer.substring(start, end);
            int[] displayMap = new int[raw.length() + 1];
            StringBuilder display = new StringBuilder(raw.length() + 8);
            for (int i = 0; i < raw.length(); i++) {
                displayMap[i] = display.length();
                char c = raw.charAt(i);
                if (c == '\t') {
                    display.append("    ");
                } else {
                    display.append(c);
                }
            }
            displayMap[raw.length()] = display.length();
            String text = display.toString();
            float x = left - offsetX;
            float baseline = top + line * lineHeight - textPaint.getFontMetricsInt().ascent;
            textPaint.setColor(colors.plain);
            textPaint.setTypeface(Typeface.MONOSPACE);
            canvas.drawText(text, x, baseline, textPaint);
            if (pluginLanguage != null && raw.length() <= HIGHLIGHT_LINE_LIMIT) {
                try {
                    pluginLanguage.highlight(raw, (spanStart, spanEnd, type, style) -> {
                        drawHighlightSpan(canvas, text, displayMap, spanStart, spanEnd,
                                tokenColor(type), tokenTypeface(style), x, baseline);
                    });
                } catch (Throwable ignored) {
                }
            } else if (language != SyntaxHighlighter.Language.TEXT
                    && raw.length() <= HIGHLIGHT_LINE_LIMIT) {
                SyntaxHighlighter.highlight(raw, language, colors,
                        (spanStart, spanEnd, color, style) -> {
                            drawHighlightSpan(canvas, text, displayMap, spanStart, spanEnd,
                                    color, style, x, baseline);
                        });
            }
        }
        canvas.restore();

        if (showLineNumbers) {
            int gutter = gutterWidth();
            canvas.drawRect(0, 0, gutter, height, gutterPaint);
            canvas.drawRect(gutter - 1, 0, gutter, height, dividerPaint);
            for (int line = first; line <= last; line++) {
                float baseline = top + line * lineHeight
                        - gutterTextPaint.getFontMetricsInt().ascent;
                canvas.drawText(String.valueOf(line + 1), gutter - dp(6), baseline,
                        gutterTextPaint);
            }
        }

        if (hasFocus() && cursorVisible) {
            int line = lineForOffset(cursor);
            if (line >= first && line <= last) {
                float x = left - offsetX + advance(lineStart(line), cursor);
                float y = top + line * lineHeight;
                canvas.save();
                canvas.clipRect(left, 0, width, height);
                canvas.drawRect(x, y, x + dp(2), y + lineHeight, cursorPaint);
                canvas.restore();
            }
        }
    }

    private void drawHighlightSpan(Canvas canvas, String text, int[] displayMap,
                                   int spanStart, int spanEnd, int color, int style,
                                   float x, float baseline) {
        if (spanStart >= spanEnd || spanEnd > displayMap.length - 1) {
            return;
        }
        int displayStart = displayMap[spanStart];
        int displayEnd = displayMap[spanEnd];
        if (displayStart >= displayEnd) {
            return;
        }
        textPaint.setColor(color);
        textPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, style));
        canvas.drawText(text, displayStart, displayEnd,
                x + measurePaint.measureText(text, 0, displayStart), baseline, textPaint);
    }

    private int tokenColor(TokenType type) {
        switch (type) {
            case KEYWORD:
                return colors.keyword;
            case STRING:
                return colors.string;
            case COMMENT:
                return colors.comment;
            case NUMBER:
                return colors.number;
            case ANNOTATION:
                return colors.annotation;
            case TYPE:
                return colors.type;
            case TAG:
                return colors.tag;
            case ATTRIBUTE:
                return colors.attribute;
            case KEY:
                return colors.key;
            default:
                return colors.plain;
        }
    }

    private int tokenTypeface(TokenStyle style) {
        switch (style) {
            case BOLD:
                return Typeface.BOLD;
            case ITALIC:
                return Typeface.ITALIC;
            case BOLD_ITALIC:
                return Typeface.BOLD_ITALIC;
            default:
                return Typeface.NORMAL;
        }
    }

    private void drawRange(Canvas canvas, int start, int end, Paint paint, int first, int last) {
        int left = contentLeft();
        int top = getPaddingTop() - offsetY;
        for (int line = first; line <= last; line++) {
            int lineStart = lineStart(line);
            int lineEnd = lineEnd(line);
            if (lineEnd < start || lineStart > end) {
                continue;
            }
            int from = Math.max(lineStart, start);
            int to = Math.min(lineEnd, end);
            if (from >= to && !(end > lineEnd && lineStart <= end)) {
                continue;
            }
            float x1 = left - offsetX + advance(lineStart, from);
            float x2 = left - offsetX + advance(lineStart, to);
            if (end > lineEnd) {
                x2 = getWidth();
            }
            float y = top + line * lineHeight;
            canvas.drawRect(x1, y, Math.max(x1 + 1, x2), y + lineHeight, paint);
        }
    }

    private void drawFindMatches(Canvas canvas, int first, int last) {
        int left = contentLeft();
        int top = getPaddingTop() - offsetY;
        for (int line = first; line <= last; line++) {
            int start = lineStart(line);
            int end = lineEnd(line);
            String text = buffer.substring(start, end);
            int index = 0;
            while ((index = text.indexOf(findQuery, index)) >= 0) {
                float x1 = left - offsetX + advance(start, start + index);
                float x2 = left - offsetX + advance(start, start + index + findQuery.length());
                float y = top + line * lineHeight;
                canvas.drawRect(x1, y, x2, y + lineHeight, findPaint);
                index += Math.max(1, findQuery.length());
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            scroller.forceFinished(true);
            selecting = false;
        }
        if (selecting && event.getAction() == MotionEvent.ACTION_MOVE) {
            cursor = offsetAt(event.getX(), event.getY());
            ensureCursorVisible();
            notifyCursor();
            invalidate();
            return true;
        }
        boolean handled = gestureDetector.onTouchEvent(event);
        if (event.getAction() == MotionEvent.ACTION_UP
                || event.getAction() == MotionEvent.ACTION_CANCEL) {
            selecting = false;
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private void showKeyboard() {
        InputMethodManager manager = (InputMethodManager) getContext()
                .getSystemService(Context.INPUT_METHOD_SERVICE);
        if (manager != null) {
            manager.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void scrollContentBy(int dx, int dy) {
        setScroll(offsetX + dx, offsetY + dy);
    }

    private void setScroll(int x, int y) {
        int oldX = offsetX;
        int oldY = offsetY;
        offsetX = Math.max(0, Math.min(x, maxScrollX()));
        offsetY = Math.max(0, Math.min(y, maxScrollY()));
        if (oldX != offsetX || oldY != offsetY) {
            dismissCompletion();
            invalidate();
        }
    }

    private int maxScrollX() {
        int content = (int) (contentLeft() + maxLineChars * charWidth + getPaddingRight());
        return Math.max(0, content - getWidth());
    }

    private int maxScrollY() {
        int content = getPaddingTop() + lineCount * lineHeight + getPaddingBottom();
        return Math.max(0, content - getHeight());
    }

    private void clampScroll() {
        offsetX = Math.max(0, Math.min(offsetX, maxScrollX()));
        offsetY = Math.max(0, Math.min(offsetY, maxScrollY()));
    }

    private void ensureCursorVisible() {
        int line = lineForOffset(cursor);
        int y = getPaddingTop() + line * lineHeight - offsetY;
        if (y < getPaddingTop()) {
            offsetY = Math.max(0, offsetY + y - getPaddingTop());
        } else if (y + lineHeight > getHeight() - getPaddingBottom()) {
            offsetY = Math.min(maxScrollY(),
                    offsetY + y + lineHeight - getHeight() + getPaddingBottom());
        }
        float x = contentLeft() - offsetX + advance(lineStart(line), cursor);
        if (x < contentLeft()) {
            offsetX = Math.max(0, (int) (offsetX - (contentLeft() - x)));
        } else if (x > getWidth() - getPaddingRight()) {
            offsetX = Math.min(maxScrollX(),
                    (int) (offsetX + x - getWidth() + getPaddingRight()));
        }
    }

    @Override
    public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            setScroll(scroller.getCurrX(), scroller.getCurrY());
            postInvalidateOnAnimation();
        }
    }

    @Override
    public void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        clampScroll();
    }

    @Override
    protected void onFocusChanged(boolean gainFocus, int direction,
                                  android.graphics.Rect previouslyFocusedRect) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
        handler.removeCallbacks(blinkRunnable);
        cursorVisible = true;
        if (gainFocus) {
            handler.postDelayed(blinkRunnable, 520);
        }
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacks(completionRunnable);
        handler.removeCallbacks(blinkRunnable);
        dismissCompletion();
        finishSelectionActionMode();
        super.onDetachedFromWindow();
    }

    @Override
    public boolean onCheckIsTextEditor() {
        return true;
    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_ACTION_NONE;
        outAttrs.initialSelStart = getSelectionStart();
        outAttrs.initialSelEnd = getSelectionEnd();
        return new EditorInputConnection(this);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (event.isCtrlPressed()) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_S:
                    if (listener != null) {
                        listener.onSaveRequested();
                    }
                    return true;
                case KeyEvent.KEYCODE_Z:
                    if (event.isShiftPressed()) {
                        redo();
                    } else {
                        undo();
                    }
                    return true;
                case KeyEvent.KEYCODE_Y:
                    redo();
                    return true;
                case KeyEvent.KEYCODE_A:
                    setSelection(0, buffer.length());
                    return true;
                case KeyEvent.KEYCODE_C:
                    copySelection();
                    return true;
                case KeyEvent.KEYCODE_X:
                    cutSelection();
                    return true;
                case KeyEvent.KEYCODE_V:
                    paste();
                    return true;
                case KeyEvent.KEYCODE_SPACE:
                    requestCompletion();
                    return true;
                default:
                    break;
            }
        }
        if (completionPopup != null) {
            if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
                dismissCompletion();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                completionList.setSelection(Math.min(completionList.getCount() - 1,
                        completionList.getSelectedItemPosition() + 1));
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                completionList.setSelection(Math.max(0,
                        completionList.getSelectedItemPosition() - 1));
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_ENTER) {
                int position = completionList.getSelectedItemPosition();
                if (position >= 0) {
                    completionList.performItemClick(completionList.getChildAt(position),
                            position, completionList.getItemIdAtPosition(position));
                    return true;
                }
            }
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_ENTER:
                insertNewline();
                return true;
            case KeyEvent.KEYCODE_DEL:
                deleteBackward();
                return true;
            case KeyEvent.KEYCODE_FORWARD_DEL:
                deleteForward();
                return true;
            case KeyEvent.KEYCODE_TAB:
                replaceSelection("    ", true);
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                moveHorizontal(-1, event.isShiftPressed());
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                moveHorizontal(1, event.isShiftPressed());
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                moveVertical(-1, event.isShiftPressed());
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                moveVertical(1, event.isShiftPressed());
                return true;
            case KeyEvent.KEYCODE_MOVE_HOME:
                setCursor(lineStart(lineForOffset(cursor)), event.isShiftPressed());
                return true;
            case KeyEvent.KEYCODE_MOVE_END:
                setCursor(lineEnd(lineForOffset(cursor)), event.isShiftPressed());
                return true;
            case KeyEvent.KEYCODE_PAGE_UP:
                moveVertical(-Math.max(1, getHeight() / Math.max(1, lineHeight)),
                        event.isShiftPressed());
                return true;
            case KeyEvent.KEYCODE_PAGE_DOWN:
                moveVertical(Math.max(1, getHeight() / Math.max(1, lineHeight)),
                        event.isShiftPressed());
                return true;
            default:
                break;
        }
        int unicode = event.getUnicodeChar(event.getMetaState());
        if (unicode >= 32 && !event.isCtrlPressed() && !event.isAltPressed()) {
            replaceSelection(String.valueOf((char) unicode), true);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void moveHorizontal(int direction, boolean extend) {
        setCursor(Math.max(0, Math.min(cursor + direction, buffer.length())), extend);
    }

    private void moveVertical(int delta, boolean extend) {
        int line = lineForOffset(cursor);
        int column = cursor - lineStart(line);
        int targetLine = Math.max(0, Math.min(line + delta, lineCount - 1));
        setCursor(offsetForColumn(targetLine, column), extend);
    }

    private void setCursor(int offset, boolean extend) {
        cursor = Math.max(0, Math.min(offset, buffer.length()));
        if (!extend) {
            selectionAnchor = cursor;
        }
        ensureCursorVisible();
        notifyCursor();
        invalidate();
    }

    private void insertNewline() {
        int start = getSelectionStart();
        int lineStart = lineStart(lineForOffset(start));
        StringBuilder indent = new StringBuilder();
        for (int i = lineStart; i < start; i++) {
            char c = buffer.charAt(i);
            if (c == ' ' || c == '\t') {
                indent.append(c);
            } else {
                break;
            }
        }
        String text = "\n" + indent;
        if (start > 0 && buffer.charAt(start - 1) == '{') {
            text += "    ";
        }
        replaceSelection(text, true);
    }

    private void deleteBackward() {
        if (getSelectionStart() != getSelectionEnd()) {
            replaceSelection("", true);
        } else if (cursor > 0) {
            replaceRange(cursor - 1, cursor, "", true);
        }
    }

    private void deleteForward() {
        if (getSelectionStart() != getSelectionEnd()) {
            replaceSelection("", true);
        } else if (cursor < buffer.length()) {
            replaceRange(cursor, cursor + 1, "", true);
        }
    }

    private void copySelection() {
        int start = getSelectionStart();
        int end = getSelectionEnd();
        if (start == end) {
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) getContext()
                .getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("Gupia",
                    buffer.substring(start, end)));
        }
    }

    private void cutSelection() {
        copySelection();
        if (getSelectionStart() != getSelectionEnd()) {
            replaceSelection("", true);
        }
    }

    private void paste() {
        ClipboardManager clipboard = (ClipboardManager) getContext()
                .getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null || !clipboard.hasPrimaryClip()
                || clipboard.getPrimaryClip() == null
                || clipboard.getPrimaryClip().getItemCount() == 0) {
            return;
        }
        CharSequence text = clipboard.getPrimaryClip().getItemAt(0).coerceToText(getContext());
        replaceSelection(text, true);
    }

    private void commitText(CharSequence text) {
        if (composingStart >= 0) {
            String value = text == null ? "" : text.toString();
            replaceRange(composingStart, composingEnd, value, false);
            Edit edit = new Edit(composingStart, composingBaseRemoved, value,
                    composingBaseStart, composingBaseEnd, composingStart + value.length(),
                    composingStart + value.length());
            if (composingBaseEnd - composingBaseStart <= UNDO_LIMIT_CHARS
                    && edit.size() <= UNDO_LIMIT_CHARS) {
                pushUndo(edit);
            }
            composingStart = -1;
            composingEnd = -1;
            composingBaseRemoved = "";
        } else {
            replaceSelection(text, true);
        }
    }

    private void setComposingText(CharSequence text) {
        String value = text == null ? "" : text.toString();
        if (composingStart < 0) {
            composingBaseStart = getSelectionStart();
            composingBaseEnd = getSelectionEnd();
            composingBaseRemoved = composingBaseEnd - composingBaseStart <= UNDO_LIMIT_CHARS
                    ? buffer.substring(composingBaseStart, composingBaseEnd) : "";
            composingStart = composingBaseStart;
            composingEnd = composingBaseEnd;
        }
        replaceRange(composingStart, composingEnd, value, false);
        composingEnd = composingStart + value.length();
    }

    private void finishComposing() {
        if (composingStart < 0) {
            return;
        }
        String value = buffer.substring(composingStart, composingEnd);
        replaceRange(composingStart, composingEnd, value, false);
        Edit edit = new Edit(composingStart, composingBaseRemoved, value,
                composingBaseStart, composingBaseEnd, composingStart + value.length(),
                composingStart + value.length());
        if (composingBaseEnd - composingBaseStart <= UNDO_LIMIT_CHARS
                && edit.size() <= UNDO_LIMIT_CHARS) {
            pushUndo(edit);
        }
        composingStart = -1;
        composingEnd = -1;
        composingBaseRemoved = "";
    }

    private void deleteSurrounding(int before, int after) {
        finishComposing();
        int start = Math.max(0, getSelectionStart() - Math.max(0, before));
        int end = Math.min(buffer.length(), getSelectionEnd() + Math.max(0, after));
        if (start != end) {
            replaceRange(start, end, "", true);
        }
    }

    private void showCompletions() {
        if (file == null || buffer.length() == 0) {
            return;
        }
        if (pluginLanguage == null && (language != SyntaxHighlighter.Language.JAVA
                || languageServer == null)) {
            return;
        }
        int position = cursor;
        int start = position;
        while (start > 0) {
            char c = buffer.charAt(start - 1);
            if (Character.isLetterOrDigit(c) || c == '_' || c == '$' || c == '.') {
                start--;
            } else {
                break;
            }
        }
        if (start == position) {
            return;
        }
        int windowStart = Math.max(0, position - COMPLETION_WINDOW);
        int windowEnd = Math.min(buffer.length(), position + 2000);
        String text = buffer.substring(windowStart, windowEnd);
        List<CompletionItem> items = new java.util.ArrayList<>();
        if (pluginLanguage != null) {
            try {
                List<CompletionItem> provided = pluginLanguage.complete(
                        new CompletionRequest(text, position - windowStart, file, projectRoot));
                if (provided != null) {
                    items.addAll(provided);
                }
            } catch (Throwable ignored) {
                dismissCompletion();
                return;
            }
        } else {
            for (JavaCompletion item : languageServer.complete(text,
                    position - windowStart, file)) {
                items.add(new CompletionItem(item.label, item.detail, item.kind));
            }
        }
        if (items.isEmpty()) {
            dismissCompletion();
            return;
        }
        completionStart = start;
        if (completionPopup != null) {
            completionPopup.dismiss();
        }
        completionList = new ListView(getContext());
        completionList.setDividerHeight(0);
        completionList.setBackgroundColor(color(R.color.gupia_surface));
        completionList.setAdapter(new CompletionAdapter(items));
        int height = Math.min(dp(250), dp(42) * Math.min(items.size(), 6) + dp(8));
        completionPopup = new PopupWindow(completionList, dp(310), height, false);
        GradientDrawable background = new GradientDrawable();
        background.setColor(color(R.color.gupia_surface_high));
        background.setCornerRadius(dp(10));
        background.setStroke(dp(1), color(R.color.gupia_surface_high));
        completionPopup.setBackgroundDrawable(background);
        completionPopup.setOutsideTouchable(true);
        completionPopup.setFocusable(false);
        completionPopup.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        completionPopup.setOnDismissListener(() -> completionPopup = null);
        completionList.setOnItemClickListener((parent, view, index, id) -> {
            CompletionItem item = items.get(index);
            replaceRange(completionStart, cursor, item.label, true);
            dismissCompletion();
        });

        int[] location = new int[2];
        getLocationOnScreen(location);
        int line = lineForOffset(cursor);
        int x = (int) (contentLeft() - offsetX + advance(lineStart(line), cursor));
        int y = getPaddingTop() - offsetY + (line + 1) * lineHeight;
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int screenHeight = getResources().getDisplayMetrics().heightPixels;
        int absoluteX = Math.max(dp(4), Math.min(location[0] + x, screenWidth - dp(314)));
        int absoluteY = location[1] + y;
        if (absoluteY + height > screenHeight) {
            absoluteY = Math.max(dp(4), location[1] + y - height - lineHeight);
        }
        completionPopup.showAtLocation(this, Gravity.TOP | Gravity.START,
                absoluteX, absoluteY);
    }

    private void dismissCompletion() {
        if (completionPopup != null) {
            completionPopup.dismiss();
            completionPopup = null;
        }
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics()));
    }

    private int[] wordRange(int offset) {
        int length = buffer.length();
        if (length == 0) {
            return new int[]{0, 0};
        }
        int start = Math.max(0, Math.min(offset, length));
        int end = start;
        while (start > 0 && isWordChar(buffer.charAt(start - 1))) {
            start--;
        }
        while (end < length && isWordChar(buffer.charAt(end))) {
            end++;
        }
        if (start == end) {
            if (end < length) {
                end++;
            } else if (start > 0) {
                start--;
            }
        }
        return new int[]{start, end};
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }

    private void startSelectionActionMode() {
        if (selectionActionMode != null) {
            selectionActionMode.invalidate();
            return;
        }
        selectionActionMode = startActionMode(new ActionMode.Callback() {
            @Override
            public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                menu.add(Menu.NONE, ACTION_CUT, 0, "Cut");
                menu.add(Menu.NONE, ACTION_COPY, 1, "Copy");
                menu.add(Menu.NONE, ACTION_PASTE, 2, "Paste");
                menu.add(Menu.NONE, ACTION_SELECT_ALL, 3, "Select all");
                return true;
            }

            @Override
            public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
                boolean hasSelection = getSelectionStart() != getSelectionEnd();
                MenuItem cut = menu.findItem(ACTION_CUT);
                MenuItem copy = menu.findItem(ACTION_COPY);
                MenuItem paste = menu.findItem(ACTION_PASTE);
                if (cut != null) {
                    cut.setVisible(hasSelection);
                }
                if (copy != null) {
                    copy.setVisible(hasSelection);
                }
                if (paste != null) {
                    paste.setVisible(hasClipboard());
                }
                return true;
            }

            @Override
            public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                switch (item.getItemId()) {
                    case ACTION_CUT:
                        cutSelection();
                        return true;
                    case ACTION_COPY:
                        copySelection();
                        mode.finish();
                        return true;
                    case ACTION_PASTE:
                        paste();
                        return true;
                    case ACTION_SELECT_ALL:
                        setSelection(0, buffer.length());
                        mode.invalidate();
                        return true;
                    default:
                        return false;
                }
            }

            @Override
            public void onDestroyActionMode(ActionMode mode) {
                selectionActionMode = null;
            }
        }, ActionMode.TYPE_FLOATING);
    }

    private void finishSelectionActionMode() {
        ActionMode mode = selectionActionMode;
        selectionActionMode = null;
        if (mode != null) {
            mode.finish();
        }
    }

    private boolean hasClipboard() {
        ClipboardManager clipboard = (ClipboardManager) getContext()
                .getSystemService(Context.CLIPBOARD_SERVICE);
        return clipboard != null && clipboard.hasPrimaryClip();
    }

    private final class GestureListener extends GestureDetector.SimpleOnGestureListener {
        @Override
        public boolean onDown(MotionEvent e) {
            return true;
        }

        @Override
        public boolean onSingleTapUp(MotionEvent e) {
            selecting = false;
            finishSelectionActionMode();
            cursor = offsetAt(e.getX(), e.getY());
            selectionAnchor = cursor;
            requestFocus();
            showKeyboard();
            ensureCursorVisible();
            notifyCursor();
            invalidate();
            performClick();
            return true;
        }

        @Override
        public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX,
                                float distanceY) {
            scrollContentBy((int) distanceX, (int) distanceY);
            return true;
        }

        @Override
        public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX,
                               float velocityY) {
            scroller.fling(offsetX, offsetY, (int) -velocityX, (int) -velocityY,
                    0, maxScrollX(), 0, maxScrollY());
            postInvalidateOnAnimation();
            return true;
        }

        @Override
        public void onLongPress(MotionEvent e) {
            int offset = offsetAt(e.getX(), e.getY());
            int[] range = wordRange(offset);
            selectionAnchor = range[0];
            cursor = range[1];
            selecting = true;
            requestFocus();
            notifyCursor();
            invalidate();
            startSelectionActionMode();
        }
    }

    private final class EditorInputConnection extends BaseInputConnection {
        EditorInputConnection(CodeEditorView view) {
            super(view, true);
        }

        @Override
        public boolean commitText(CharSequence text, int newCursorPosition) {
            CodeEditorView.this.commitText(text);
            return true;
        }

        @Override
        public boolean setComposingText(CharSequence text, int newCursorPosition) {
            CodeEditorView.this.setComposingText(text);
            return true;
        }

        @Override
        public boolean finishComposingText() {
            CodeEditorView.this.finishComposing();
            return true;
        }

        @Override
        public boolean deleteSurroundingText(int beforeLength, int afterLength) {
            CodeEditorView.this.deleteSurrounding(beforeLength, afterLength);
            return true;
        }

        @Override
        public boolean deleteSurroundingTextInCodePoints(int beforeLength, int afterLength) {
            CodeEditorView.this.deleteSurrounding(beforeLength, afterLength);
            return true;
        }

        @Override
        public CharSequence getTextBeforeCursor(int length, int flags) {
            int start = Math.max(0, cursor - Math.max(0, Math.min(length, 4096)));
            return buffer.substring(start, cursor);
        }

        @Override
        public CharSequence getTextAfterCursor(int length, int flags) {
            int end = Math.min(buffer.length(), cursor + Math.max(0, Math.min(length, 4096)));
            return buffer.substring(cursor, end);
        }

        @Override
        public CharSequence getSelectedText(int flags) {
            return buffer.substring(getSelectionStart(), getSelectionEnd());
        }

        @Override
        public int getCursorCapsMode(int reqModes) {
            return 0;
        }

        @Override
        public boolean setSelection(int start, int end) {
            CodeEditorView.this.setSelection(start, end);
            return true;
        }

        @Override
        public boolean sendKeyEvent(KeyEvent event) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                return CodeEditorView.this.onKeyDown(event.getKeyCode(), event);
            }
            return CodeEditorView.this.onKeyUp(event.getKeyCode(), event);
        }

        @Override
        public boolean performEditorAction(int editorAction) {
            return false;
        }

        @Override
        public void closeConnection() {
            dismissCompletion();
            super.closeConnection();
        }
    }

    private final class CompletionAdapter extends BaseAdapter {
        private final List<CompletionItem> items;

        CompletionAdapter(List<CompletionItem> items) {
            this.items = items;
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Object getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView != null ? convertView
                    : LayoutInflater.from(getContext())
                    .inflate(R.layout.item_completion, parent, false);
            CompletionItem item = items.get(position);
            TextView kind = view.findViewById(R.id.completion_kind);
            TextView label = view.findViewById(R.id.completion_label);
            TextView detail = view.findViewById(R.id.completion_detail);
            kind.setText(kindLabel(item.kind));
            label.setText(item.label);
            detail.setText(item.detail);
            return view;
        }

        private String kindLabel(String kind) {
            if (kind == null) {
                return "·";
            }
            switch (kind.toLowerCase(Locale.ROOT)) {
                case "method":
                    return "M";
                case "field":
                    return "F";
                case "class":
                case "interface":
                case "enum":
                    return "C";
                case "keyword":
                    return "K";
                case "variable":
                    return "V";
                case "package":
                    return "P";
                case "constructor":
                    return "N";
                default:
                    return "·";
            }
        }
    }

    private static final class Edit {
        final int offset;
        final String removed;
        final String inserted;
        final int selectionBeforeStart;
        final int selectionBeforeEnd;
        final int selectionAfterStart;
        final int selectionAfterEnd;

        Edit(int offset, String removed, String inserted, int selectionBeforeStart,
             int selectionBeforeEnd, int selectionAfterStart, int selectionAfterEnd) {
            this.offset = offset;
            this.removed = removed == null ? "" : removed;
            this.inserted = inserted == null ? "" : inserted;
            this.selectionBeforeStart = selectionBeforeStart;
            this.selectionBeforeEnd = selectionBeforeEnd;
            this.selectionAfterStart = selectionAfterStart;
            this.selectionAfterEnd = selectionAfterEnd;
        }

        int size() {
            return removed.length() + inserted.length();
        }
    }
}
