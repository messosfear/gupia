package dev.gupia.ide.toolchain;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs a bundled native tool (aapt, zipalign) and streams its output. The
 * binaries live in the APK's native library directory, which is one of the few
 * places Android still allows an app to execute a file from.
 */
public final class NativeTool {

    private NativeTool() {
    }

    public static int run(File binary, List<String> arguments, File workingDir,
                          File nativeLibDir, LineConsumer output, long timeoutMs)
            throws IOException, ToolException {
        if (binary == null || !binary.isFile()) {
            throw new ToolException("Native tool is missing: " + binary);
        }
        if (!binary.canExecute() && !binary.setExecutable(true)) {
            throw new ToolException("Cannot make tool executable: " + binary);
        }
        List<String> command = new ArrayList<>();
        command.add(binary.getAbsolutePath());
        command.addAll(arguments);

        ProcessBuilder builder = new ProcessBuilder(command);
        if (workingDir != null) {
            builder.directory(workingDir);
        }
        builder.redirectErrorStream(true);
        Map<String, String> env = builder.environment();
        if (nativeLibDir != null) {
            env.put("LD_LIBRARY_PATH", nativeLibDir.getAbsolutePath());
        }
        env.put("TMPDIR", workingDir == null ? "/tmp" : workingDir.getAbsolutePath());

        Process process;
        try {
            process = builder.start();
        } catch (IOException e) {
            throw new ToolException("Cannot start " + binary.getName() + ": " + e.getMessage(), e);
        }

        final AtomicReference<String> readError = new AtomicReference<>();
        Thread reader = new Thread(() -> {
            try (BufferedReader in = new BufferedReader(new InputStreamReader(
                    process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = in.readLine()) != null) {
                    if (output != null) {
                        output.line(line);
                    }
                }
            } catch (IOException e) {
                readError.set(e.getMessage());
            }
        }, "gupia-tool-output");
        reader.setDaemon(true);
        reader.start();

        Timer timer = new Timer("gupia-tool-timeout", true);
        final boolean[] timedOut = {false};
        if (timeoutMs > 0) {
            timer.schedule(new TimerTask() {
                @Override
                public void run() {
                    timedOut[0] = true;
                    process.destroy();
                }
            }, timeoutMs);
        }
        int exit;
        try {
            exit = process.waitFor();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroy();
            throw new ToolException("Interrupted while running " + binary.getName(), e);
        } finally {
            timer.cancel();
        }
        try {
            reader.join(2000);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        if (timedOut[0]) {
            throw new ToolException(binary.getName() + " timed out");
        }
        if (readError.get() != null) {
            throw new ToolException("Cannot read " + binary.getName() + " output: "
                    + readError.get());
        }
        return exit;
    }
}
