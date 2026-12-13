package dev.gupia.ide.plugin;

import java.io.File;

public final class CompletionRequest {
    public final String text;
    public final int cursor;
    public final File file;
    public final File projectRoot;

    public CompletionRequest(String text, int cursor, File file, File projectRoot) {
        this.text = text;
        this.cursor = cursor;
        this.file = file;
        this.projectRoot = projectRoot;
    }
}
