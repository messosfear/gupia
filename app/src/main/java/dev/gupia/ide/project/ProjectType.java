package dev.gupia.ide.project;

public enum ProjectType {
    GRADLE("Gradle"),
    ECLIPSE("Eclipse");

    public final String label;

    ProjectType(String label) {
        this.label = label;
    }
}
