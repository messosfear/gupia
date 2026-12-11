package dev.gupia.ide.toolchain;

import java.io.File;

import dev.gupia.ide.util.FileUtils;

public final class ApkSigner {

    private ApkSigner() {
    }

    public static File sign(File unsignedApk, File outputApk, SigningConfig config,
                            BuildTools tools, LineConsumer log) throws Exception {
        File v1 = new File(outputApk.getParentFile(), outputApk.getName() + ".v1");
        File aligned = new File(outputApk.getParentFile(), outputApk.getName() + ".aligned");
        JarSigner.sign(unsignedApk, v1, config, log);
        try {
            ZipAligner.align(tools, v1, aligned, log);
        } catch (Exception e) {
            v1.delete();
            throw e;
        }
        try {
            ApkSignerV2.sign(aligned, outputApk, config, log);
        } catch (Exception e) {
            if (log != null) {
                log.line("v2 signing failed, keeping aligned v1: " + e.getMessage());
            }
            FileUtils.copyFile(aligned, outputApk);
        } finally {
            v1.delete();
            aligned.delete();
        }
        return outputApk;
    }
}
