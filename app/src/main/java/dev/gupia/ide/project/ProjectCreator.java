package dev.gupia.ide.project;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

import dev.gupia.ide.util.FileUtils;

public final class ProjectCreator {

    private ProjectCreator() {
    }

    public static Project create(File workspace, String rawName, String rawPackage,
                                 ProjectType type) throws IOException {
        String name = FileUtils.sanitizeFileName(rawName);
        String pkg = ProjectLoader.safePackage(rawPackage);
        if (pkg.isEmpty() || !pkg.contains(".")) {
            pkg = "com.example." + name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        }
        File root = new File(workspace, name);
        if (root.exists()) {
            throw new IOException("Project already exists: " + root.getName());
        }
        if (!root.mkdirs()) {
            throw new IOException("Cannot create " + root);
        }
        if (type == ProjectType.ECLIPSE) {
            createEclipse(root, name, pkg);
        } else {
            createGradle(root, name, pkg);
        }
        return ProjectLoader.load(root);
    }

    private static void createGradle(File root, String name, String pkg) throws IOException {
        File app = new File(root, "app");
        String packagePath = pkg.replace('.', '/');
        File javaDir = new File(app, "src/main/java/" + packagePath);
        File resValues = new File(app, "src/main/res/values");
        File resLayout = new File(app, "src/main/res/layout");
        mkdirs(javaDir, resValues, resLayout, new File(app, "src/main/assets"));

        write(new File(root, "settings.gradle"),
                "rootProject.name = \"" + name + "\"\ninclude ':app'\n");
        write(new File(root, "build.gradle"),
                "plugins {\n"
                        + "    id 'com.android.application' version '8.7.3' apply false\n"
                        + "}\n");
        write(new File(root, "gradle.properties"),
                "android.useAndroidX=true\norg.gradle.jvmargs=-Xmx2048m\n");
        write(new File(app, "build.gradle"),
                "plugins {\n"
                        + "    id 'com.android.application'\n"
                        + "}\n\n"
                        + "android {\n"
                        + "    namespace '" + pkg + "'\n"
                        + "    compileSdk 35\n\n"
                        + "    defaultConfig {\n"
                        + "        applicationId '" + pkg + "'\n"
                        + "        minSdk 24\n"
                        + "        targetSdk 35\n"
                        + "        versionCode 1\n"
                        + "        versionName '1.0'\n"
                        + "    }\n\n"
                        + "    compileOptions {\n"
                        + "        sourceCompatibility JavaVersion.VERSION_1_7\n"
                        + "        targetCompatibility JavaVersion.VERSION_1_7\n"
                        + "    }\n"
                        + "}\n");
        write(new File(app, "src/main/AndroidManifest.xml"), manifest(pkg));
        write(new File(javaDir, "MainActivity.java"), mainActivity(pkg));
        write(new File(resLayout, "activity_main.xml"), layout());
        write(new File(resValues, "strings.xml"), strings(name));
        write(new File(resValues, "themes.xml"), themes());
    }

    private static void createEclipse(File root, String name, String pkg) throws IOException {
        String packagePath = pkg.replace('.', '/');
        File src = new File(root, "src/" + packagePath);
        File resValues = new File(root, "res/values");
        File resLayout = new File(root, "res/layout");
        mkdirs(src, resValues, resLayout, new File(root, "libs"), new File(root, "assets"));
        write(new File(root, ".project"),
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                        + "<projectDescription>\n"
                        + "  <name>" + name + "</name>\n"
                        + "  <buildSpec>\n"
                        + "    <buildCommand><name>com.android.ide.eclipse.adt.ResourceManagerBuilder</name></buildCommand>\n"
                        + "    <buildCommand><name>com.android.ide.eclipse.adt.PreCompilerBuilder</name></buildCommand>\n"
                        + "    <buildCommand><name>org.eclipse.jdt.core.javabuilder</name></buildCommand>\n"
                        + "    <buildCommand><name>com.android.ide.eclipse.adt.ApkBuilder</name></buildCommand>\n"
                        + "  </buildSpec>\n"
                        + "  <natures>\n"
                        + "    <nature>com.android.ide.eclipse.adt.AndroidNature</nature>\n"
                        + "    <nature>org.eclipse.jdt.core.javanature</nature>\n"
                        + "  </natures>\n"
                        + "</projectDescription>\n");
        write(new File(root, ".classpath"),
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                        + "<classpath>\n"
                        + "  <classpathentry kind=\"src\" path=\"src\"/>\n"
                        + "  <classpathentry kind=\"src\" path=\"gen\"/>\n"
                        + "  <classpathentry kind=\"con\" path=\"com.android.ide.eclipse.adt.ANDROID_FRAMEWORK\"/>\n"
                        + "  <classpathentry kind=\"con\" path=\"org.eclipse.jdt.launching.JRE_CONTAINER\"/>\n"
                        + "  <classpathentry kind=\"output\" path=\"bin/classes\"/>\n"
                        + "</classpath>\n");
        write(new File(root, "project.properties"), "target=android-35\n");
        write(new File(root, "AndroidManifest.xml"), manifest(pkg));
        write(new File(src, "MainActivity.java"), mainActivity(pkg));
        write(new File(resLayout, "activity_main.xml"), layout());
        write(new File(resValues, "strings.xml"), strings(name));
        write(new File(resValues, "themes.xml"), themes());
    }

    private static String manifest(String pkg) {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                + "    package=\"" + pkg + "\"\n"
                + "    android:versionCode=\"1\"\n"
                + "    android:versionName=\"1.0\">\n\n"
                + "    <uses-sdk android:minSdkVersion=\"24\" android:targetSdkVersion=\"35\" />\n\n"
                + "    <application\n"
                + "        android:allowBackup=\"true\"\n"
                + "        android:icon=\"@android:drawable/sym_def_app_icon\"\n"
                + "        android:label=\"@string/app_name\"\n"
                + "        android:theme=\"@android:style/Theme.Material.Light.NoActionBar\">\n"
                + "        <activity android:name=\".MainActivity\" android:exported=\"true\">\n"
                + "            <intent-filter>\n"
                + "                <action android:name=\"android.intent.action.MAIN\" />\n"
                + "                <category android:name=\"android.intent.category.LAUNCHER\" />\n"
                + "            </intent-filter>\n"
                + "        </activity>\n"
                + "    </application>\n"
                + "</manifest>\n";
    }

    private static String mainActivity(String pkg) {
        return "package " + pkg + ";\n\n"
                + "import android.app.Activity;\n"
                + "import android.os.Bundle;\n"
                + "import android.view.View;\n"
                + "import android.widget.Button;\n"
                + "import android.widget.TextView;\n"
                + "import android.widget.Toast;\n\n"
                + "public class MainActivity extends Activity {\n\n"
                + "    private int count;\n\n"
                + "    @Override\n"
                + "    protected void onCreate(Bundle savedInstanceState) {\n"
                + "        super.onCreate(savedInstanceState);\n"
                + "        setContentView(R.layout.activity_main);\n\n"
                + "        final TextView message = (TextView) findViewById(R.id.message);\n"
                + "        Button button = (Button) findViewById(R.id.button);\n"
                + "        button.setOnClickListener(new View.OnClickListener() {\n"
                + "            @Override\n"
                + "            public void onClick(View view) {\n"
                + "                count++;\n"
                + "                message.setText(getString(R.string.tapped, count));\n"
                + "                Toast.makeText(MainActivity.this, R.string.hello, Toast.LENGTH_SHORT).show();\n"
                + "            }\n"
                + "        });\n"
                + "    }\n"
                + "}\n";
    }

    private static String layout() {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                + "    android:layout_width=\"match_parent\"\n"
                + "    android:layout_height=\"match_parent\"\n"
                + "    android:gravity=\"center\"\n"
                + "    android:orientation=\"vertical\"\n"
                + "    android:padding=\"24dp\">\n\n"
                + "    <TextView\n"
                + "        android:id=\"@+id/message\"\n"
                + "        android:layout_width=\"wrap_content\"\n"
                + "        android:layout_height=\"wrap_content\"\n"
                + "        android:text=\"@string/welcome\"\n"
                + "        android:textSize=\"20sp\" />\n\n"
                + "    <Button\n"
                + "        android:id=\"@+id/button\"\n"
                + "        android:layout_width=\"wrap_content\"\n"
                + "        android:layout_height=\"wrap_content\"\n"
                + "        android:layout_marginTop=\"24dp\"\n"
                + "        android:text=\"@string/tap_me\" />\n"
                + "</LinearLayout>\n";
    }

    private static String strings(String name) {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<resources>\n"
                + "    <string name=\"app_name\">" + name + "</string>\n"
                + "    <string name=\"welcome\">Hello from " + name + "</string>\n"
                + "    <string name=\"tap_me\">Tap me</string>\n"
                + "    <string name=\"hello\">It works!</string>\n"
                + "    <string name=\"tapped\">Tapped %1$d times</string>\n"
                + "</resources>\n";
    }

    private static String themes() {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<resources>\n"
                + "    <style name=\"AppTheme\" parent=\"@android:style/Theme.Material.Light.NoActionBar\">\n"
                + "        <item name=\"android:colorAccent\">#1E6E58</item>\n"
                + "    </style>\n"
                + "</resources>\n";
    }

    private static void write(File file, String text) throws IOException {
        FileUtils.writeText(file, text);
    }

    private static void mkdirs(File... dirs) throws IOException {
        for (File dir : dirs) {
            if (!dir.exists() && !dir.mkdirs()) {
                throw new IOException("Cannot create " + dir);
            }
        }
    }
}
