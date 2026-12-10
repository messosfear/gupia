package dev.gupia.ide.toolchain;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;

import dev.gupia.ide.util.FileUtils;

public final class ZipAligner {

    private ZipAligner() {
    }

    public static File align(BuildTools tools, File input, File output, LineConsumer log)
            throws IOException, ToolException {
        File zipalign = tools.zipalign();
        if (zipalign == null) {
            FileUtils.copyFile(input, output);
            if (log != null) {
                log.line("zipalign not bundled; APK is unsigned but unaligned");
            }
            return output;
        }
        int exit = NativeTool.run(zipalign, Arrays.asList("-f", "-p", "4",
                        input.getAbsolutePath(), output.getAbsolutePath()),
                input.getParentFile(), tools.nativeLibraryDir(), log, 5 * 60 * 1000L);
        if (exit != 0) {
            throw new ToolException("zipalign failed with exit code " + exit);
        }
        return output;
    }
}
