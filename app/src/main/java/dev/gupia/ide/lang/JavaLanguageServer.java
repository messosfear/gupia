package dev.gupia.ide.lang;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dev.gupia.ide.util.FileUtils;

/**
 * A compact Java language service. It indexes the project's source files and
 * android.jar class names, then uses reflection for framework members. This is
 * enough for useful completion without shipping a full Eclipse JDT workspace.
 */
public final class JavaLanguageServer {

    private static final String[] KEYWORDS = {
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char",
            "class", "const", "continue", "default", "do", "double", "else", "enum",
            "extends", "final", "finally", "float", "for", "goto", "if", "implements",
            "import", "instanceof", "int", "interface", "long", "native", "new",
            "package", "private", "protected", "public", "return", "short", "static",
            "strictfp", "super", "switch", "synchronized", "this", "throw", "throws",
            "transient", "try", "void", "volatile", "while", "true", "false", "null",
            "var", "record", "sealed", "permits", "yield"
    };

    private static final Pattern PACKAGE = Pattern.compile(
            "(?m)^\\s*package\\s+([\\w.]+)\\s*;");
    private static final Pattern IMPORT = Pattern.compile(
            "(?m)^\\s*import\\s+(?:static\\s+)?([\\w.*]+)\\s*;");
    private static final Pattern VARIABLE = Pattern.compile(
            "\\b(?:final\\s+)?([A-Za-z_$][\\w$.]*(?:\\s*<[^;=(){}]*>)?(?:\\[\\])?)"
                    + "\\s+([a-zA-Z_$][\\w$]*)\\s*(?:=|;|,|\\)|:)");

    private final File root;
    private final List<File> sourceDirs;
    private final List<File> classpathJars = new ArrayList<>();
    private final Map<String, ClassInfo> projectClasses = new ConcurrentHashMap<>();
    private final Map<String, List<ClassInfo>> projectBySimple = new ConcurrentHashMap<>();
    private final Map<String, List<String>> classpathBySimple = new ConcurrentHashMap<>();
    private final Set<String> classpathFqns = new LinkedHashSet<>();
    private final Set<String> packageNames = new LinkedHashSet<>();
    private volatile boolean indexed;

    public JavaLanguageServer(File root, List<File> sourceDirs, File androidJar) {
        this(root, sourceDirs, androidJar, Collections.emptyList());
    }

    public JavaLanguageServer(File root, List<File> sourceDirs, File androidJar,
                              List<File> libraryJars) {
        this.root = root;
        this.sourceDirs = new ArrayList<>(sourceDirs);
        if (androidJar != null && androidJar.isFile()) {
            classpathJars.add(androidJar);
        }
        if (libraryJars != null) {
            for (File jar : libraryJars) {
                if (jar != null && jar.isFile() && !classpathJars.contains(jar)) {
                    classpathJars.add(jar);
                }
            }
        }
    }

    public boolean isIndexed() {
        return indexed;
    }

    public void index() {
        projectClasses.clear();
        projectBySimple.clear();
        classpathBySimple.clear();
        classpathFqns.clear();
        packageNames.clear();
        for (File dir : sourceDirs) {
            if (!dir.isDirectory()) {
                continue;
            }
            for (File file : FileUtils.find(dir, ".java", 20000)) {
                indexFile(file);
            }
        }
        indexClasspath();
        indexed = true;
    }

    public void indexFile(File file) {
        if (file == null || file.length() > 4L * 1024 * 1024) {
            return;
        }
        try {
            JavaSourceParser.Parsed parsed = JavaSourceParser.parse(file);
            for (JavaSourceParser.Type type : parsed.types) {
                String fqn = parsed.packageName.isEmpty() ? type.name
                        : parsed.packageName + "." + type.name;
                ClassInfo info = new ClassInfo();
                info.fqn = fqn;
                info.simpleName = type.name;
                info.packageName = parsed.packageName;
                info.kind = type.kind;
                info.file = file;
                info.imports.addAll(parsed.imports);
                info.members.addAll(type.members);
                projectClasses.put(fqn, info);
                projectBySimple.computeIfAbsent(type.name, key -> new ArrayList<>()).add(info);
                addPackageAndParents(parsed.packageName);
            }
        } catch (IOException ignored) {
        }
    }

    private void indexClasspath() {
        for (File jar : classpathJars) {
            try (JarFile archive = new JarFile(jar)) {
                java.util.Enumeration<java.util.jar.JarEntry> entries = archive.entries();
                while (entries.hasMoreElements()) {
                    String name = entries.nextElement().getName();
                    if (!name.endsWith(".class") || name.contains("$")
                            || name.startsWith("META-INF/")
                            || name.equals("module-info.class")) {
                        continue;
                    }
                    String fqn = name.substring(0, name.length() - 6).replace('/', '.');
                    if (!classpathFqns.add(fqn)) {
                        continue;
                    }
                    int dot = fqn.lastIndexOf('.');
                    String simple = dot < 0 ? fqn : fqn.substring(dot + 1);
                    classpathBySimple.computeIfAbsent(simple, key -> new ArrayList<>())
                            .add(fqn);
                    if (dot > 0) {
                        addPackageAndParents(fqn.substring(0, dot));
                    }
                }
            } catch (IOException ignored) {
            }
        }
    }

    public List<JavaCompletion> complete(String text, int cursor, File file) {
        if (text == null || cursor < 0 || cursor > text.length()) {
            return Collections.emptyList();
        }
        String prefix = extractPrefix(text, cursor);
        if (prefix.isEmpty()) {
            return Collections.emptyList();
        }
        List<JavaCompletion> result;
        int dot = prefix.lastIndexOf('.');
        if (dot >= 0) {
            result = completeMembers(prefix.substring(0, dot), prefix.substring(dot + 1),
                    text, cursor, file);
        } else {
            result = completeGeneral(prefix, text, cursor, file);
        }
        result.sort((a, b) -> {
            boolean aStarts = a.label.toLowerCase(Locale.ROOT)
                    .startsWith(prefix.toLowerCase(Locale.ROOT));
            boolean bStarts = b.label.toLowerCase(Locale.ROOT)
                    .startsWith(prefix.toLowerCase(Locale.ROOT));
            if (aStarts != bStarts) {
                return aStarts ? -1 : 1;
            }
            return a.label.compareToIgnoreCase(b.label);
        });
        return result.size() > 150 ? new ArrayList<>(result.subList(0, 150)) : result;
    }

    private List<JavaCompletion> completeGeneral(String prefix, String text, int cursor,
                                                 File file) {
        List<JavaCompletion> out = new ArrayList<>();
        String lower = prefix.toLowerCase(Locale.ROOT);
        for (String keyword : KEYWORDS) {
            if (keyword.startsWith(lower)) {
                out.add(new JavaCompletion(keyword, "keyword", "keyword"));
            }
        }
        ClassInfo current = currentClass(text, file);
        if (current != null) {
            for (JavaSourceParser.Member member : current.members) {
                if (member.name.toLowerCase(Locale.ROOT).startsWith(lower)) {
                    out.add(new JavaCompletion(member.name, member.signature, member.kind));
                }
            }
        }
        for (Map.Entry<String, List<ClassInfo>> entry : projectBySimple.entrySet()) {
            if (entry.getKey().toLowerCase(Locale.ROOT).startsWith(lower)) {
                for (ClassInfo info : entry.getValue()) {
                    out.add(new JavaCompletion(info.simpleName, info.fqn, info.kind,
                            info.fqn));
                }
            }
        }
        for (Map.Entry<String, List<String>> entry : classpathBySimple.entrySet()) {
            if (entry.getKey().toLowerCase(Locale.ROOT).startsWith(lower)) {
                for (String fqn : entry.getValue()) {
                    out.add(new JavaCompletion(entry.getKey(), fqn, "class", fqn));
                }
            }
        }
        for (String pkg : packageNames) {
            if (pkg.toLowerCase(Locale.ROOT).startsWith(lower)) {
                out.add(new JavaCompletion(pkg, "package", "package"));
            }
        }
        addVariables(text, cursor, lower, out);
        return dedupe(out);
    }

    private void addVariables(String text, int cursor, String lower, List<JavaCompletion> out) {
        Matcher matcher = VARIABLE.matcher(text.substring(0, cursor));
        while (matcher.find()) {
            String type = matcher.group(1).trim();
            String name = matcher.group(2);
            if (name.equals("if") || name.equals("for") || name.equals("while")
                    || name.equals("switch") || name.equals("return") || name.equals("new")) {
                continue;
            }
            if (name.toLowerCase(Locale.ROOT).startsWith(lower)) {
                out.add(new JavaCompletion(name, type, "variable"));
            }
        }
    }

    private List<JavaCompletion> completeMembers(String qualifier, String memberPrefix,
                                                 String text, int cursor, File file) {
        Resolved resolved = resolveQualifier(qualifier, text, cursor, file);
        if (resolved == null) {
            return Collections.emptyList();
        }
        String lower = memberPrefix.toLowerCase(Locale.ROOT);
        List<JavaCompletion> out = new ArrayList<>();
        if (resolved.clazz != null) {
            for (Field field : resolved.clazz.getFields()) {
                if (Modifier.isPublic(field.getModifiers())
                        && field.getName().toLowerCase(Locale.ROOT).startsWith(lower)) {
                    out.add(new JavaCompletion(field.getName(),
                            field.getType().getSimpleName() + " " + field.getName(), "field"));
                }
            }
            for (Method method : resolved.clazz.getMethods()) {
                if (!Modifier.isPublic(method.getModifiers()) || method.isSynthetic()
                        || method.isBridge()) {
                    continue;
                }
                if (method.getName().toLowerCase(Locale.ROOT).startsWith(lower)) {
                    out.add(new JavaCompletion(method.getName(),
                            method.getReturnType().getSimpleName() + " " + method.getName()
                                    + "(…)", "method"));
                }
            }
            for (Class<?> nested : resolved.clazz.getClasses()) {
                if (Modifier.isPublic(nested.getModifiers())
                        && nested.getSimpleName().toLowerCase(Locale.ROOT).startsWith(lower)) {
                    String nestedName = nested.getCanonicalName();
                    out.add(new JavaCompletion(nested.getSimpleName(),
                            nestedName == null ? nested.getName() : nestedName,
                            "class", nestedName == null ? nested.getName() : nestedName));
                }
            }
        } else if (resolved.info != null) {
            for (JavaSourceParser.Member member : resolved.info.members) {
                if (member.name.toLowerCase(Locale.ROOT).startsWith(lower)) {
                    out.add(new JavaCompletion(member.name, member.signature, member.kind));
                }
            }
        } else if (resolved.packageName != null) {
            for (String fqn : classpathFqns) {
                if (fqn.startsWith(resolved.packageName + ".")) {
                    String rest = fqn.substring(resolved.packageName.length() + 1);
                    if (!rest.contains(".") && rest.toLowerCase(Locale.ROOT).startsWith(lower)) {
                        out.add(new JavaCompletion(rest, fqn, "class", fqn));
                    }
                }
            }
            for (ClassInfo info : projectClasses.values()) {
                if (info.packageName.equals(resolved.packageName)
                        && info.simpleName.toLowerCase(Locale.ROOT).startsWith(lower)) {
                    out.add(new JavaCompletion(info.simpleName, info.fqn, info.kind,
                            info.fqn));
                }
            }
        }
        return dedupe(out);
    }

    private Resolved resolveQualifier(String qualifier, String text, int cursor, File file) {
        if (qualifier.equals("this") || qualifier.equals("super")) {
            ClassInfo current = currentClass(text, file);
            return current == null ? null : Resolved.of(current);
        }
        if (packageNames.contains(qualifier)) {
            return Resolved.packageName(qualifier);
        }
        String[] parts = qualifier.split("\\.");
        Resolved current = resolveName(parts[0], text, cursor, file);
        for (int i = 1; i < parts.length && current != null; i++) {
            current = member(current, parts[i], text, cursor, file);
        }
        if (current == null && packageNames.contains(qualifier)) {
            return Resolved.packageName(qualifier);
        }
        return current;
    }

    private void addPackageAndParents(String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        String current = pkg;
        while (!current.isEmpty()) {
            packageNames.add(current);
            int dot = current.lastIndexOf('.');
            if (dot < 0) {
                break;
            }
            current = current.substring(0, dot);
        }
    }

    private Resolved resolveName(String name, String text, int cursor, File file) {
        if (name.isEmpty() || isPrimitive(name)) {
            return null;
        }
        String variableType = findVariableType(name, text, cursor, file);
        if (variableType != null) {
            Resolved resolved = resolveClassOnly(variableType, text, file);
            if (resolved != null) {
                return resolved;
            }
        }
        Resolved classOnly = resolveClassOnly(name, text, file);
        if (classOnly != null) {
            return classOnly;
        }
        if (classpathFqns.contains(name)) {
            Resolved resolved = reflect(name);
            if (resolved != null) {
                return resolved;
            }
        }
        return null;
    }

    private Resolved resolveClassOnly(String rawType, String text, File file) {
        String type = cleanType(rawType);
        if (type.isEmpty() || isPrimitive(type)) {
            return null;
        }
        ClassInfo exact = projectClasses.get(type);
        if (exact != null) {
            return Resolved.of(exact);
        }
        List<ClassInfo> sameName = projectBySimple.get(type);
        if (sameName != null && !sameName.isEmpty()) {
            return Resolved.of(sameName.get(0));
        }
        String pkg = packageOf(text);
        if (!pkg.isEmpty()) {
            ClassInfo samePackage = projectClasses.get(pkg + "." + type);
            if (samePackage != null) {
                return Resolved.of(samePackage);
            }
        }
        for (String imported : importsOf(text)) {
            if (imported.endsWith("." + type)) {
                ClassInfo info = projectClasses.get(imported);
                if (info != null) {
                    return Resolved.of(info);
                }
                Resolved reflected = reflect(imported);
                if (reflected != null) {
                    return reflected;
                }
            }
        }
        List<String> classpathMatches = classpathBySimple.get(type);
        if (classpathMatches != null) {
            for (String fqn : classpathMatches) {
                Resolved reflected = reflect(fqn);
                if (reflected != null) {
                    return reflected;
                }
            }
        }
        Resolved javaLang = reflect("java.lang." + type);
        if (javaLang != null) {
            return javaLang;
        }
        Resolved javaUtil = reflect("java.util." + type);
        if (javaUtil != null) {
            return javaUtil;
        }
        Resolved javaIo = reflect("java.io." + type);
        if (javaIo != null) {
            return javaIo;
        }
        return reflect(type);
    }

    private Resolved member(Resolved current, String name, String text, int cursor, File file) {
        if (current.clazz != null) {
            try {
                Field field = current.clazz.getField(name);
                return resolveClassOnly(field.getType().getName(), text, file);
            } catch (NoSuchFieldException ignored) {
            }
            for (Method method : current.clazz.getMethods()) {
                if (method.getName().equals(name) && method.getParameterTypes().length == 0) {
                    return resolveClassOnly(method.getReturnType().getName(), text, file);
                }
            }
            for (Class<?> nested : current.clazz.getClasses()) {
                if (nested.getSimpleName().equals(name)) {
                    return Resolved.of(nested);
                }
            }
            return null;
        }
        if (current.info != null) {
            for (JavaSourceParser.Member member : current.info.members) {
                if (member.name.equals(name)) {
                    return resolveClassOnly(member.type, text, file);
                }
            }
            return null;
        }
        if (current.packageName != null) {
            String fqn = current.packageName + "." + name;
            if (classpathFqns.contains(fqn)) {
                return reflect(fqn);
            }
            ClassInfo info = projectClasses.get(fqn);
            if (info != null) {
                return Resolved.of(info);
            }
            if (packageNames.contains(fqn)) {
                return Resolved.packageName(fqn);
            }
        }
        return null;
    }

    private Resolved reflect(String fqn) {
        try {
            return Resolved.of(Class.forName(fqn));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private String findVariableType(String name, String text, int cursor, File file) {
        ClassInfo current = currentClass(text, file);
        if (current != null) {
            for (JavaSourceParser.Member member : current.members) {
                if (member.name.equals(name) && !member.kind.equals("method")) {
                    return member.type;
                }
            }
        }
        Pattern pattern = Pattern.compile("\\b(?:final\\s+)?([A-Za-z_$][\\w$.]*"
                + "(?:\\s*<[^;=(){}]*>)?(?:\\[\\])?)\\s+" + Pattern.quote(name)
                + "\\s*(?:=|;|,|\\)|:)");
        Matcher matcher = pattern.matcher(text.substring(0, cursor));
        String found = null;
        while (matcher.find()) {
            String type = matcher.group(1).trim();
            if (!type.equals("return") && !type.equals("new") && !type.equals("throw")) {
                found = type;
            }
        }
        return found;
    }

    private ClassInfo currentClass(String text, File file) {
        String pkg = packageOf(text);
        Matcher type = Pattern.compile("\\b(?:class|interface|enum)\\s+(\\w+)").matcher(text);
        if (type.find()) {
            ClassInfo info = projectClasses.get(pkg.isEmpty() ? type.group(1)
                    : pkg + "." + type.group(1));
            if (info != null) {
                return info;
            }
            try {
                JavaSourceParser.Parsed parsed = JavaSourceParser.parse(text);
                if (!parsed.types.isEmpty()) {
                    ClassInfo fresh = new ClassInfo();
                    fresh.fqn = pkg.isEmpty() ? parsed.types.get(0).name
                            : pkg + "." + parsed.types.get(0).name;
                    fresh.simpleName = parsed.types.get(0).name;
                    fresh.packageName = pkg;
                    fresh.kind = parsed.types.get(0).kind;
                    fresh.members.addAll(parsed.types.get(0).members);
                    fresh.imports.addAll(parsed.imports);
                    fresh.file = file;
                    return fresh;
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private String packageOf(String text) {
        Matcher matcher = PACKAGE.matcher(text);
        return matcher.find() ? matcher.group(1) : "";
    }

    private List<String> importsOf(String text) {
        List<String> imports = new ArrayList<>();
        Matcher matcher = IMPORT.matcher(text);
        while (matcher.find()) {
            imports.add(matcher.group(1));
        }
        return imports;
    }

    private String cleanType(String type) {
        String cleaned = type.trim();
        int generic = cleaned.indexOf('<');
        if (generic >= 0) {
            cleaned = cleaned.substring(0, generic);
        }
        cleaned = cleaned.replace("[]", "").replace("...", "").trim();
        if (cleaned.startsWith("? extends ")) {
            cleaned = cleaned.substring("? extends ".length()).trim();
        }
        if (cleaned.startsWith("? super ")) {
            cleaned = cleaned.substring("? super ".length()).trim();
        }
        return cleaned;
    }

    private boolean isPrimitive(String type) {
        switch (type) {
            case "void":
            case "boolean":
            case "byte":
            case "char":
            case "short":
            case "int":
            case "long":
            case "float":
            case "double":
                return true;
            default:
                return false;
        }
    }

    private String extractPrefix(String text, int cursor) {
        int start = cursor;
        while (start > 0) {
            char c = text.charAt(start - 1);
            if (Character.isLetterOrDigit(c) || c == '_' || c == '$' || c == '.') {
                start--;
            } else {
                break;
            }
        }
        return text.substring(start, cursor);
    }

    private List<JavaCompletion> dedupe(List<JavaCompletion> input) {
        Map<String, JavaCompletion> unique = new HashMap<>();
        for (JavaCompletion completion : input) {
            String key = completion.label + "|" + completion.detail;
            unique.putIfAbsent(key, completion);
        }
        return new ArrayList<>(unique.values());
    }

    private static final class ClassInfo {
        String fqn;
        String simpleName;
        String packageName;
        String kind;
        File file;
        final List<String> imports = new ArrayList<>();
        final List<JavaSourceParser.Member> members = new ArrayList<>();
    }

    private static final class Resolved {
        Class<?> clazz;
        ClassInfo info;
        String packageName;

        static Resolved of(Class<?> clazz) {
            Resolved resolved = new Resolved();
            resolved.clazz = clazz;
            return resolved;
        }

        static Resolved of(ClassInfo info) {
            Resolved resolved = new Resolved();
            resolved.info = info;
            return resolved;
        }

        static Resolved packageName(String name) {
            Resolved resolved = new Resolved();
            resolved.packageName = name;
            return resolved;
        }
    }
}
