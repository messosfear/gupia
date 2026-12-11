package dev.gupia.ide.project;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

import dev.gupia.ide.toolchain.LineConsumer;
import dev.gupia.ide.util.FileUtils;

/**
 * Resolves Maven coordinates without Gradle. Artifacts are cached on disk, AARs
 * are unpacked, and transitive dependencies are followed from POM files.
 */
public final class DependencyResolver {

    private static final String GOOGLE = "https://dl.google.com/dl/android/maven2/";
    private static final String CENTRAL = "https://repo1.maven.org/maven2/";
    private static final Pattern MANIFEST_PACKAGE = Pattern.compile(
            "<manifest[^>]*\\spackage\\s*=\\s*\"([^\"]+)\"");

    private final File cacheDir;
    private final LineConsumer log;
    private final Set<String> processed = new HashSet<>();

    public DependencyResolver(File cacheDir, LineConsumer log) {
        this.cacheDir = cacheDir;
        this.log = log;
    }

    public void resolve(Project project, File buildDir) throws Exception {
        File depsDir = new File(buildDir, "deps");
        if (!depsDir.exists() && !depsDir.mkdirs()) {
            throw new IOException("Cannot create " + depsDir);
        }
        List<File> manifests = new ArrayList<>(project.libraryManifests);
        int localIndex = 0;
        for (File aar : project.localAars) {
            if (!aar.isFile()) {
                continue;
            }
            AarProcessor.process(aar, new File(depsDir, "local-" + (localIndex++)),
                    project, manifests);
        }
        for (Dependency dependency : project.dependencies) {
            resolveCoordinate(dependency.group, dependency.artifact, dependency.version,
                    depsDir, project, manifests, 0);
        }
        for (File manifest : manifests) {
            try {
                Matcher matcher = MANIFEST_PACKAGE.matcher(FileUtils.readText(manifest));
                if (matcher.find()) {
                    project.extraRPackages.add(matcher.group(1));
                }
            } catch (IOException ignored) {
            }
        }
        if (!manifests.isEmpty()) {
            File merged = new File(buildDir, "merged/AndroidManifest.xml");
            File result = ManifestMerger.merge(project, manifests, merged);
            if (result != null) {
                project.manifest = result;
            }
        }
    }

    private void resolveCoordinate(String group, String artifact, String version,
                                   File depsDir, Project project, List<File> manifests,
                                   int depth) throws Exception {
        if (depth > 8 || group == null || artifact == null || version == null) {
            return;
        }
        String key = group + ":" + artifact + ":" + version;
        if (!processed.add(key)) {
            return;
        }
        if (log != null) {
            log.line("Resolving " + key);
        }
        File dir = new File(cacheDir, group.replace('.', '/') + "/" + artifact + "/" + version);
        File pomFile = new File(dir, artifact + "-" + version + ".pom");
        downloadIfMissing(pomFile, group, artifact, version, "pom");

        Pom pom = parsePom(pomFile);
        mergeParentProperties(pom, 0);
        resolveDependencyProperties(pom);
        String packaging = pom.packaging == null || pom.packaging.isEmpty()
                ? "jar" : pom.packaging;
        String extension = packaging.equals("aar") ? "aar" : "jar";
        File artifactFile = new File(dir, artifact + "-" + version + "." + extension);
        if (!artifactFile.isFile()) {
            downloadIfMissing(artifactFile, group, artifact, version, extension);
        }
        if (!artifactFile.isFile()) {
            throw new IOException("Cannot download " + key);
        }
        if (extension.equals("aar")) {
            AarProcessor.process(artifactFile,
                    new File(depsDir, group + "-" + artifact + "-" + version), project, manifests);
        } else if (!project.dependencyJars.contains(artifactFile)) {
            project.dependencyJars.add(artifactFile);
        }

        for (PomDependency dependency : pom.dependencies) {
            if (dependency.optional || dependency.scope.equals("test")
                    || dependency.scope.equals("provided") || dependency.scope.equals("system")
                    || dependency.version.contains("${")) {
                continue;
            }
            resolveCoordinate(dependency.group, dependency.artifact, dependency.version,
                    depsDir, project, manifests, depth + 1);
        }
    }

    private Pom parsePom(File file) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(false);
        Document document = factory.newDocumentBuilder().parse(file);
        Element root = document.getDocumentElement();
        Pom pom = new Pom();
        pom.groupId = text(root, "groupId");
        pom.artifactId = text(root, "artifactId");
        pom.version = text(root, "version");
        pom.packaging = text(root, "packaging");
        Element parent = firstChild(root, "parent");
        if (parent != null) {
            if (pom.groupId.isEmpty()) {
                pom.groupId = text(parent, "groupId");
            }
            if (pom.version.isEmpty()) {
                pom.version = text(parent, "version");
            }
            pom.parentGroup = text(parent, "groupId");
            pom.parentArtifact = text(parent, "artifactId");
            pom.parentVersion = text(parent, "version");
        }
        Element properties = firstChild(root, "properties");
        if (properties != null) {
            NodeList children = properties.getChildNodes();
            for (int i = 0; i < children.getLength(); i++) {
                Node node = children.item(i);
                if (node instanceof Element) {
                    pom.properties.put(node.getNodeName(), node.getTextContent().trim());
                }
            }
        }
        pom.properties.put("project.version", pom.version);
        pom.properties.put("pom.version", pom.version);
        pom.properties.put("project.groupId", pom.groupId);

        Element dependencies = firstChild(root, "dependencies");
        if (dependencies != null) {
            NodeList children = dependencies.getChildNodes();
            for (int i = 0; i < children.getLength(); i++) {
                Node node = children.item(i);
                if (!(node instanceof Element) || !node.getNodeName().equals("dependency")) {
                    continue;
                }
                Element element = (Element) node;
                PomDependency dependency = new PomDependency();
                dependency.group = text(element, "groupId");
                dependency.artifact = text(element, "artifactId");
                dependency.version = text(element, "version");
                String scope = text(element, "scope");
                dependency.scope = scope.isEmpty() ? "compile" : scope;
                dependency.optional = "true".equalsIgnoreCase(text(element, "optional"));
                pom.dependencies.add(dependency);
            }
        }
        return pom;
    }

    private void resolveDependencyProperties(Pom pom) {
        List<PomDependency> resolved = new ArrayList<>();
        for (PomDependency dependency : pom.dependencies) {
            dependency.group = resolve(dependency.group, pom.properties);
            dependency.artifact = resolve(dependency.artifact, pom.properties);
            dependency.version = resolve(dependency.version, pom.properties);
            if (!dependency.group.isEmpty() && !dependency.artifact.isEmpty()
                    && !dependency.version.isEmpty()
                    && !dependency.version.contains("${")
                    && !dependency.version.startsWith("[")
                    && !dependency.version.startsWith("(")
                    && !dependency.version.contains("+")) {
                resolved.add(dependency);
            }
        }
        pom.dependencies.clear();
        pom.dependencies.addAll(resolved);
    }

    private void mergeParentProperties(Pom pom, int depth) {
        if (depth > 2 || pom.parentGroup == null || pom.parentArtifact == null
                || pom.parentVersion == null) {
            return;
        }
        try {
            File dir = new File(cacheDir, pom.parentGroup.replace('.', '/') + "/"
                    + pom.parentArtifact + "/" + pom.parentVersion);
            File file = new File(dir, pom.parentArtifact + "-" + pom.parentVersion + ".pom");
            downloadIfMissing(file, pom.parentGroup, pom.parentArtifact, pom.parentVersion, "pom");
            Pom parent = parsePom(file);
            for (Map.Entry<String, String> entry : parent.properties.entrySet()) {
                if (!pom.properties.containsKey(entry.getKey())) {
                    pom.properties.put(entry.getKey(), entry.getValue());
                }
            }
            pom.properties.put("parent.version", pom.parentVersion);
            mergeParentProperties(parent, depth + 1);
        } catch (Exception ignored) {
        }
    }

    private void downloadIfMissing(File destination, String group, String artifact,
                                   String version, String extension) throws IOException {
        if (destination.isFile() && destination.length() > 0) {
            return;
        }
        File parent = destination.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create " + parent);
        }
        String relative = group.replace('.', '/') + "/" + artifact + "/" + version + "/"
                + artifact + "-" + version + "." + extension;
        List<String> repositories = new ArrayList<>();
        if (group.startsWith("androidx.") || group.startsWith("com.android.")
                || group.startsWith("com.google.android.") || group.startsWith("com.google.firebase.")) {
            repositories.add(GOOGLE);
            repositories.add(CENTRAL);
        } else {
            repositories.add(CENTRAL);
            repositories.add(GOOGLE);
        }
        IOException last = null;
        for (String repository : repositories) {
            String url = repository + relative;
            try {
                download(url, destination);
                return;
            } catch (IOException e) {
                last = e;
            }
        }
        throw last != null ? last : new IOException("Cannot download " + relative);
    }

    private void download(String urlText, File destination) throws IOException {
        HttpURLConnection connection = null;
        File temp = new File(destination.getParentFile(), destination.getName() + ".part");
        try {
            URL url = new URL(urlText);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(60000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "Gupia/1.0");
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code + " for " + urlText);
            }
            try (InputStream in = new BufferedInputStream(connection.getInputStream());
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(temp))) {
                FileUtils.copy(in, out);
            }
            if (!temp.renameTo(destination)) {
                if (!destination.delete() || !temp.renameTo(destination)) {
                    throw new IOException("Cannot store " + destination);
                }
            }
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
            if (temp.exists()) {
                temp.delete();
            }
        }
    }

    private static String resolve(String value, Map<String, String> properties) {
        String result = value;
        for (int pass = 0; pass < 5; pass++) {
            int start = result.indexOf("${");
            if (start < 0) {
                break;
            }
            int end = result.indexOf('}', start);
            if (end < 0) {
                break;
            }
            String key = result.substring(start + 2, end);
            String replacement = properties.get(key);
            if (replacement == null) {
                break;
            }
            result = result.substring(0, start) + replacement + result.substring(end + 1);
        }
        return result.trim();
    }

    private static String text(Element parent, String tag) {
        Element child = firstChild(parent, tag);
        return child == null ? "" : child.getTextContent().trim();
    }

    private static Element firstChild(Element parent, String tag) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node instanceof Element && node.getNodeName().equals(tag)) {
                return (Element) node;
            }
        }
        return null;
    }

    private static final class Pom {
        String groupId = "";
        String artifactId = "";
        String version = "";
        String packaging = "";
        String parentGroup;
        String parentArtifact;
        String parentVersion;
        final Map<String, String> properties = new HashMap<>();
        final List<PomDependency> dependencies = new ArrayList<>();
    }

    private static final class PomDependency {
        String group;
        String artifact;
        String version;
        String scope = "compile";
        boolean optional;
    }
}
