package dev.gupia.ide.editor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.Spannable;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.appcompat.widget.AppCompatEditText;
import androidx.core.content.ContextCompat;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

import dev.gupia.ide.R;
import dev.gupia.ide.lang.JavaCompletion;
import dev.gupia.ide.lang.JavaLanguageServer;
import dev.gupia.ide.util.FileUtils;

/**
 * A plain EditText with the pieces an IDE editor needs: a line-number gutter,
 * syntax colors, completion popup, find/replace and a small undo history.
 */
public final class CodeEditorView extends AppCompatEditText {

    public interface Listener {
        void onModifiedChanged(boolean modified);

        void onCursorChanged(int line, int column);

        void onSaveRequested();
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Paint gutterPaint = new Paint();
    private final Paint dividerPaint = new Paint();
    private final Paint numberPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint();
    private final SyntaxHighlighter.Colors colors = new SyntaxHighlighter.Colors();
    private final Deque<EditState> undoStack = new ArrayDeque<>();
    private final Deque<EditState> redoStack = new ArrayDeque<>();

    private File file;
    private SyntaxHighlighter.Language language = SyntaxHighlighter.Language.TEXT;
    private JavaLanguageServer languageServer;
    private Listener listener;
    private boolean modified;
    private boolean suppress;
    private boolean showLineNumbers = true;
    private int fontSizeSp = 14;
    private EditState pendingUndo;
    private PopupWindow completionPopup;
    private ListView completionList;
    private int completionStart;

    private final Runnable highlightRunnable = this::highlightNow;
    private final Runnable completionRunnable = this::showCompletions;

    public CodeEditorView(Context context) {
        super(context);
        init();
    }

    public CodeEditorView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setTypeface(Typeface.MONOSPACE);
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, fontSizeSp);
        setTextColor(color(R.color.gupia_text));
        setHintTextColor(color(R.color.gupia_text_dim));
        setBackgroundColor(color(R.color.gupia_bg));
        setGravity(Gravity.TOP | Gravity.START);
        setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_ACTION_NONE);
        setHorizontallyScrolling(true);
        setVerticalScrollBarEnabled(true);
        setHorizontalScrollBarEnabled(true);
        setTextIsSelectable(true);
        setIncludeFontPadding(false);

        gutterPaint.setColor(color(R.color.gupia_gutter));
        dividerPaint.setColor(color(R.color.gupia_surface_high));
        numberPaint.setColor(color(R.color.gupia_text_dim));
        numberPaint.setTextSize(getTextSize());
        numberPaint.setTypeface(Typeface.MONOSPACE);
        linePaint.setColor(color(R.color.gupia_line_highlight));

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

        updatePadding();
        addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                if (!suppress) {
                    pendingUndo = new EditState(s.toString(), getSelectionStart(),
                            getSelectionEnd());
                }
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (suppress) {
                    return;
                }
                if (pendingUndo != null) {
                    undoStack.push(pendingUndo);
                    while (undoStack.size() > 100) {
                        undoStack.removeLast();
                    }
                    redoStack.clear();
                    pendingUndo = null;
                }
                if (!modified) {
                    modified = true;
                    if (listener != null) {
                        listener.onModifiedChanged(true);
                    }
                }
                updatePadding();
                handler.removeCallbacks(highlightRunnable);
                handler.postDelayed(highlightRunnable, 120);
                if (language == SyntaxHighlighter.Language.JAVA && languageServer != null) {
                    handler.removeCallbacks(completionRunnable);
                    handler.postDelayed(completionRunnable, 380);
                }
                invalidate();
            }
        });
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

    public void setFile(File file) throws IOException {
        this.file = file;
        setLanguageFor(file);
        suppress = true;
        setText(FileUtils.readText(file));
        suppress = false;
        setSelection(0);
        setModified(false);
        clearUndo();
        updatePadding();
        highlightNow();
        if (listener != null) {
            listener.onCursorChanged(getCursorLine(), getCursorColumn());
        }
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
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, fontSizeSp);
        numberPaint.setTextSize(getTextSize());
        updatePadding();
        invalidate();
    }

    public void setShowLineNumbers(boolean value) {
        showLineNumbers = value;
        updatePadding();
        invalidate();
    }

    private void updatePadding() {
        int gutter = showLineNumbers ? gutterWidth() : dp(6);
        setPadding(gutter + dp(8), dp(8), dp(8), dp(8));
    }

    private int gutterWidth() {
        int digits = Math.max(2, String.valueOf(Math.max(1, getLineCount())).length());
        return dp(10) + digits * (int) numberPaint.measureText("9") + dp(8);
    }

    private void setLanguageFor(File file) {
        String ext = FileUtils.extension(file.getName());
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

    public String languageLabel() {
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

    private void highlightNow() {
        Editable editable = getText();
        if (editable == null || editable.length() > 350000) {
            return;
        }
        int start = getSelectionStart();
        int end = getSelectionEnd();
        suppress = true;
        for (ForegroundColorSpan span : editable.getSpans(0, editable.length(),
                ForegroundColorSpan.class)) {
            editable.removeSpan(span);
        }
        for (StyleSpan span : editable.getSpans(0, editable.length(), StyleSpan.class)) {
            editable.removeSpan(span);
        }
        SyntaxHighlighter.highlight(editable.toString(), language, colors,
                (spanStart, spanEnd, color, style) -> {
                    if (spanStart >= spanEnd || spanEnd > editable.length()) {
                        return;
                    }
                    editable.setSpan(new ForegroundColorSpan(color), spanStart, spanEnd,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    if (style != Typeface.NORMAL) {
                        editable.setSpan(new StyleSpan(style), spanStart, spanEnd,
                                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                });
        if (start >= 0 && end <= editable.length()) {
            setSelection(start, end);
        }
        suppress = false;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (showLineNumbers) {
            int gutter = gutterWidth();
            canvas.drawRect(0, 0, gutter, getHeight(), gutterPaint);
            canvas.drawRect(gutter - 1, 0, gutter, getHeight(), dividerPaint);
            android.text.Layout layout = getLayout();
            if (layout != null) {
                int top = getExtendedPaddingTop();
                int scrollY = getScrollY();
                int first = Math.max(0, layout.getLineForVertical(
                        Math.max(0, scrollY - top)));
                int last = Math.min(layout.getLineCount() - 1,
                        layout.getLineForVertical(scrollY + getHeight()));
                int cursor = getSelectionStart();
                if (cursor >= 0 && cursor <= length()) {
                    int current = layout.getLineForOffset(cursor);
                    int lineTop = top + layout.getLineTop(current) - scrollY;
                    int lineBottom = top + layout.getLineBottom(current) - scrollY;
                    canvas.drawRect(gutter, lineTop, getWidth(), lineBottom, linePaint);
                }
                for (int i = first; i <= last; i++) {
                    int baseline = top + layout.getLineBaseline(i) - scrollY;
                    String number = String.valueOf(i + 1);
                    float x = gutter - dp(8) - numberPaint.measureText(number);
                    canvas.drawText(number, x, baseline, numberPaint);
                }
            }
        }
        super.onDraw(canvas);
    }

    @Override
    protected void onScrollChanged(int l, int t, int oldl, int oldt) {
        super.onScrollChanged(l, t, oldl, oldt);
        invalidate();
        if (completionPopup != null) {
            dismissCompletion();
        }
    }

    @Override
    protected void onSelectionChanged(int selStart, int selEnd) {
        super.onSelectionChanged(selStart, selEnd);
        if (listener != null && getLayout() != null) {
            listener.onCursorChanged(getCursorLine(), getCursorColumn());
        }
        invalidate();
    }

    public int getCursorLine() {
        android.text.Layout layout = getLayout();
        if (layout == null) {
            return 1;
        }
        return layout.getLineForOffset(Math.max(0, getSelectionStart())) + 1;
    }

    public int getCursorColumn() {
        android.text.Layout layout = getLayout();
        if (layout == null) {
            return 1;
        }
        int offset = Math.max(0, getSelectionStart());
        int line = layout.getLineForOffset(offset);
        return offset - layout.getLineStart(line) + 1;
    }

    public void requestCompletion() {
        handler.removeCallbacks(completionRunnable);
        showCompletions();
    }

    private void showCompletions() {
        if (language != SyntaxHighlighter.Language.JAVA || languageServer == null || file == null) {
            return;
        }
        String text = getText().toString();
        int cursor = getSelectionStart();
        if (cursor < 0 || cursor > text.length()) {
            return;
        }
        List<JavaCompletion> items = languageServer.complete(text, cursor, file);
        if (items.isEmpty()) {
            dismissCompletion();
            return;
        }
        String prefix = prefixAt(text, cursor);
        if (prefix.isEmpty()) {
            return;
        }
        completionStart = cursor - prefix.length();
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
        completionList.setOnItemClickListener((parent, view, position, id) -> {
            JavaCompletion item = items.get(position);
            Editable editable = getText();
            int end = getSelectionStart();
            if (completionStart <= end && end <= editable.length()) {
                editable.replace(completionStart, end, item.label);
                setSelection(completionStart + item.label.length());
            }
            dismissCompletion();
        });

        android.text.Layout layout = getLayout();
        int[] location = new int[2];
        getLocationOnScreen(location);
        int x;
        int y;
        if (layout != null) {
            int line = layout.getLineForOffset(cursor);
            x = (int) layout.getPrimaryHorizontal(cursor) + getTotalPaddingLeft() - getScrollX();
            y = layout.getLineBottom(line) + getExtendedPaddingTop() - getScrollY();
        } else {
            x = getTotalPaddingLeft();
            y = getTotalPaddingTop();
        }
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int screenHeight = getResources().getDisplayMetrics().heightPixels;
        int absoluteX = Math.max(dp(4), Math.min(location[0] + x, screenWidth - dp(314)));
        int absoluteY = location[1] + y;
        if (absoluteY + height > screenHeight) {
            absoluteY = Math.max(dp(4), location[1] + y - height - getLineHeight());
        }
        completionPopup.showAtLocation(this, Gravity.TOP | Gravity.START, absoluteX, absoluteY);
    }

    private void dismissCompletion() {
        if (completionPopup != null) {
            completionPopup.dismiss();
            completionPopup = null;
        }
    }

    private String prefixAt(String text, int cursor) {
        int start = cursor;
        while (start > 0) {
            char c = text.charAt(start - 1);
            if (Character.isLetterOrDigit(c) || c == '_' || c == '$' || c == '.') {
                start--;
            } else {
                break;
            }
        }
        return text.substring(start, cursor);
    }

    public boolean findNext(String query, boolean backwards) {
        if (query == null || query.isEmpty()) {
            return false;
        }
        String text = getText().toString();
        int start = backwards ? getSelectionStart() - 1 : getSelectionEnd();
        int index;
        if (backwards) {
            index = start >= 0 ? text.lastIndexOf(query, start) : -1;
            if (index < 0) {
                index = text.lastIndexOf(query);
            }
        } else {
            index = start <= text.length() ? text.indexOf(query, start) : -1;
            if (index < 0) {
                index = text.indexOf(query);
            }
        }
        if (index < 0) {
            return false;
        }
        setSelection(index, index + query.length());
        highlightFind(query);
        return true;
    }

    public int replaceCurrent(String query, String replacement) {
        if (query == null || query.isEmpty()) {
            return 0;
        }
        int start = getSelectionStart();
        int end = getSelectionEnd();
        String selected = getText().subSequence(Math.max(0, start), Math.max(0, end)).toString();
        if (!selected.equals(query)) {
            if (!findNext(query, false)) {
                return 0;
            }
            start = getSelectionStart();
            end = getSelectionEnd();
        }
        getText().replace(start, end, replacement == null ? "" : replacement);
        setSelection(start + (replacement == null ? 0 : replacement.length()));
        highlightFind(query);
        return 1;
    }

    public int replaceAll(String query, String replacement) {
        if (query == null || query.isEmpty()) {
            return 0;
        }
        String text = getText().toString();
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(query, index)) >= 0) {
            count++;
            index += query.length();
        }
        if (count > 0) {
            String result = text.replace(query, replacement == null ? "" : replacement);
            suppress = true;
            setText(result);
            suppress = false;
            setModified(true);
            highlightNow();
        }
        return count;
    }

    public void highlightFind(String query) {
        Editable editable = getText();
        for (FindSpan span : editable.getSpans(0, editable.length(), FindSpan.class)) {
            editable.removeSpan(span);
        }
        if (query == null || query.isEmpty()) {
            return;
        }
        int index = 0;
        int count = 0;
        while ((index = editable.toString().indexOf(query, index)) >= 0 && count < 1000) {
            editable.setSpan(new FindSpan(color(R.color.gupia_selection)), index,
                    index + query.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            index += query.length();
            count++;
        }
    }

    public void undo() {
        if (undoStack.isEmpty()) {
            return;
        }
        redoStack.push(new EditState(getText().toString(), getSelectionStart(),
                getSelectionEnd()));
        applyState(undoStack.pop());
    }

    public void redo() {
        if (redoStack.isEmpty()) {
            return;
        }
        undoStack.push(new EditState(getText().toString(), getSelectionStart(),
                getSelectionEnd()));
        applyState(redoStack.pop());
    }

    private void applyState(EditState state) {
        suppress = true;
        setText(state.text);
        setSelection(Math.min(state.start, length()), Math.min(state.end, length()));
        suppress = false;
        setModified(true);
        updatePadding();
        highlightNow();
    }

    private void clearUndo() {
        undoStack.clear();
        redoStack.clear();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (event.isCtrlPressed() && keyCode == KeyEvent.KEYCODE_SPACE) {
            requestCompletion();
            return true;
        }
        if (event.isCtrlPressed() && keyCode == KeyEvent.KEYCODE_S) {
            if (listener != null) {
                listener.onSaveRequested();
            }
            return true;
        }
        if (completionPopup != null) {
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                dismissCompletion();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                int next = Math.min(completionList.getCount() - 1,
                        completionList.getSelectedItemPosition() + 1);
                completionList.setSelection(next);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                int previous = Math.max(0, completionList.getSelectedItemPosition() - 1);
                completionList.setSelection(previous);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_ENTER) {
                int position = completionList.getSelectedItemPosition();
                if (position >= 0) {
                    completionList.performItemClick(
                            completionList.getChildAt(position), position,
                            completionList.getItemIdAtPosition(position));
                    return true;
                }
            }
        }
        if (keyCode == KeyEvent.KEYCODE_TAB && getSelectionStart() == getSelectionEnd()) {
            int cursor = getSelectionStart();
            getText().replace(cursor, cursor, "    ");
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_ENTER && getSelectionStart() == getSelectionEnd()) {
            int cursor = getSelectionStart();
            String text = getText().toString();
            int lineStart = text.lastIndexOf('\n', Math.max(0, cursor - 1)) + 1;
            StringBuilder indent = new StringBuilder();
            for (int i = lineStart; i < text.length() && (text.charAt(i) == ' '
                    || text.charAt(i) == '\t'); i++) {
                indent.append(text.charAt(i));
            }
            String insert = "\n" + indent;
            if (cursor > 0 && text.charAt(cursor - 1) == '{') {
                insert += "    ";
            }
            getText().replace(cursor, cursor, insert);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacks(highlightRunnable);
        handler.removeCallbacks(completionRunnable);
        dismissCompletion();
        super.onDetachedFromWindow();
    }

    private int dp(int value) {
        return Math.round(android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics()));
    }

    private final class CompletionAdapter extends BaseAdapter {
        private final List<JavaCompletion> items;

        CompletionAdapter(List<JavaCompletion> items) {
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
            JavaCompletion item = items.get(position);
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

    private static final class EditState {
        final String text;
        final int start;
        final int end;

        EditState(String text, int start, int end) {
            this.text = text;
            this.start = Math.max(0, start);
            this.end = Math.max(0, end);
        }
    }

    private static final class FindSpan extends BackgroundColorSpan {
        FindSpan(int color) {
            super(color);
        }
    }
}
