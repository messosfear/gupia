package dev.gupia.ide.toolchain;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs the classic dx dexer in-process. dx is used instead of d8 because it is
 * small, stable, and runs on the Android runtime without a full JVM.
 */
public final class DxDexer {

    private DxDexer() {
    }

    public static List<File> dex(ClassLoader loader, List<File> inputs, File outputDir,
                                 int minSdk, LineConsumer log) throws ToolException {
        if (!outputDir.exists() && !outputDir.mkdirs()) {
            throw new ToolException("Cannot create dex directory " + outputDir);
        }
        File[] old = outputDir.listFiles((dir, name) -> name.endsWith(".dex"));
        if (old != null) {
            for (File file : old) {
                file.delete();
            }
        }
        try {
            Class<?> contextClass = Class.forName(
                    "com.android.dx.command.dexer.DxContext", true, loader);
            Class<?> argumentsClass = Class.forName(
                    "com.android.dx.command.dexer.Main$Arguments", true, loader);
            Class<?> mainClass = Class.forName(
                    "com.android.dx.command.dexer.Main", true, loader);

            Constructor<?> contextConstructor = contextClass.getConstructor(
                    OutputStream.class, OutputStream.class);
            OutputStream sink = new LineOutputStream(log);
            Object context = contextConstructor.newInstance(sink, sink);

            Constructor<?> argumentsConstructor = argumentsClass.getConstructor(contextClass);
            Object arguments = argumentsConstructor.newInstance(context);
            set(argumentsClass, arguments, "outName", outputDir.getAbsolutePath());
            set(argumentsClass, arguments, "multiDex", true);
            set(argumentsClass, arguments, "minSdkVersion", Math.max(24, minSdk));
            set(argumentsClass, arguments, "forceJumbo", true);
            set(argumentsClass, arguments, "allowAllInterfaceMethodInvokes", true);
            set(argumentsClass, arguments, "warnings", true);
            set(argumentsClass, arguments, "verbose", false);
            set(argumentsClass, arguments, "debug", false);
            List<String> paths = new ArrayList<>();
            for (File input : inputs) {
                if (input != null && input.exists()) {
                    paths.add(input.getAbsolutePath());
                }
            }
            if (paths.isEmpty()) {
                throw new ToolException("No classes to dex");
            }
            set(argumentsClass, arguments, "fileNames", paths.toArray(new String[0]));
            Method makeOptions = argumentsClass.getMethod("makeOptionsObjects");
            makeOptions.invoke(arguments);
            Method run = mainClass.getMethod("run", argumentsClass);
            Object result = run.invoke(null, arguments);
            int code = result instanceof Integer ? (Integer) result : 0;
            if (code != 0) {
                throw new ToolException("dx failed with exit code " + code);
            }
            List<File> dexFiles = new ArrayList<>();
            File[] files = outputDir.listFiles((dir, name) -> name.endsWith(".dex"));
            if (files != null) {
                java.util.Arrays.sort(files);
                for (File file : files) {
                    dexFiles.add(file);
                }
            }
            if (dexFiles.isEmpty()) {
                throw new ToolException("dx produced no classes.dex");
            }
            return dexFiles;
        } catch (ClassNotFoundException e) {
            throw new ToolException("The bundled DEX compiler could not be loaded", e);
        } catch (NoClassDefFoundError e) {
            throw new ToolException("The bundled DEX compiler is incomplete: "
                    + e.getMessage(), e);
        } catch (ReflectiveOperationException e) {
            Throwable cause = e instanceof java.lang.reflect.InvocationTargetException
                    ? ((java.lang.reflect.InvocationTargetException) e).getCause() : e;
            throw new ToolException("DEX compilation failed: "
                    + (cause == null ? e.getMessage() : cause.getMessage()), cause);
        }
    }

    private static void set(Class<?> type, Object instance, String name, Object value)
            throws ReflectiveOperationException {
        Field field = type.getField(name);
        field.set(instance, value);
    }

    private static final class LineOutputStream extends OutputStream {
        private final LineConsumer consumer;
        private final StringBuilder buffer = new StringBuilder();

        LineOutputStream(LineConsumer consumer) {
            this.consumer = consumer;
        }

        @Override
        public void write(int b) {
            char c = (char) (b & 0xff);
            if (c == '\n') {
                if (consumer != null && buffer.length() > 0) {
                    consumer.line(buffer.toString());
                }
                buffer.setLength(0);
            } else if (c != '\r') {
                buffer.append(c);
            }
        }

        @Override
        public void write(byte[] bytes, int offset, int length) {
            String text = new String(bytes, offset, length, StandardCharsets.UTF_8);
            for (int i = 0; i < text.length(); i++) {
                write(text.charAt(i));
            }
        }
    }
}
