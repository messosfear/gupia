package dev.gupia.ide.project;

/** Build types supported by the on-device pipeline. */
public enum BuildVariant {
    DEBUG("debug", "Debug", true),
    RELEASE("release", "Release", false);

    public final String id;
    public final String label;
    public final boolean debuggable;

    BuildVariant(String id, String label, boolean debuggable) {
        this.id = id;
        this.label = label;
        this.debuggable = debuggable;
    }

    public String apkSuffix() {
        return "-" + id + ".apk";
    }
}
