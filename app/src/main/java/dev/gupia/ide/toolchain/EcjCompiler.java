package dev.gupia.ide.toolchain;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.Writer;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Drives the Eclipse Java compiler (ECJ) in-process. ECJ is packaged as a dex
 * archive and loaded with a DexClassLoader; no javac or JVM is required.
 */
public final class EcjCompiler {

    private EcjCompiler() {
    }

    public static boolean compile(ClassLoader loader, File androidJar, File lambdaStubs,
                                  List<File> classpath, List<File> sources, File classesDir,
                                  int javaLevel, boolean proceedOnError, String extraFlags,
                                  LineConsumer log) throws ToolException {
        if (!classesDir.exists() && !classesDir.mkdirs()) {
            throw new ToolException("Cannot create classes directory " + classesDir);
        }
        if (sources.isEmpty()) {
            throw new ToolException("No Java sources to compile");
        }
        int level = javaLevel >= 8 ? 8 : 7;
        String version = level == 8 ? "1.8" : "1.7";

        StringBuilder bootClasspath = new StringBuilder(androidJar.getAbsolutePath());
        if (level == 8 && lambdaStubs != null && lambdaStubs.isFile()) {
            bootClasspath.append(File.pathSeparator).append(lambdaStubs.getAbsolutePath());
        }

        List<String> arguments = new ArrayList<>();
        arguments.add("-source");
        arguments.add(version);
        arguments.add("-target");
        arguments.add(version);
        arguments.add("-bootclasspath");
        arguments.add(bootClasspath.toString());
        arguments.add("-d");
        arguments.add(classesDir.getAbsolutePath());
        arguments.add("-encoding");
        arguments.add("UTF-8");
        arguments.add("-proc:none");
        arguments.add("-g");
        if (proceedOnError) {
            arguments.add("-proceedOnError");
        }
        if (!classpath.isEmpty()) {
            StringBuilder cp = new StringBuilder();
            for (File file : classpath) {
                if (file == null || !file.exists()) {
                    continue;
                }
                if (cp.length() > 0) {
                    cp.append(File.pathSeparator);
                }
                cp.append(file.getAbsolutePath());
            }
            if (cp.length() > 0) {
                arguments.add("-classpath");
                arguments.add(cp.toString());
            }
        }
        arguments.addAll(parseFlags(extraFlags));
        for (File source : sources) {
            arguments.add(source.getAbsolutePath());
        }

        try {
            Class<?> mainClass = Class.forName(
                    "org.eclipse.jdt.internal.compiler.batch.Main", true, loader);
            Constructor<?> constructor = mainClass.getConstructor(
                    PrintWriter.class, PrintWriter.class, boolean.class);
            LineWriter lineWriter = new LineWriter(log);
            PrintWriter writer = new PrintWriter(lineWriter, true);
            Object main = constructor.newInstance(writer, writer, false);
            Method compile = mainClass.getMethod("compile", String[].class);
            Object result = compile.invoke(main, (Object) arguments.toArray(new String[0]));
            writer.flush();
            return Boolean.TRUE.equals(result);
        } catch (ClassNotFoundException e) {
            throw new ToolException("The bundled Java compiler could not be loaded", e);
        } catch (NoClassDefFoundError e) {
            logStackTrace(e, log);
            throw new ToolException("The bundled Java compiler is incomplete: "
                    + e.getMessage(), e);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause != null) {
                logStackTrace(cause, log);
            }
            throw new ToolException("Java compilation failed: "
                    + (cause == null ? e.getMessage() : cause.getMessage()), cause);
        } catch (ReflectiveOperationException e) {
            logStackTrace(e, log);
            throw new ToolException("Cannot start the Java compiler: " + e.getMessage(), e);
        }
    }

    static List<String> parseFlags(String raw) {
        List<String> result = new ArrayList<>();
        if (raw == null || raw.trim().isEmpty()) {
            return result;
        }
        StringBuilder current = new StringBuilder();
        char quote = 0;
        boolean escaping = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (escaping) {
                current.append(c);
                escaping = false;
            } else if (c == '\\') {
                escaping = true;
            } else if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                } else {
                    current.append(c);
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (Character.isWhitespace(c)) {
                if (current.length() > 0) {
                    result.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }
        if (current.length() > 0) {
            result.add(current.toString());
        }
        return result;
    }

    private static void logStackTrace(Throwable error, LineConsumer log) {
        if (log == null) {
            return;
        }
        StringWriter buffer = new StringWriter();
        error.printStackTrace(new PrintWriter(buffer));
        for (String line : buffer.toString().split("\n")) {
            log.line(line);
        }
    }

    private static final class LineWriter extends Writer {
        private final LineConsumer consumer;
        private final StringBuilder buffer = new StringBuilder();

        LineWriter(LineConsumer consumer) {
            this.consumer = consumer;
        }

        @Override
        public void write(char[] chars, int offset, int length) {
            for (int i = offset; i < offset + length; i++) {
                char c = chars[i];
                if (c == '\n') {
                    flushLine();
                } else if (c != '\r') {
                    buffer.append(c);
                }
            }
        }

        @Override
        public void flush() {
            if (buffer.length() > 0) {
                flushLine();
            }
        }

        private void flushLine() {
            if (consumer != null && buffer.length() > 0) {
                consumer.line(buffer.toString());
            }
            buffer.setLength(0);
        }

        @Override
        public void close() {
            flush();
        }
    }
}
