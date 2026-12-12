package dev.gupia.ide.plugin;

import java.io.File;
import java.util.List;

/**
 * A language contribution. Implementations provide syntax highlighting and
 * optional completion for files they recognize.
 */
public interface LanguageSupport {
    String id();

    String label();

    boolean supports(File file);

    void highlight(String text, HighlightSink sink);

    default List<CompletionItem> complete(CompletionRequest request) {
        return java.util.Collections.emptyList();
    }
}
