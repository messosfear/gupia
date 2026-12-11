package dev.gupia.ide.build;

public class BuildCancelledException extends Exception {
    public BuildCancelledException() {
        super("Build cancelled");
    }
}
