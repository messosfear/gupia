package dev.gupia.ide.project;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import dev.gupia.ide.util.FileUtils;

/**
 * A deliberately small manifest merger. It pulls permissions, activities,
 * services and similar declarations out of AAR manifests. Full Gradle manifest
 * merging is much larger; this covers the declarations normal libraries use.
 */
public final class ManifestMerger {

    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";

    private ManifestMerger() {
    }

    public static File merge(Project project, List<File> libraryManifests, File output)
            throws Exception {
        if (libraryManifests.isEmpty()) {
            return project.manifest;
        }
        DocumentBuilderFactory factory = safeFactory();
        Document app = factory.newDocumentBuilder().parse(project.manifest);
        Element appRoot = app.getDocumentElement();
        Element appElement = firstChild(appRoot, "application");

        Set<String> permissions = new HashSet<>();
        NodeList existingPermissions = appRoot.getElementsByTagName("uses-permission");
        for (int i = 0; i < existingPermissions.getLength(); i++) {
            permissions.add(androidName((Element) existingPermissions.item(i)));
        }

        Set<String> appChildren = new HashSet<>();
        if (appElement != null) {
            for (Node node = appElement.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (node instanceof Element) {
                    appChildren.add(tagAndName((Element) node));
                }
            }
        }

        for (File manifest : libraryManifests) {
            String text = FileUtils.readText(manifest)
                    .replace("${applicationId}", project.packageName)
                    .replace("${packageName}", project.packageName)
                    .replace("${versionName}", project.versionName)
                    .replace("${versionCode}", String.valueOf(project.versionCode));
            Document library;
            try {
                library = factory.newDocumentBuilder().parse(new ByteArrayInputStream(
                        text.getBytes(StandardCharsets.UTF_8)));
            } catch (Exception ignored) {
                continue;
            }
            Element libraryRoot = library.getDocumentElement();
            String libraryPackage = libraryRoot.getAttribute("package");
            NodeList children = libraryRoot.getChildNodes();
            for (int i = 0; i < children.getLength(); i++) {
                Node node = children.item(i);
                if (!(node instanceof Element)) {
                    continue;
                }
                Element element = (Element) node;
                String tag = element.getTagName();
                if (tag.equals("uses-permission") || tag.equals("uses-permission-sdk-23")
                        || tag.equals("uses-feature") || tag.equals("permission")
                        || tag.equals("queries")) {
                    if (tag.equals("uses-permission")) {
                        String name = androidName(element);
                        if (!permissions.add(name)) {
                            continue;
                        }
                    }
                    Node imported = app.importNode(element, true);
                    resolveRelativeNames((Element) imported, libraryPackage);
                    appRoot.appendChild(imported);
                } else if (tag.equals("application") && appElement != null) {
                    NodeList appChildrenNodes = element.getChildNodes();
                    for (int j = 0; j < appChildrenNodes.getLength(); j++) {
                        Node child = appChildrenNodes.item(j);
                        if (!(child instanceof Element)) {
                            continue;
                        }
                        Element childElement = (Element) child;
                        String key = tagAndName(childElement);
                        if (appChildren.add(key)) {
                            Node imported = app.importNode(childElement, true);
                            resolveRelativeNames((Element) imported, libraryPackage);
                            appElement.appendChild(imported);
                        }
                    }
                }
            }
        }

        write(app, output);
        return output;
    }

    /**
     * Writes a manifest copy with the variant's android:debuggable value. This
     * is applied after dependency merging so build-type settings win over
     * library and source-manifest defaults.
     */
    public static File applyDebuggable(File input, File output, boolean debuggable)
            throws Exception {
        DocumentBuilderFactory factory = safeFactory();
        Document document = factory.newDocumentBuilder().parse(input);
        Element root = document.getDocumentElement();
        Element application = firstChild(root, "application");
        if (application == null) {
            application = document.createElement("application");
            root.appendChild(application);
        }
        application.setAttributeNS(ANDROID_NS, "android:debuggable",
                Boolean.toString(debuggable));
        write(document, output);
        return output;
    }

    private static void write(Document document, File output) throws Exception {
        File parent = output.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new java.io.IOException("Cannot create " + parent);
        }
        Transformer transformer = TransformerFactory.newInstance().newTransformer();
        transformer.setOutputProperty(OutputKeys.INDENT, "yes");
        transformer.setOutputProperty(OutputKeys.ENCODING, "utf-8");
        transformer.transform(new DOMSource(document), new StreamResult(output));
    }

    private static DocumentBuilderFactory safeFactory() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        try {
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        } catch (Exception ignored) {
        }
        try {
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        } catch (Exception ignored) {
        }
        return factory;
    }

    private static Element firstChild(Element root, String tag) {
        NodeList list = root.getElementsByTagName(tag);
        return list.getLength() == 0 ? null : (Element) list.item(0);
    }

    private static String androidName(Element element) {
        return element.getAttributeNS(ANDROID_NS, "name");
    }

    private static String tagAndName(Element element) {
        return element.getTagName() + "|" + androidName(element);
    }

    private static void resolveRelativeNames(Element element, String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return;
        }
        String tag = element.getTagName();
        if (tag.equals("activity") || tag.equals("service") || tag.equals("receiver")
                || tag.equals("provider") || tag.equals("activity-alias")
                || tag.equals("instrumentation")) {
            String name = element.getAttributeNS(ANDROID_NS, "name");
            if (!name.isEmpty() && !name.startsWith("@")) {
                element.setAttributeNS(ANDROID_NS, "android:name",
                        qualify(name, packageName));
            }
        }
        if (tag.equals("activity-alias")) {
            String target = element.getAttributeNS(ANDROID_NS, "targetActivity");
            if (!target.isEmpty() && !target.startsWith("@")) {
                element.setAttributeNS(ANDROID_NS, "android:targetActivity",
                        qualify(target, packageName));
            }
        }
        NodeList children = element.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child instanceof Element) {
                resolveRelativeNames((Element) child, packageName);
            }
        }
    }

    private static String qualify(String name, String packageName) {
        if (name.startsWith(".")) {
            return packageName + name;
        }
        if (!name.contains(".")) {
            return packageName + "." + name;
        }
        return name;
    }
}
