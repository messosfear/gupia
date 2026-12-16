package dev.gupia.ide.lang;

public final class JavaCompletion {
    public final String label;
    public final String detail;
    public final String kind;
    public final String importName;

    public JavaCompletion(String label, String detail, String kind) {
        this(label, detail, kind, null);
    }

    public JavaCompletion(String label, String detail, String kind, String importName) {
        this.label = label;
        this.detail = detail;
        this.kind = kind;
        this.importName = importName;
    }

    @Override
    public String toString() {
        return label;
    }
}
