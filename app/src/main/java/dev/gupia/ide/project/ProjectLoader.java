package dev.gupia.ide.project;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

import dev.gupia.ide.util.FileUtils;

public final class ProjectLoader {

    private static final Pattern PACKAGE = Pattern.compile(
            "<manifest[^>]*\\spackage\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern MIN_SDK = Pattern.compile(
            "android:minSdkVersion\\s*=\\s*\"(\\d+)\"");
    private static final Pattern TARGET_SDK = Pattern.compile(
            "android:targetSdkVersion\\s*=\\s*\"(\\d+)\"");
    private static final Pattern VERSION_CODE = Pattern.compile(
            "android:versionCode\\s*=\\s*\"(\\d+)\"");
    private static final Pattern VERSION_NAME = Pattern.compile(
            "android:versionName\\s*=\\s*\"([^\"]+)\"");

    private ProjectLoader() {
    }

    public static ProjectType detect(File root) {
        if (root == null || !root.isDirectory()) {
            return ProjectType.GRADLE;
        }
        if (new File(root, "build.gradle").isFile()
                || new File(root, "build.gradle.kts").isFile()
                || new File(root, "settings.gradle").isFile()
                || new File(root, "settings.gradle.kts").isFile()) {
            return ProjectType.GRADLE;
        }
        if (new File(root, ".classpath").isFile()
                || new File(root, "project.properties").isFile()
                || new File(root, "default.properties").isFile()
                || (new File(root, "AndroidManifest.xml").isFile()
                && new File(root, "src").isDirectory())) {
            return ProjectType.ECLIPSE;
        }
        return ProjectType.GRADLE;
    }

    public static Project load(File root) throws IOException {
        return load(root, new HashSet<>());
    }

    private static Project load(File root, Set<String> loaded) throws IOException {
        if (root == null || !root.isDirectory()) {
            throw new IOException("Not a project folder: " + root);
        }
        File canonicalRoot;
        try {
            canonicalRoot = root.getCanonicalFile();
        } catch (IOException e) {
            canonicalRoot = root.getAbsoluteFile();
        }
        if (!loaded.add(canonicalRoot.getPath())) {
            return null;
        }
        Project project;
        if (detect(canonicalRoot) == ProjectType.ECLIPSE) {
            project = loadEclipse(canonicalRoot);
        } else {
            project = loadGradle(canonicalRoot);
        }
        parseManifest(project);
        addLooseLibraries(project);
        if (project.name == null || project.name.isEmpty()) {
            project.name = canonicalRoot.getName();
        }
        if (project.packageName == null || project.packageName.isEmpty()) {
            project.packageName = "com.example.app";
        }
        if (project.namespace == null || project.namespace.isEmpty()) {
            project.namespace = project.packageName;
        }
        if (project.applicationId == null || project.applicationId.isEmpty()) {
            project.applicationId = project.packageName;
        }
        loadLibraries(project, loaded);
        return project;
    }

    private static void loadLibraries(Project project, Set<String> loaded) throws IOException {
        List<LibraryReference> references = new ArrayList<>();
        for (String name : new String[]{"project.properties", "default.properties"}) {
            File properties = new File(project.root, name);
            if (!properties.isFile()) {
                continue;
            }
            references.addAll(readLibraryReferences(properties));
        }
        // ADT tools often write several references with the same
        // android.library.reference.1 key. Properties.load would keep only the
        // last one, so read the files line by line instead.
        references.sort((left, right) -> Integer.compare(left.index, right.index));
        for (LibraryReference reference : references) {
            String value = cleanLibraryReference(reference.value);
            if (value.isEmpty()) {
                continue;
            }
            File libraryRoot = resolveLibraryRoot(project, value);
            if (!libraryRoot.isDirectory()) {
                project.loadWarnings.add("Library not found: " + value);
                continue;
            }
            Project library = load(libraryRoot, loaded);
            if (library != null) {
                mergeLibrary(project, library);
            }
        }
    }

    private static List<LibraryReference> readLibraryReferences(File file) {
        List<LibraryReference> references = new ArrayList<>();
        String text;
        try {
            text = FileUtils.readText(file);
        } catch (IOException e) {
            return references;
        }
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        StringBuilder logical = new StringBuilder();
        for (String raw : text.split("\r?\n", -1)) {
            String line = raw;
            if (logical.length() == 0) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")
                        || trimmed.startsWith("!")) {
                    continue;
                }
            }
            if (endsWithContinuation(line)) {
                logical.append(line, 0, line.length() - 1);
                continue;
            }
            logical.append(line);
            parseLibraryLine(logical.toString(), references);
            logical.setLength(0);
        }
        if (logical.length() > 0) {
            parseLibraryLine(logical.toString(), references);
        }
        return references;
    }

    private static boolean endsWithContinuation(String line) {
        int backslashes = 0;
        for (int i = line.length() - 1; i >= 0 && line.charAt(i) == '\\'; i--) {
            backslashes++;
        }
        return backslashes % 2 == 1;
    }

    private static void parseLibraryLine(String line, List<LibraryReference> references) {
        String trimmed = line.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) {
            return;
        }
        int separator = trimmed.indexOf('=');
        if (separator < 0) {
            separator = trimmed.indexOf(':');
        }
        if (separator < 0) {
            return;
        }
        String key = trimmed.substring(0, separator).trim();
        if (!key.startsWith("android.library.reference.")) {
            return;
        }
        String value = trimmed.substring(separator + 1).trim();
        if (!value.isEmpty()) {
            references.add(new LibraryReference(referenceIndex(key), value));
        }
    }

    private static final class LibraryReference {
        final int index;
        final String value;

        LibraryReference(int index, String value) {
            this.index = index;
            this.value = value;
        }
    }

    private static String cleanLibraryReference(String value) {
        if (value == null) {
            return "";
        }
        String result = value.trim();
        if (result.length() >= 2) {
            char first = result.charAt(0);
            char last = result.charAt(result.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                result = result.substring(1, result.length() - 1).trim();
            }
        }
        return result;
    }

    private static File resolveLibraryRoot(Project project, String value) {
        File direct = new File(value);
        if (direct.isAbsolute()) {
            File found = existingDirectory(direct);
            if (found != null) {
                return found;
            }
            // ADT projects often store /sdcard/... while the app-visible
            // primary storage path is /storage/emulated/0/...
            for (String alternate : storageAliases(value)) {
                found = existingDirectory(new File(alternate));
                if (found != null) {
                    return found;
                }
            }
            return direct;
        }
        File relative = new File(project.root, value);
        File found = existingDirectory(relative);
        if (found != null) {
            return found;
        }
        File parent = project.root.getParentFile();
        if (parent != null) {
            File sibling = new File(parent, value);
            found = existingDirectory(sibling);
            if (found != null) {
                return found;
            }
        }
        return relative;
    }

    private static File existingDirectory(File file) {
        if (!file.isDirectory()) {
            return null;
        }
        try {
            return file.getCanonicalFile();
        } catch (IOException ignored) {
            return file.getAbsoluteFile();
        }
    }

    static List<String> storageAliases(String path) {
        String[] prefixes = {
                "/sdcard",
                "/mnt/sdcard",
                "/storage/self/primary",
                "/storage/emulated/legacy"
        };
        List<String> alternatives = new ArrayList<>();
        for (String prefix : prefixes) {
            if (path.equals(prefix) || path.startsWith(prefix + "/")) {
                alternatives.add("/storage/emulated/0" + path.substring(prefix.length()));
            }
        }
        String primary = "/storage/emulated/0";
        if (path.equals(primary) || path.startsWith(primary + "/")) {
            alternatives.add("/sdcard" + path.substring(primary.length()));
        }
        return alternatives;
    }

    private static int referenceIndex(String key) {
        int dot = key.lastIndexOf('.');
        if (dot < 0) {
            return Integer.MAX_VALUE;
        }
        try {
            return Integer.parseInt(key.substring(dot + 1));
        } catch (NumberFormatException e) {
            return Integer.MAX_VALUE;
        }
    }

    private static void mergeLibrary(Project project, Project library) {
        project.libraryProjects.add(library);
        addAllUnique(project.sourceDirs, library.sourceDirs);
        addAllUnique(project.resDirs, library.resDirs);
        addAllUnique(project.assetDirs, library.assetDirs);
        addAllUnique(project.jniLibDirs, library.jniLibDirs);
        addAllUnique(project.libJars, library.libJars);
        // Library folders often contain ADT-style src/res folders even when a
        // build.gradle file makes the project look Gradle-based.
        addIfDir(project.sourceDirs, new File(library.root, "src/main/java"));
        addIfDir(project.sourceDirs, new File(library.root, "src/main/kotlin"));
        if (!new File(library.root, "src/main/java").isDirectory()
                && !new File(library.root, "src/main/kotlin").isDirectory()) {
            addIfDir(project.sourceDirs, new File(library.root, "src"));
        }
        addIfDir(project.resDirs, new File(library.root, "src/main/res"));
        addIfDir(project.resDirs, new File(library.root, "res"));
        addIfDir(project.assetDirs, new File(library.root, "src/main/assets"));
        addIfDir(project.assetDirs, new File(library.root, "assets"));
        addIfDir(project.jniLibDirs, new File(library.root, "src/main/jniLibs"));
        addIfDir(project.jniLibDirs, new File(library.root, "jniLibs"));
        if (library.sourceDirs.isEmpty()) {
            addIfDir(project.sourceDirs, library.root);
        }
        addAllUnique(project.localAars, library.localAars);
        addAllUnique(project.dependencies, library.dependencies);
        for (File manifest : library.libraryManifests) {
            if (!project.libraryManifests.contains(manifest)) {
                project.libraryManifests.add(manifest);
            }
        }
        if (library.manifest != null && library.manifest.isFile()
                && !library.manifest.equals(project.manifest)
                && !project.libraryManifests.contains(library.manifest)) {
            project.libraryManifests.add(library.manifest);
        }
        if (library.packageName != null && !library.packageName.isEmpty()
                && !library.packageName.equals(project.packageName)) {
            project.extraRPackages.add(library.packageName);
        }
        project.extraRPackages.addAll(library.extraRPackages);
        project.loadWarnings.addAll(library.loadWarnings);
    }

    private static <T> void addAllUnique(List<T> target, List<T> values) {
        for (T value : values) {
            if (value != null && !target.contains(value)) {
                target.add(value);
            }
        }
    }

    private static Project loadGradle(File root) throws IOException {
        Project project = new Project();
        project.root = root;
        project.type = ProjectType.GRADLE;
        project.name = root.getName();

        File module = findGradleModule(root);
        File buildFile = new File(module, "build.gradle");
        if (!buildFile.isFile()) {
            buildFile = new File(module, "build.gradle.kts");
        }
        String buildText = buildFile.isFile() ? FileUtils.readText(buildFile) : "";

        project.compileSdk = intValue(buildText, "compileSdk(?:Version)?\\s*=?\\s*(\\d+)", 35);
        project.minSdk = intValue(buildText, "minSdk(?:Version)?\\s*=?\\s*(\\d+)", 24);
        project.targetSdk = intValue(buildText, "targetSdk(?:Version)?\\s*=?\\s*(\\d+)",
                project.compileSdk);
        project.versionCode = intValue(buildText, "versionCode\\s*=?\\s*(\\d+)", 1);
        project.versionName = stringValue(buildText,
                "versionName\\s*=?\\s*[\"']([^\"']+)[\"']", "1.0");
        project.namespace = stringValue(buildText,
                "namespace\\s*=?\\s*[\"']([^\"']+)[\"']", null);
        project.applicationId = stringValue(buildText,
                "applicationId\\s*=?\\s*[\"']([^\"']+)[\"']", null);
        project.packageName = project.applicationId;
        project.javaLevel = parseJavaLevel(buildText);
        project.hasKotlin = buildText.contains("kotlin") || new File(module, "src/main/kotlin").isDirectory();

        File manifest = new File(module, "src/main/AndroidManifest.xml");
        if (!manifest.isFile()) {
            manifest = findFile(module, "AndroidManifest.xml", 3);
        }
        project.manifest = manifest;

        addIfDir(project.sourceDirs, new File(module, "src/main/java"));
        addIfDir(project.resDirs, new File(module, "src/main/res"));
        addIfDir(project.assetDirs, new File(module, "src/main/assets"));
        addIfDir(project.jniLibDirs, new File(module, "src/main/jniLibs"));
        addIfDir(project.sourceDirs, new File(module, "src/main/kotlin"));
        // Hybrid projects can have a build.gradle file but ADT-style folders.
        if (!new File(module, "src/main/java").isDirectory()
                && !new File(module, "src/main/kotlin").isDirectory()) {
            addIfDir(project.sourceDirs, new File(module, "src"));
        }
        if (!new File(module, "src/main/res").isDirectory()) {
            addIfDir(project.resDirs, new File(module, "res"));
        }
        if (!new File(module, "src/main/assets").isDirectory()) {
            addIfDir(project.assetDirs, new File(module, "assets"));
        }
        if (!new File(module, "src/main/jniLibs").isDirectory()) {
            addIfDir(project.jniLibDirs, new File(module, "jniLibs"));
        }

        // A small amount of flavor support: pick up other src/<variant>/java folders.
        File src = new File(module, "src");
        File[] variants = src.listFiles();
        if (variants != null) {
            for (File variant : variants) {
                if (!variant.isDirectory() || variant.getName().equals("main")
                        || variant.getName().equals("test")
                        || variant.getName().equals("androidTest")) {
                    continue;
                }
                addIfDir(project.sourceDirs, new File(variant, "java"));
                addIfDir(project.resDirs, new File(variant, "res"));
            }
        }

        parseDependencies(buildText, project.dependencies);
        project.javaLevel = Math.max(project.javaLevel, 7);
        return project;
    }

    private static File findGradleModule(File root) {
        if (new File(root, "src/main/AndroidManifest.xml").isFile()) {
            return root;
        }
        List<File> candidates = new ArrayList<>();
        File settings = new File(root, "settings.gradle");
        if (!settings.isFile()) {
            settings = new File(root, "settings.gradle.kts");
        }
        if (settings.isFile()) {
            try {
                String text = FileUtils.readText(settings);
                Matcher matcher = Pattern.compile("include\\s*\\(?\\s*[\"']([^\"']+)[\"']")
                        .matcher(text);
                while (matcher.find()) {
                    String name = matcher.group(1).replace(':', File.separatorChar);
                    File dir = new File(root, name);
                    if (dir.isDirectory()) {
                        candidates.add(dir);
                    }
                }
            } catch (IOException ignored) {
            }
        }
        if (candidates.isEmpty()) {
            File[] children = root.listFiles();
            if (children != null) {
                for (File child : children) {
                    if (child.isDirectory() && !child.getName().startsWith(".")) {
                        candidates.add(child);
                    }
                }
            }
        }
        for (File candidate : candidates) {
            File build = new File(candidate, "build.gradle");
            if (!build.isFile()) {
                build = new File(candidate, "build.gradle.kts");
            }
            if (build.isFile()) {
                try {
                    String text = FileUtils.readText(build);
                    if (text.contains("com.android.application")) {
                        return candidate;
                    }
                } catch (IOException ignored) {
                }
            }
        }
        for (File candidate : candidates) {
            if (new File(candidate, "src/main/AndroidManifest.xml").isFile()) {
                return candidate;
            }
        }
        return root;
    }

    private static Project loadEclipse(File root) throws IOException {
        Project project = new Project();
        project.root = root;
        project.type = ProjectType.ECLIPSE;
        project.name = root.getName();
        project.manifest = new File(root, "AndroidManifest.xml");
        if (!project.manifest.isFile()) {
            project.manifest = new File(root, "src/main/AndroidManifest.xml");
        }

        File classpath = new File(root, ".classpath");
        if (classpath.isFile()) {
            parseClasspath(classpath, project);
        }
        addIfDir(project.sourceDirs, new File(root, "src"));
        addIfDir(project.resDirs, new File(root, "res"));
        addIfDir(project.assetDirs, new File(root, "assets"));
        addIfDir(project.jniLibDirs, new File(root, "jniLibs"));
        addIfDir(project.jniLibDirs, new File(root, "libs"));

        File properties = new File(root, "project.properties");
        if (!properties.isFile()) {
            properties = new File(root, "default.properties");
        }
        if (properties.isFile()) {
            String text = FileUtils.readText(properties);
            Matcher target = Pattern.compile("target\\s*=\\s*android-(\\d+)").matcher(text);
            if (target.find()) {
                project.compileSdk = Integer.parseInt(target.group(1));
                project.targetSdk = project.compileSdk;
            }
        }
        project.javaLevel = 7;
        return project;
    }

    private static void parseClasspath(File classpath, Project project) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(false);
            Document document = factory.newDocumentBuilder().parse(classpath);
            NodeList entries = document.getElementsByTagName("classpathentry");
            for (int i = 0; i < entries.getLength(); i++) {
                Node node = entries.item(i);
                if (!(node instanceof Element)) {
                    continue;
                }
                Element element = (Element) node;
                String kind = element.getAttribute("kind");
                String path = element.getAttribute("path");
                if (path.isEmpty() || path.startsWith("/")) {
                    continue;
                }
                File file = new File(project.root, path);
                if ("src".equals(kind)) {
                    if (!path.equals("gen") && !path.equals("bin")) {
                        addIfDir(project.sourceDirs, file);
                    }
                } else if ("lib".equals(kind)) {
                    if (file.getName().endsWith(".aar")) {
                        project.localAars.add(file);
                    } else if (file.getName().endsWith(".jar")) {
                        project.libJars.add(file);
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static void parseManifest(Project project) throws IOException {
        if (project.manifest == null || !project.manifest.isFile()) {
            return;
        }
        String text = FileUtils.readText(project.manifest);
        Matcher packageMatcher = PACKAGE.matcher(text);
        if (packageMatcher.find() && (project.packageName == null || project.packageName.isEmpty())) {
            project.packageName = packageMatcher.group(1);
        }
        Matcher min = MIN_SDK.matcher(text);
        if (min.find()) {
            project.minSdk = Integer.parseInt(min.group(1));
        }
        Matcher target = TARGET_SDK.matcher(text);
        if (target.find()) {
            project.targetSdk = Integer.parseInt(target.group(1));
        }
        Matcher code = VERSION_CODE.matcher(text);
        if (code.find()) {
            project.versionCode = Integer.parseInt(code.group(1));
        }
        Matcher version = VERSION_NAME.matcher(text);
        if (version.find()) {
            project.versionName = version.group(1);
        }
        if (project.packageName == null || project.packageName.isEmpty()) {
            project.packageName = "com.example.app";
        }
        if (project.namespace == null || project.namespace.isEmpty()) {
            project.namespace = project.packageName;
        }
        if (project.applicationId == null || project.applicationId.isEmpty()) {
            project.applicationId = project.packageName;
        }
    }

    private static void addLooseLibraries(Project project) {
        File libs = new File(project.root, "libs");
        File[] files = libs.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.isFile() && file.getName().endsWith(".jar")) {
                if (!project.libJars.contains(file)) {
                    project.libJars.add(file);
                }
            } else if (file.isFile() && file.getName().endsWith(".aar")) {
                if (!project.localAars.contains(file)) {
                    project.localAars.add(file);
                }
            }
        }
    }

    private static void parseDependencies(String text, List<Dependency> out) {
        Pattern pattern = Pattern.compile(
                "(?:implementation|api|compile|runtimeOnly)\\s*\\(?\\s*[\"']"
                        + "([A-Za-z0-9_.\\-]+):([A-Za-z0-9_.\\-]+):([^\"']+)[\"']");
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            String version = matcher.group(3).trim();
            if (version.isEmpty() || version.contains("$")) {
                continue;
            }
            Dependency dependency = new Dependency(matcher.group(1), matcher.group(2), version);
            if (!out.contains(dependency)) {
                out.add(dependency);
            }
        }
    }

    private static int parseJavaLevel(String text) {
        Matcher matcher = Pattern.compile(
                "sourceCompatibility\\s*=?\\s*(?:JavaVersion\\.)?VERSION_1_(\\d+)").matcher(text);
        if (matcher.find()) {
            return Integer.parseInt(matcher.group(1));
        }
        return 7;
    }

    private static int intValue(String text, String regex, int fallback) {
        Matcher matcher = Pattern.compile(regex).matcher(text);
        if (matcher.find()) {
            try {
                return Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        return fallback;
    }

    private static String stringValue(String text, String regex, String fallback) {
        Matcher matcher = Pattern.compile(regex).matcher(text);
        return matcher.find() ? matcher.group(1) : fallback;
    }

    private static void addIfDir(List<File> list, File dir) {
        if (dir.isDirectory() && !list.contains(dir)) {
            list.add(dir);
        }
    }

    private static File findFile(File root, String name, int depth) {
        if (depth < 0 || root == null) {
            return null;
        }
        File direct = new File(root, name);
        if (direct.isFile()) {
            return direct;
        }
        File[] children = root.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.isDirectory() && !child.getName().startsWith(".")) {
                    File found = findFile(child, name, depth - 1);
                    if (found != null) {
                        return found;
                    }
                }
            }
        }
        return null;
    }

    public static String safePackage(String pkg) {
        return pkg.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.]", "");
    }

    /**
     * Appends an ADT library reference to project.properties. Existing content,
     * including comments and target=, is preserved.
     */
    public static void addLibraryReference(File projectRoot, File libraryRoot)
            throws IOException {
        if (projectRoot == null || !projectRoot.isDirectory()) {
            throw new IOException("Project folder not found");
        }
        if (libraryRoot == null || !libraryRoot.isDirectory()
                || (!new File(libraryRoot, "AndroidManifest.xml").isFile()
                && !new File(libraryRoot, "src/main/AndroidManifest.xml").isFile())) {
            throw new IOException("Library folder must contain AndroidManifest.xml");
        }
        File properties = new File(projectRoot, "project.properties");
        String text = properties.isFile() ? FileUtils.readText(properties) : "";
        int next = 1;
        Matcher matcher = Pattern.compile("android\\.library\\.reference\\.(\\d+)")
                .matcher(text);
        while (matcher.find()) {
            try {
                next = Math.max(next, Integer.parseInt(matcher.group(1)) + 1);
            } catch (NumberFormatException ignored) {
            }
        }
        if (!text.isEmpty() && !text.endsWith("\n")) {
            text += "\n";
        }
        text += "android.library.reference." + next + "="
                + libraryRoot.getAbsolutePath() + "\n";
        FileUtils.writeText(properties, text);
    }
}
