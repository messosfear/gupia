package dev.gupia.ide.toolchain;

import android.os.Build;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.xml.parsers.DocumentBuilderFactory;

import dev.gupia.ide.util.FileUtils;

/**
 * Runs R8 in-process to tree-shake and dex an app. R8 is dexed as an asset
 * because the Android runtime cannot execute a JVM jar directly.
 */
public final class R8Dexer {

    public static final String VERSION = "8.2.33";

    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";
    private static final String R8_CLASS = "com.android.tools.r8.R8";
    private static final String R8_COMMAND_CLASS = "com.android.tools.r8.R8Command";
    private static final String DIAGNOSTICS_CLASS = "com.android.tools.r8.DiagnosticsHandler";
    private static final String COMPILATION_MODE_CLASS = "com.android.tools.r8.CompilationMode";
    private static final String OUTPUT_MODE_CLASS = "com.android.tools.r8.OutputMode";
    private static final String ORIGIN_CLASS = "com.android.tools.r8.origin.Origin";

    private R8Dexer() {
    }

    public static boolean isSupported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O;
    }

    public static List<File> dex(ClassLoader loader, File androidJar, List<File> inputs,
                                 File outputDir, int minSdk, File manifest,
                                 File projectRules, LineConsumer log) throws ToolException {
        if (androidJar == null || !androidJar.isFile()) {
            throw new ToolException("android.jar is missing; R8 cannot shrink this project");
        }
        if (!outputDir.exists() && !outputDir.mkdirs()) {
            throw new ToolException("Cannot create dex directory " + outputDir);
        }
        deleteOldDex(outputDir);
        try {
            Class<?> diagnosticsClass = Class.forName(DIAGNOSTICS_CLASS, true, loader);
            Class<?> commandClass = Class.forName(R8_COMMAND_CLASS, true, loader);
            Class<?> r8Class = Class.forName(R8_CLASS, true, loader);
            Class<?> modeClass = Class.forName(COMPILATION_MODE_CLASS, true, loader);
            Class<?> outputModeClass = Class.forName(OUTPUT_MODE_CLASS, true, loader);
            Class<?> originClass = Class.forName(ORIGIN_CLASS, true, loader);

            Object diagnostics = diagnostics(diagnosticsClass, log);
            Object builder = commandClass.getMethod("builder", diagnosticsClass)
                    .invoke(null, diagnostics);
            Object release = Enum.valueOf((Class) modeClass, "RELEASE");
            Object dexIndexed = Enum.valueOf((Class) outputModeClass, "DexIndexed");
            Object origin = originClass.getMethod("root").invoke(null);

            call(builder, "setMode", new Class<?>[]{modeClass}, release);
            call(builder, "setMinApiLevel", new Class<?>[]{int.class}, Math.max(24, minSdk));
            call(builder, "setDisableMinification", new Class<?>[]{boolean.class}, true);
            List<Path> program = programFiles(inputs, outputDir);
            if (program.isEmpty()) {
                throw new ToolException("No classes to shrink");
            }
            call(builder, "addProgramFiles", new Class<?>[]{Collection.class}, program);
            call(builder, "addLibraryFiles", new Class<?>[]{Collection.class},
                    Collections.singletonList(androidJar.toPath()));
            call(builder, "addProguardConfiguration", new Class<?>[]{List.class, originClass},
                    keepRules(manifest, projectRules), origin);
            call(builder, "setOutput", new Class<?>[]{Path.class, outputModeClass},
                    outputDir.toPath(), dexIndexed);

            Object command = call(builder, "build", new Class<?>[0]);
            Method run = r8Class.getMethod("run", commandClass);
            run.invoke(null, command);

            List<File> dexFiles = dexFiles(outputDir);
            if (dexFiles.isEmpty()) {
                throw new ToolException("R8 produced no dex files");
            }
            return dexFiles;
        } catch (IOException e) {
            throw new ToolException("R8 configuration failed: " + e.getMessage(), e);
        } catch (ClassNotFoundException e) {
            throw new ToolException("The bundled R8 shrinker could not be loaded", e);
        } catch (NoClassDefFoundError e) {
            throw new ToolException("The bundled R8 shrinker is incomplete: " + e.getMessage(), e);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new ToolException("R8 shrinking failed: " + cause.getMessage(), cause);
        } catch (ReflectiveOperationException e) {
            throw new ToolException("R8 shrinking failed: " + e.getMessage(), e);
        }
    }

    static List<Path> programFiles(List<File> inputs, File outputDir)
            throws IOException {
        List<Path> result = new ArrayList<>();
        int index = 0;
        for (File input : inputs) {
            if (input == null || !input.exists()) {
                continue;
            }
            if (input.isDirectory()) {
                File jar = new File(outputDir, "r8-input-" + index++ + ".jar");
                zipClasses(input, jar);
                if (jar.isFile()) {
                    result.add(jar.toPath());
                }
            } else {
                result.add(input.toPath());
            }
        }
        return result;
    }

    static void zipClasses(File source, File jar) throws IOException {
        List<File> classes = FileUtils.find(source, ".class", 20000);
        if (classes.isEmpty()) {
            return;
        }
        try (ZipOutputStream out = new ZipOutputStream(new BufferedOutputStream(
                new FileOutputStream(jar)))) {
            String root = source.getCanonicalPath();
            for (File file : classes) {
                String path = file.getCanonicalPath();
                String name = path.substring(root.length() + 1).replace(File.separatorChar, '/');
                ZipEntry entry = new ZipEntry(name);
                entry.setTime(0);
                out.putNextEntry(entry);
                out.write(FileUtils.readBytes(file));
                out.closeEntry();
            }
        }
    }

    static Object diagnostics(Class<?> diagnosticsClass, LineConsumer log) {
        InvocationHandler handler = (proxy, method, args) -> {
            if ("modifyDiagnosticsLevel".equals(method.getName())
                    && args != null && args.length > 0) {
                return args[0];
            }
            if (log != null && args != null && args.length > 0
                    && ("error".equals(method.getName()) || "warning".equals(method.getName()))) {
                String message = String.valueOf(args[0]);
                if (!message.isEmpty()) {
                    log.line("r8: " + message);
                }
            }
            return null;
        };
        return Proxy.newProxyInstance(diagnosticsClass.getClassLoader(),
                new Class<?>[]{diagnosticsClass}, handler);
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

    static List<String> keepRules(File manifest, File projectRules) throws IOException {
        List<String> rules = new ArrayList<>();
        rules.add("-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions");
        rules.add("-keep public class * extends android.app.Application { *; }");
        rules.add("-keep public class * extends android.app.Activity { *; }");
        rules.add("-keep public class * extends android.app.Service { *; }");
        rules.add("-keep public class * extends android.content.BroadcastReceiver { *; }");
        rules.add("-keep public class * extends android.content.ContentProvider { *; }");
        rules.add("-keep public class * extends android.app.backup.BackupAgent { *; }");
        rules.add("-keep public class * extends android.view.View {");
        rules.add("    public <init>(android.content.Context);");
        rules.add("    public <init>(android.content.Context, android.util.AttributeSet);");
        rules.add("    public <init>(android.content.Context, android.util.AttributeSet, int);");
        rules.add("    public <init>(android.content.Context, android.util.AttributeSet, int, int);");
        rules.add("}");
        rules.add("-keepclassmembers class * { native <methods>; }");
        rules.add("-keepclassmembers class * { public void *(android.view.View); }");
        rules.add("-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }");
        rules.add("-keepclassmembers enum * { public static **[] values(); public static ** valueOf(java.lang.String); }");
        rules.add("-keepclassmembers class * implements android.os.Parcelable { public static final ** CREATOR; }");
        rules.add("-keepclassmembers class * implements java.io.Serializable { static final long serialVersionUID; private static final java.io.ObjectStreamField[] serialPersistentFields; private void writeObject(java.io.ObjectOutputStream); private void readObject(java.io.ObjectInputStream); java.lang.Object writeReplace(); java.lang.Object readResolve(); }");

        if (manifest != null && manifest.isFile()) {
            addManifestRules(rules, manifest);
        }
        if (projectRules != null && projectRules.isFile()) {
            String text = FileUtils.readText(projectRules);
            Collections.addAll(rules, text.split("\\r?\\n"));
        }
        return rules;
    }

    private static void addManifestRules(List<String> rules, File manifest) throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            Document document = factory.newDocumentBuilder().parse(manifest);
            Element root = document.getDocumentElement();
            String packageName = root.getAttribute("package");
            NodeList applications = root.getElementsByTagName("application");
            if (applications.getLength() > 0) {
                Element application = (Element) applications.item(0);
                keep(rules, packageName, androidName(application));
                keep(rules, packageName, application.getAttributeNS(ANDROID_NS, "appComponentFactory"));
                keep(rules, packageName, application.getAttributeNS(ANDROID_NS, "backupAgent"));
                addChildRules(rules, packageName, application);
            }
            NodeList instrumentation = root.getElementsByTagName("instrumentation");
            for (int i = 0; i < instrumentation.getLength(); i++) {
                keep(rules, packageName, androidName((Element) instrumentation.item(i)));
            }
        } catch (Exception e) {
            throw new IOException("Cannot read manifest keep rules: " + e.getMessage(), e);
        }
    }

    private static void addChildRules(List<String> rules, String packageName, Element application) {
        NodeList children = application.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (!(children.item(i) instanceof Element)) {
                continue;
            }
            Element child = (Element) children.item(i);
            String tag = child.getTagName();
            if (tag.equals("activity") || tag.equals("service") || tag.equals("receiver")
                    || tag.equals("provider") || tag.equals("activity-alias")) {
                keep(rules, packageName, androidName(child));
                if (tag.equals("activity-alias")) {
                    keep(rules, packageName,
                            child.getAttributeNS(ANDROID_NS, "targetActivity"));
                }
                if (tag.equals("activity")) {
                    keep(rules, packageName,
                            child.getAttributeNS(ANDROID_NS, "parentActivityName"));
                }
            } else if (tag.equals("meta-data")) {
                keep(rules, packageName, androidName(child));
            }
        }
    }

    private static String androidName(Element element) {
        String name = element.getAttributeNS(ANDROID_NS, "name");
        return name.isEmpty() ? element.getAttribute("android:name") : name;
    }

    private static void keep(List<String> rules, String packageName, String name) {
        if (name == null || name.isEmpty() || name.startsWith("@")) {
            return;
        }
        String qualified = name;
        if (name.startsWith(".")) {
            qualified = packageName + name;
        } else if (!name.contains(".")) {
            qualified = packageName + "." + name;
        }
        rules.add("-keep class " + qualified + " { *; }");
    }
}
