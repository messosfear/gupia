package dev.gupia.ide.editor;

import android.os.Bundle;

import androidx.annotation.NonNull;

import java.io.File;
import java.util.List;

import dev.gupia.ide.lang.JavaCompletion;
import dev.gupia.ide.lang.JavaImportEdit;
import dev.gupia.ide.lang.JavaLanguageServer;
import io.github.rosemoe.sora.lang.completion.CompletionHelper;
import io.github.rosemoe.sora.lang.completion.CompletionItemKind;
import io.github.rosemoe.sora.lang.completion.CompletionPublisher;
import io.github.rosemoe.sora.lang.completion.SimpleCompletionItem;
import io.github.rosemoe.sora.langs.java.JavaLanguage;
import io.github.rosemoe.sora.text.CharPosition;
import io.github.rosemoe.sora.text.Content;
import io.github.rosemoe.sora.text.ContentReference;
import io.github.rosemoe.sora.widget.CodeEditor;

/** Java highlighting plus project-aware completion from JavaLanguageServer. */
final class ProjectJavaLanguage extends JavaLanguage {

    private final JavaLanguageServer server;
    private final File file;

    ProjectJavaLanguage(JavaLanguageServer server, File file) {
        this.server = server;
        this.file = file;
    }

    @Override
    public void requireAutoComplete(@NonNull ContentReference content,
                                    @NonNull CharPosition position,
                                    @NonNull CompletionPublisher publisher,
                                    @NonNull Bundle extraArguments) {
        super.requireAutoComplete(content, position, publisher, extraArguments);
        if (server == null || file == null) {
            return;
        }
        String text = content.getReference().toString();
        int offset = content.getCharIndex(position.line, position.column);
        List<JavaCompletion> completions = server.complete(text, offset, file);
        String prefix = CompletionHelper.computePrefix(content, position,
                Character::isJavaIdentifierPart);
        for (JavaCompletion completion : completions) {
            publisher.checkCancelled();
            String detail = completion.detail == null ? "" : completion.detail;
            if (completion.importName != null && !completion.importName.isEmpty()) {
                publisher.addItem(new ImportCompletionItem(completion.label, detail,
                        prefix.length(), completion.label, completion.importName)
                        .kind(kind(completion.kind)));
            } else {
                publisher.addItem(new SimpleCompletionItem(completion.label, detail,
                        prefix.length(), completion.label).kind(kind(completion.kind)));
            }
        }
    }

    private static final class ImportCompletionItem extends SimpleCompletionItem {
        private final String importName;

        ImportCompletionItem(CharSequence label, CharSequence desc, int prefixLength,
                             String commitText, String importName) {
            super(label, desc, prefixLength, commitText);
            this.importName = importName;
        }

        @Override
        public void performCompletion(@NonNull CodeEditor editor, @NonNull Content text,
                                      int line, int column) {
            String source = text.toString();
            if (!JavaImportEdit.needsImport(source, importName)) {
                super.performCompletion(editor, text, line, column);
                return;
            }
            JavaImportEdit.Insertion insertion = JavaImportEdit.insertion(source, importName);
            int lineDelta = 0;
            if (insertion.line < line) {
                lineDelta = insertion.linesAdded();
            } else if (insertion.line == line && !insertion.text.startsWith("\n")
                    && insertion.column <= column) {
                lineDelta = insertion.linesAdded();
            }
            super.performCompletion(editor, text, line, column);
            text.insert(insertion.line, insertion.column, insertion.text);
            editor.setSelection(line + lineDelta,
                    column - prefixLength + commitText.length());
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
                return CompletionItemKind.Method;
            case "field":
                return CompletionItemKind.Field;
            case "variable":
                return CompletionItemKind.Variable;
            case "class":
                return CompletionItemKind.Class;
            case "package":
                return CompletionItemKind.Module;
            default:
                return CompletionItemKind.Identifier;
        }
    }
}
