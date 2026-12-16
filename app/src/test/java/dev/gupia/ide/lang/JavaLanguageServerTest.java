package dev.gupia.ide.lang;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.Assert.assertTrue;

public class JavaLanguageServerTest {

    @Test
    public void suggestsStandardJavaClasses() throws Exception {
        File work = Files.createTempDirectory("gupia-jdk").toFile();
        File jar = new File(work, "jdk.jar");
        try (JarOutputStream out = new JarOutputStream(new FileOutputStream(jar));
             InputStream in = java.util.ArrayList.class.getResourceAsStream("ArrayList.class")) {
            out.putNextEntry(new JarEntry("java/util/ArrayList.class"));
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            out.closeEntry();
        }

        JavaLanguageServer server = new JavaLanguageServer(work,
                Collections.emptyList(), null, Collections.singletonList(jar));
        server.index();
        List<JavaCompletion> completions = server.complete("ArrayL", 6, null);
        boolean found = false;
        for (JavaCompletion completion : completions) {
            if ("ArrayList".equals(completion.label)
                    && "java.util.ArrayList".equals(completion.importName)) {
                found = true;
                break;
            }
        }
        assertTrue("ArrayList should be suggested with its import", found);
    }

    @Test
    public void suggestsClassesFromLibraryJars() throws Exception {
        File work = Files.createTempDirectory("gupia-lib").toFile();
        File jar = new File(work, "library.jar");
        try (JarOutputStream out = new JarOutputStream(new FileOutputStream(jar));
             InputStream in = JavaImportEdit.class.getResourceAsStream("JavaImportEdit.class")) {
            out.putNextEntry(new JarEntry("dev/gupia/ide/lang/JavaImportEdit.class"));
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            out.closeEntry();
        }

        JavaLanguageServer server = new JavaLanguageServer(work,
                Collections.emptyList(), null, Collections.singletonList(jar));
        server.index();
        List<JavaCompletion> completions = server.complete("JavaImp", 7, null);
        boolean found = false;
        for (JavaCompletion completion : completions) {
            if ("JavaImportEdit".equals(completion.label)
                    && "dev.gupia.ide.lang.JavaImportEdit".equals(completion.importName)) {
                found = true;
                break;
            }
        }
        assertTrue("JavaImportEdit should be suggested with its import", found);
    }
}
