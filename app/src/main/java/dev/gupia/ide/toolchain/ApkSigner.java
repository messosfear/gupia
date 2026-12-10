package dev.gupia.ide.toolchain;

import java.io.File;

import dev.gupia.ide.util.FileUtils;

public final class ApkSigner {

    private ApkSigner() {
    }

    public static File sign(File unsignedApk, File outputApk, SigningConfig config,
                            LineConsumer log) throws Exception {
        File v1 = new File(outputApk.getParentFile(), outputApk.getName() + ".v1");
        JarSigner.sign(unsignedApk, v1, config, log);
        try {
            ApkSignerV2.sign(v1, outputApk, config, log);
            v1.delete();
        } catch (Exception e) {
            if (log != null) {
                log.line("v2 signing failed, keeping v1 only: " + e.getMessage());
            }
            FileUtils.copyFile(v1, outputApk);
            v1.delete();
        }
        return outputApk;
    }
}
