package dev.gupia.ide.plugin;

/** Receives syntax spans for one line or document. */
public interface HighlightSink {
    void span(int start, int end, TokenType type, TokenStyle style);
}
