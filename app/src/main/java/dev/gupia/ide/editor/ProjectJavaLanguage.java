package dev.gupia.ide.editor;

import android.os.Bundle;

import androidx.annotation.NonNull;

import java.io.File;
import java.util.List;

import dev.gupia.ide.lang.JavaCompletion;
import dev.gupia.ide.lang.JavaLanguageServer;
import io.github.rosemoe.sora.lang.completion.CompletionHelper;
import io.github.rosemoe.sora.lang.completion.CompletionItemKind;
import io.github.rosemoe.sora.lang.completion.CompletionPublisher;
import io.github.rosemoe.sora.lang.completion.SimpleCompletionItem;
import io.github.rosemoe.sora.langs.java.JavaLanguage;
import io.github.rosemoe.sora.text.CharPosition;
import io.github.rosemoe.sora.text.ContentReference;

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
            publisher.addItem(new SimpleCompletionItem(completion.label, detail,
                    prefix.length(), completion.label).kind(kind(completion.kind)));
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
