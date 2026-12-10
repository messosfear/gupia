package dev.gupia.ide.project;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ProjectLoaderTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void createsAndLoadsGradleProject() throws Exception {
        File workspace = temporaryFolder.newFolder("workspace");
        Project created = ProjectCreator.create(workspace, "GradleApp", "com.example.gradleapp",
                ProjectType.GRADLE);

        assertEquals(ProjectType.GRADLE, created.type);
        assertEquals("com.example.gradleapp", created.packageName);
        assertTrue(created.manifest.isFile());
        assertTrue(new File(created.root, "app/src/main/java/com/example/gradleapp/MainActivity.java")
                .isFile());

        Project loaded = ProjectLoader.load(created.root);
        assertEquals(ProjectType.GRADLE, loaded.type);
        assertEquals("com.example.gradleapp", loaded.packageName);
        assertEquals(35, loaded.compileSdk);
        assertEquals(24, loaded.minSdk);
        assertTrue(loaded.sourceDirs.contains(
                new File(created.root, "app/src/main/java")));
    }

    @Test
    public void createsAndLoadsEclipseProjectWithManifestPackage() throws Exception {
        File workspace = temporaryFolder.newFolder("workspace");
        Project created = ProjectCreator.create(workspace, "EclipseApp", "com.example.eclipseapp",
                ProjectType.ECLIPSE);

        assertEquals(ProjectType.ECLIPSE, created.type);
        assertEquals("com.example.eclipseapp", created.packageName);
        assertTrue(created.manifest.isFile());
        assertTrue(new File(created.root, "src/com/example/eclipseapp/MainActivity.java").isFile());

        Project loaded = ProjectLoader.load(created.root);
        assertEquals(ProjectType.ECLIPSE, loaded.type);
        assertEquals("com.example.eclipseapp", loaded.packageName);
        assertEquals(35, loaded.compileSdk);
        assertEquals(24, loaded.minSdk);
    }
}
