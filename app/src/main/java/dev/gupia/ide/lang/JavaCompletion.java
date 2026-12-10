package dev.gupia.ide.lang;

public final class JavaCompletion {
    public final String label;
    public final String detail;
    public final String kind;

    public JavaCompletion(String label, String detail, String kind) {
        this.label = label;
        this.detail = detail;
        this.kind = kind;
    }

    @Override
    public String toString() {
        return label;
    }
}
