package dev.gupia.ide.project;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ProjectLoaderTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void usesVariantSpecificApkFileNames() {
        Project project = new Project();
        project.name = "App";

        assertEquals("App-debug.apk", project.apkFileName(BuildVariant.DEBUG));
        assertEquals("App-release.apk", project.apkFileName(BuildVariant.RELEASE));
    }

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

    @Test
    public void loadsAdtLibraryReferencesFromProjectProperties() throws Exception {
        File workspace = temporaryFolder.newFolder("workspace");
        Project app = ProjectCreator.create(workspace, "App", "com.example.app",
                ProjectType.ECLIPSE);
        Project library = ProjectCreator.create(workspace, "Lib", "com.example.lib",
                ProjectType.ECLIPSE);

        ProjectLoader.addLibraryReference(app.root, library.root);
        Project loaded = ProjectLoader.load(app.root);

        assertEquals(1, loaded.libraryProjects.size());
        assertTrue(loaded.sourceDirs.contains(new File(library.root, "src")));
        assertTrue(loaded.resDirs.contains(new File(library.root, "res")));
        assertTrue(loaded.libraryManifests.contains(library.manifest));
        assertTrue(loaded.extraRPackages.contains("com.example.lib"));
    }


    @Test
    public void resolvesRelativeAdtLibraryReferences() throws Exception {
        File workspace = temporaryFolder.newFolder("workspace-relative");
        Project app = ProjectCreator.create(workspace, "RelativeApp", "com.example.relative",
                ProjectType.ECLIPSE);
        Project library = ProjectCreator.create(workspace, "RelativeLib", "com.example.relative.lib",
                ProjectType.ECLIPSE);
        dev.gupia.ide.util.FileUtils.writeText(new File(app.root, "project.properties"),
                "target=android-35\nandroid.library.reference.1=../RelativeLib\n");

        Project loaded = ProjectLoader.load(app.root);

        assertEquals(1, loaded.libraryProjects.size());
        assertTrue(loaded.sourceDirs.contains(new File(library.root, "src")));
    }


    @Test
    public void loadsLibrariesFromBothProjectAndDefaultProperties() throws Exception {
        File workspace = temporaryFolder.newFolder("workspace-two-properties");
        Project app = ProjectCreator.create(workspace, "TwoPropsApp", "com.example.twoprops",
                ProjectType.ECLIPSE);
        Project first = ProjectCreator.create(workspace, "FirstLib", "com.example.first",
                ProjectType.ECLIPSE);
        Project second = ProjectCreator.create(workspace, "SecondLib", "com.example.second",
                ProjectType.ECLIPSE);
        dev.gupia.ide.util.FileUtils.writeText(new File(app.root, "project.properties"),
                "target=android-35\nandroid.library.reference.1=\"../FirstLib\"\n");
        dev.gupia.ide.util.FileUtils.writeText(new File(app.root, "default.properties"),
                "target=android-35\nandroid.library.reference.1=../SecondLib\n");

        Project loaded = ProjectLoader.load(app.root);

        assertEquals(2, loaded.libraryProjects.size());
        assertTrue(loaded.sourceDirs.contains(new File(first.root, "src")));
        assertTrue(loaded.sourceDirs.contains(new File(second.root, "src")));
    }

    @Test
    public void loadsDuplicateLibraryKeysFromOnePropertiesFile() throws Exception {
        File workspace = temporaryFolder.newFolder("workspace-duplicate-keys");
        Project app = ProjectCreator.create(workspace, "DuplicateApp", "com.example.duplicate",
                ProjectType.ECLIPSE);
        Project first = ProjectCreator.create(workspace, "FirstDuplicateLib",
                "com.example.firstduplicate", ProjectType.ECLIPSE);
        Project second = ProjectCreator.create(workspace, "SecondDuplicateLib",
                "com.example.secondduplicate", ProjectType.ECLIPSE);
        Project third = ProjectCreator.create(workspace, "ThirdDuplicateLib",
                "com.example.thirdduplicate", ProjectType.ECLIPSE);
        dev.gupia.ide.util.FileUtils.writeText(new File(app.root, "project.properties"),
                "target=android-35\n"
                        + "android.library.reference.1=../FirstDuplicateLib\n"
                        + "android.library.reference.1=../SecondDuplicateLib\n"
                        + "android.library.reference.1=../ThirdDuplicateLib\n");

        Project loaded = ProjectLoader.load(app.root);

        assertEquals(3, loaded.libraryProjects.size());
        assertTrue(loaded.sourceDirs.contains(new File(first.root, "src")));
        assertTrue(loaded.sourceDirs.contains(new File(second.root, "src")));
        assertTrue(loaded.sourceDirs.contains(new File(third.root, "src")));
    }

    @Test
    public void loadsLibrariesReferencedByNestedLibraryProjects() throws Exception {
        File workspace = temporaryFolder.newFolder("workspace-nested-library");
        Project app = ProjectCreator.create(workspace, "NestedApp", "com.example.nested",
                ProjectType.ECLIPSE);
        Project parent = ProjectCreator.create(workspace, "ParentLib", "com.example.parent",
                ProjectType.ECLIPSE);
        Project child = ProjectCreator.create(workspace, "ChildLib", "com.example.child",
                ProjectType.ECLIPSE);
        dev.gupia.ide.util.FileUtils.writeText(new File(app.root, "project.properties"),
                "target=android-35\nandroid.library.reference.1=../ParentLib\n");
        dev.gupia.ide.util.FileUtils.writeText(new File(parent.root, "project.properties"),
                "target=android-35\nandroid.library.reference.1=../ChildLib\n");

        Project loaded = ProjectLoader.load(app.root);

        assertEquals(1, loaded.libraryProjects.size());
        assertTrue(loaded.sourceDirs.contains(new File(parent.root, "src")));
        assertTrue(loaded.sourceDirs.contains(new File(child.root, "src")));
        assertTrue(loaded.resDirs.contains(new File(child.root, "res")));
    }

    @Test
    public void mapsLegacySdcardPathsToPrimaryStorage() {
        assertEquals(Arrays.asList(
                        "/storage/emulated/0/AppProjects/apcbin/libs/baseact"),
                ProjectLoader.storageAliases(
                        "/sdcard/AppProjects/apcbin/libs/baseact"));
        assertEquals(Arrays.asList(
                        "/sdcard/AppProjects/apcbin/libs/baseact"),
                ProjectLoader.storageAliases(
                        "/storage/emulated/0/AppProjects/apcbin/libs/baseact"));
    }

    @Test
    public void loadsPlainAdtLibraryWithoutProjectMetadata() throws Exception {
        File workspace = temporaryFolder.newFolder("workspace-plain-library");
        Project app = ProjectCreator.create(workspace, "PlainApp", "com.example.plain",
                ProjectType.ECLIPSE);
        File library = new File(workspace, "PlainLib");
        dev.gupia.ide.util.FileUtils.writeText(new File(library, "AndroidManifest.xml"),
                "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" "
                        + "package=\"sleepchild.baseact\" />\n");
        dev.gupia.ide.util.FileUtils.writeText(
                new File(library, "src/sleepchild/baseact/BaseActivity.java"),
                "package sleepchild.baseact; public class BaseActivity {}\n");
        dev.gupia.ide.util.FileUtils.writeText(new File(app.root, "project.properties"),
                "target=android-35\nandroid.library.reference.1=../PlainLib\n");

        Project loaded = ProjectLoader.load(app.root);

        assertEquals(1, loaded.libraryProjects.size());
        assertTrue(loaded.sourceDirs.contains(new File(library, "src")));
    }

    @Test
    public void loadsAdtSourceFoldersFromHybridGradleLibrary() throws Exception {
        File workspace = temporaryFolder.newFolder("workspace-hybrid-library");
        Project app = ProjectCreator.create(workspace, "HybridApp", "com.example.hybrid",
                ProjectType.ECLIPSE);
        File library = new File(workspace, "HybridLib");
        dev.gupia.ide.util.FileUtils.writeText(new File(library, "build.gradle"),
                "plugins { id 'com.android.library' }\n");
        dev.gupia.ide.util.FileUtils.writeText(new File(library, "AndroidManifest.xml"),
                "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" "
                        + "package=\"sleepchild.hybrid\" />\n");
        dev.gupia.ide.util.FileUtils.writeText(
                new File(library, "src/sleepchild/hybrid/BaseActivity.java"),
                "package sleepchild.hybrid; public class BaseActivity {}\n");
        dev.gupia.ide.util.FileUtils.writeText(new File(app.root, "project.properties"),
                "target=android-35\nandroid.library.reference.1=../HybridLib\n");

        Project loaded = ProjectLoader.load(app.root);

        assertEquals(1, loaded.libraryProjects.size());
        assertTrue(loaded.sourceDirs.contains(new File(library, "src")));
    }

}
