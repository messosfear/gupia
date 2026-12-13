package dev.gupia.ide.editor;

import android.os.Bundle;

import androidx.annotation.NonNull;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import dev.gupia.ide.plugin.CompletionItem;
import dev.gupia.ide.plugin.CompletionRequest;
import dev.gupia.ide.plugin.LanguageSupport;
import dev.gupia.ide.plugin.TokenStyle;
import dev.gupia.ide.plugin.TokenType;
import io.github.rosemoe.sora.lang.EmptyLanguage;
import io.github.rosemoe.sora.lang.analysis.AnalyzeManager;
import io.github.rosemoe.sora.lang.analysis.StyleReceiver;
import io.github.rosemoe.sora.lang.completion.CompletionHelper;
import io.github.rosemoe.sora.lang.completion.CompletionItemKind;
import io.github.rosemoe.sora.lang.completion.CompletionPublisher;
import io.github.rosemoe.sora.lang.completion.SimpleCompletionItem;
import io.github.rosemoe.sora.lang.styling.MappedSpans;
import io.github.rosemoe.sora.lang.styling.SpanFactory;
import io.github.rosemoe.sora.lang.styling.Styles;
import io.github.rosemoe.sora.lang.styling.TextStyle;
import io.github.rosemoe.sora.lang.util.BaseAnalyzeManager;
import io.github.rosemoe.sora.text.CharPosition;
import io.github.rosemoe.sora.text.ContentReference;
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme;

/**
 * Sora language adapter for the lightweight tokenizers used by the IDE and its
 * language plugins. The analyzer is intentionally simple: it rebuilds spans
 * after a change, which is fine for the file sizes this IDE targets.
 */
final class TokenLanguage extends EmptyLanguage {

    interface TokenProvider {
        void highlight(String text, SyntaxHighlighter.TokenSink sink);
    }

    private final Analyzer analyzer;
    private final LanguageSupport support;
    private final File file;
    private final File projectRoot;

    TokenLanguage(SyntaxHighlighter.Language language) {
        this((text, sink) -> SyntaxHighlighter.highlight(text, language, sink),
                null, null, null);
    }

    TokenLanguage(LanguageSupport support, File file, File projectRoot) {
        this((text, sink) -> support.highlight(text,
                (start, end, type, style) -> sink.span(start, end, type, style)),
                support, file, projectRoot);
    }

    private TokenLanguage(TokenProvider provider, LanguageSupport support,
                          File file, File projectRoot) {
        analyzer = new Analyzer(provider);
        this.support = support;
        this.file = file;
        this.projectRoot = projectRoot;
    }

    @NonNull
    @Override
    public AnalyzeManager getAnalyzeManager() {
        return analyzer;
    }

    @Override
    public void requireAutoComplete(@NonNull ContentReference content,
                                    @NonNull CharPosition position,
                                    @NonNull CompletionPublisher publisher,
                                    @NonNull Bundle extraArguments) {
        if (support == null || file == null) {
            return;
        }
        String text = content.getReference().toString();
        int offset = content.getCharIndex(position.line, position.column);
        String prefix = CompletionHelper.computePrefix(content, position,
                Character::isJavaIdentifierPart);
        List<CompletionItem> items = support.complete(
                new CompletionRequest(text, offset, file, projectRoot));
        for (CompletionItem item : items) {
            publisher.checkCancelled();
            String detail = item.detail == null ? "" : item.detail;
            publisher.addItem(new SimpleCompletionItem(item.label, detail,
                    prefix.length(), item.label).kind(kind(item.kind)));
        }
    }

    private static CompletionItemKind kind(String kind) {
        if (kind == null) {
            return CompletionItemKind.Identifier;
        }
        switch (kind) {
            case "keyword":
                return CompletionItemKind.Keyword;
            case "method":
            case "function":
                return CompletionItemKind.Method;
            case "field":
                return CompletionItemKind.Field;
            case "variable":
                return CompletionItemKind.Variable;
            case "class":
            case "interface":
                return CompletionItemKind.Class;
            case "package":
                return CompletionItemKind.Module;
            default:
                return CompletionItemKind.Identifier;
        }
    }

    private static final class Analyzer extends BaseAnalyzeManager {

        private final TokenProvider provider;

        private Analyzer(TokenProvider provider) {
            this.provider = provider;
        }

        @Override
        public void insert(@NonNull CharPosition start, @NonNull CharPosition end,
                           @NonNull CharSequence insertedContent) {
            rerun();
        }

        @Override
        public void delete(@NonNull CharPosition start, @NonNull CharPosition end,
                           @NonNull CharSequence deletedContent) {
            rerun();
        }

        @Override
        public void rerun() {
            ContentReference content = getContentRef();
            StyleReceiver receiver = getReceiver();
            if (content == null || receiver == null) {
                return;
            }
            int lineCount = content.getLineCount();
            List<List<Segment>> lines = new ArrayList<>(lineCount);
            for (int i = 0; i < lineCount; i++) {
                lines.add(new ArrayList<>());
            }
            String text = content.getReference().toString();
            provider.highlight(text, (start, end, type, style) ->
                    addSegments(content, lines, start, end, type, style));

            MappedSpans.Builder builder = new MappedSpans.Builder(lineCount);
            for (int line = 0; line < lineCount; line++) {
                List<Segment> segments = lines.get(line);
                segments.sort(Comparator.comparingInt(segment -> segment.start));
                int lineLength = content.getColumnCount(line);
                int cursor = 0;
                if (segments.isEmpty() || segments.get(0).start > 0) {
                    builder.add(line, SpanFactory.obtainNoExt(0, plainStyle()));
                }
                for (int i = 0; i < segments.size(); i++) {
                    Segment segment = segments.get(i);
                    if (segment.start < cursor) {
                        continue;
                    }
                    builder.add(line, SpanFactory.obtainNoExt(segment.start,
                            style(segment.type, segment.style)));
                    cursor = segment.end;
                    boolean nextStartsHere = i + 1 < segments.size()
                            && segments.get(i + 1).start == segment.end;
                    if (cursor < lineLength && !nextStartsHere) {
                        builder.add(line, SpanFactory.obtainNoExt(cursor, plainStyle()));
                    }
                }
            }
            builder.determine(lineCount - 1);
            Styles styles = new Styles(builder.build());
            styles.finishBuilding();
            receiver.setStyles(this, styles);
        }

        private static void addSegments(ContentReference content,
                                        List<List<Segment>> lines,
                                        int start, int end,
                                        TokenType type, TokenStyle style) {
            if (start >= end) {
                return;
            }
            CharPosition first = content.getCharPosition(start);
            CharPosition last = content.getCharPosition(end);
            if (first.line == last.line) {
                lines.get(first.line).add(new Segment(first.column, last.column, type, style));
                return;
            }
            int firstEnd = content.getColumnCount(first.line);
            lines.get(first.line).add(new Segment(first.column, firstEnd, type, style));
            for (int line = first.line + 1; line < last.line; line++) {
                lines.get(line).add(new Segment(0, content.getColumnCount(line), type, style));
            }
            if (last.column > 0) {
                lines.get(last.line).add(new Segment(0, last.column, type, style));
            }
        }

        private static long plainStyle() {
            return TextStyle.makeStyle(EditorColorScheme.TEXT_NORMAL);
        }

        private static long style(TokenType type, TokenStyle style) {
            boolean bold = style == TokenStyle.BOLD || style == TokenStyle.BOLD_ITALIC;
            boolean italic = style == TokenStyle.ITALIC || style == TokenStyle.BOLD_ITALIC;
            return TextStyle.makeStyle(color(type), 0, bold, italic, false);
        }

        private static int color(TokenType type) {
            switch (type) {
                case KEYWORD:
                    return EditorColorScheme.KEYWORD;
                case STRING:
                case NUMBER:
                    return EditorColorScheme.LITERAL;
                case COMMENT:
                    return EditorColorScheme.COMMENT;
                case ANNOTATION:
                    return EditorColorScheme.ANNOTATION;
                case TYPE:
                    return EditorColorScheme.IDENTIFIER_NAME;
                case TAG:
                    return EditorColorScheme.HTML_TAG;
                case ATTRIBUTE:
                case KEY:
                    return EditorColorScheme.ATTRIBUTE_NAME;
                default:
                    return EditorColorScheme.TEXT_NORMAL;
            }
        }
    }

    private static final class Segment {
        final int start;
        final int end;
        final TokenType type;
        final TokenStyle style;

        Segment(int start, int end, TokenType type, TokenStyle style) {
            this.start = start;
            this.end = end;
            this.type = type;
            this.style = style;
        }
    }
}
