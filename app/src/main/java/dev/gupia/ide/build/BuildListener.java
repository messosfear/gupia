package dev.gupia.ide.build;

import java.io.File;

public interface BuildListener {
    void onLog(String line);

    void onStep(String name, int percent);

    void onSuccess(File apk, String summary);

    void onFailure(Exception error);
}
