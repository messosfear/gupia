package dev.gupia.ide.project;

import java.io.File;

public final class ProjectEntry {
    public final File root;
    public final String name;
    public final ProjectType type;
    public final long modified;

    public ProjectEntry(File root, String name, ProjectType type, long modified) {
        this.root = root;
        this.name = name;
        this.type = type;
        this.modified = modified;
    }
}
