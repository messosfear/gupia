package dev.gupia.ide.toolchain;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Runs D8 in-process for builds that skip shrinking. D8 shares the bundled R8
 * archive, so it has the same Android 8.0 runtime requirement.
 */
public final class D8Dexer {

    private static final String D8_CLASS = "com.android.tools.r8.D8";
    private static final String D8_COMMAND_CLASS = "com.android.tools.r8.D8Command";
    private static final String DIAGNOSTICS_CLASS = "com.android.tools.r8.DiagnosticsHandler";
    private static final String COMPILATION_MODE_CLASS = "com.android.tools.r8.CompilationMode";
    private static final String OUTPUT_MODE_CLASS = "com.android.tools.r8.OutputMode";

    private D8Dexer() {
    }

    public static List<File> dex(ClassLoader loader, File androidJar, List<File> inputs,
                                 File outputDir, int minSdk, LineConsumer log) throws ToolException {
        if (androidJar == null || !androidJar.isFile()) {
            throw new ToolException("android.jar is missing; D8 cannot dex this project");
        }
        if (!outputDir.exists() && !outputDir.mkdirs()) {
            throw new ToolException("Cannot create dex directory " + outputDir);
        }
        deleteOldDex(outputDir);
        try {
            Class<?> diagnosticsClass = Class.forName(DIAGNOSTICS_CLASS, true, loader);
            Class<?> commandClass = Class.forName(D8_COMMAND_CLASS, true, loader);
            Class<?> d8Class = Class.forName(D8_CLASS, true, loader);
            Class<?> modeClass = Class.forName(COMPILATION_MODE_CLASS, true, loader);
            Class<?> outputModeClass = Class.forName(OUTPUT_MODE_CLASS, true, loader);

            Object diagnostics = R8Dexer.diagnostics(diagnosticsClass, log);
            Object builder = commandClass.getMethod("builder", diagnosticsClass)
                    .invoke(null, diagnostics);
            Object release = Enum.valueOf((Class) modeClass, "RELEASE");
            Object dexIndexed = Enum.valueOf((Class) outputModeClass, "DexIndexed");

            call(builder, "setMode", new Class<?>[]{modeClass}, release);
            call(builder, "setMinApiLevel", new Class<?>[]{int.class}, Math.max(24, minSdk));
            List<Path> program = R8Dexer.programFiles(inputs, outputDir);
            if (program.isEmpty()) {
                throw new ToolException("No classes to dex");
            }
            call(builder, "addProgramFiles", new Class<?>[]{Collection.class}, program);
            call(builder, "addLibraryFiles", new Class<?>[]{Collection.class},
                    Collections.singletonList(androidJar.toPath()));
            call(builder, "setOutput", new Class<?>[]{Path.class, outputModeClass},
                    outputDir.toPath(), dexIndexed);

            Object command = call(builder, "build", new Class<?>[0]);
            Method run = d8Class.getMethod("run", commandClass);
            run.invoke(null, command);

            List<File> dexFiles = dexFiles(outputDir);
            if (dexFiles.isEmpty()) {
                throw new ToolException("D8 produced no dex files");
            }
            return dexFiles;
        } catch (IOException e) {
            throw new ToolException("D8 input preparation failed: " + e.getMessage(), e);
        } catch (ClassNotFoundException e) {
            throw new ToolException("The bundled D8 dexer could not be loaded", e);
        } catch (NoClassDefFoundError e) {
            throw new ToolException("The bundled D8 dexer is incomplete: " + e.getMessage(), e);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new ToolException("D8 dexing failed: " + cause.getMessage(), cause);
        } catch (ReflectiveOperationException e) {
            throw new ToolException("D8 dexing failed: " + e.getMessage(), e);
        }
    }

    private static Object call(Object target, String name, Class<?>[] types, Object... args)
            throws ReflectiveOperationException {
        return target.getClass().getMethod(name, types).invoke(target, args);
    }

    private static void deleteOldDex(File outputDir) {
        File[] old = outputDir.listFiles((dir, name) -> name.endsWith(".dex"));
        if (old != null) {
            for (File file : old) {
                file.delete();
            }
        }
    }

    private static List<File> dexFiles(File outputDir) {
        List<File> result = new ArrayList<>();
        File[] files = outputDir.listFiles((dir, name) -> name.endsWith(".dex"));
        if (files != null) {
            java.util.Arrays.sort(files);
            Collections.addAll(result, files);
        }
        return result;
    }
}
