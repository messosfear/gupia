package dev.gupia.ide.project;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Collections;

import dev.gupia.ide.util.FileUtils;

import static org.junit.Assert.assertTrue;

public class ManifestMergerTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void appliesVariantDebuggableFlag() throws Exception {
        File appManifest = temporaryFolder.newFile("variant-manifest.xml");
        FileUtils.writeText(appManifest,
                "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" "
                        + "package=\"com.example.app\"><application "
                        + "android:debuggable=\"true\" /></manifest>");
        File debug = new File(temporaryFolder.getRoot(), "debug/AndroidManifest.xml");
        File release = new File(temporaryFolder.getRoot(), "release/AndroidManifest.xml");

        ManifestMerger.applyDebuggable(appManifest, debug, true);
        ManifestMerger.applyDebuggable(appManifest, release, false);

        assertTrue(FileUtils.readText(debug).contains("android:debuggable=\"true\""));
        assertTrue(FileUtils.readText(release).contains("android:debuggable=\"false\""));
    }

    @Test
    public void qualifiesRelativeNamesFromLibraryManifests() throws Exception {
        File appManifest = temporaryFolder.newFile("app-manifest.xml");
        FileUtils.writeText(appManifest,
                "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" "
                        + "package=\"com.example.app\"><application /></manifest>");
        File libraryManifest = temporaryFolder.newFile("lib-manifest.xml");
        FileUtils.writeText(libraryManifest,
                "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" "
                        + "package=\"com.example.lib\"><application>"
                        + "<activity android:name=\".LibActivity\" /></application></manifest>");

        Project project = new Project();
        project.manifest = appManifest;
        project.packageName = "com.example.app";
        project.versionName = "1.0";
        project.versionCode = 1;
        File output = new File(temporaryFolder.getRoot(), "merged.xml");
        ManifestMerger.merge(project, Collections.singletonList(libraryManifest), output);

        String merged = FileUtils.readText(output);
        assertTrue(merged.contains("android:name=\"com.example.lib.LibActivity\""));
    }
}
