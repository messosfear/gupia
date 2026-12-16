package dev.gupia.ide.toolchain;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import static org.junit.Assert.assertTrue;

public class R8DexerTest {

    @Test
    public void keepsManifestComponents() throws Exception {
        File manifest = File.createTempFile("manifest", ".xml");
        try {
            String xml = "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" "
                    + "package=\"com.example\">"
                    + "<application android:name=\".App\">"
                    + "<activity android:name=\".MainActivity\"/>"
                    + "<service android:name=\"com.example.SyncService\"/>"
                    + "<receiver android:name=\".BootReceiver\"/>"
                    + "<provider android:name=\".DataProvider\"/>"
                    + "<activity-alias android:name=\".Alias\" "
                    + "android:targetActivity=\".MainActivity\"/>"
                    + "</application></manifest>";
            Files.write(manifest.toPath(), xml.getBytes(StandardCharsets.UTF_8));
            List<String> rules = R8Dexer.keepRules(manifest, null);
            assertTrue(rules.contains("-keep class com.example.App { *; }"));
            assertTrue(rules.contains("-keep class com.example.MainActivity { *; }"));
            assertTrue(rules.contains("-keep class com.example.SyncService { *; }"));
            assertTrue(rules.contains("-keep class com.example.BootReceiver { *; }"));
            assertTrue(rules.contains("-keep class com.example.DataProvider { *; }"));
            assertTrue(rules.contains("-keep class com.example.Alias { *; }"));
        } finally {
            manifest.delete();
        }
    }
}
