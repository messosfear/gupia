# Gupia

Gupia is an Android IDE that runs on the device. It opens Gradle or Eclipse
Android projects, edits Java and XML with syntax highlighting and completion,
and builds a signed, installable APK without a desktop.

The build pipeline is deliberately small and transparent:

```
Gradle / Eclipse project
        |
        v
   aapt  ->  resources.ap_ + R.java
        |
        v
   ECJ   ->  .class files
        |
        v
 R8      ->  classes.dex  (when shrinking is enabled; dx otherwise)
        |
        v
 packager -> unsigned.apk
        |
        v
 v1 JAR signature -> signed-v1.apk
        |
        v
 zipalign -> aligned.apk
        |
        v
 v2 APK Signature Scheme -> signed.apk
```

## What is included

- **Project support**
  - Gradle projects with `settings.gradle`, `app/build.gradle`, `namespace`,
    `applicationId`, `minSdk`, `targetSdk`, `versionCode` and `versionName`.
  - Eclipse ADT projects with `AndroidManifest.xml`, `.classpath`,
    `project.properties` and `src/` + `res/`.
  - ADT library projects through `android.library.reference.N=/path/to/project`.
    Library sources, resources, assets, JNI libraries, JARs, AARs and manifest
    components are merged into the application project.
  - Local JARs, local AARs and Maven coordinates. The resolver follows POM
    parents and transitive dependencies and caches artifacts on disk.
- **On-device toolchain**
  - `aapt` native binary for resource compilation, `R.java` generation and
    asset packaging.
  - Eclipse ECJ for Java compilation.
  - R8 for code shrinking and dexing when enabled. When shrinking is off, the
    dexer is selectable: Auto (D8 on Android 8.0+, dx below), D8, or dx. The
    default is dx to avoid loading optional tools. D8 falls back to dx.
  - `zipalign` for 4-byte alignment.
  - A small v1 JAR signer and a from-scratch APK Signature Scheme v2 signer.
- **Editor**
  - [Sora Editor](https://github.com/Rosemoe/sora-editor) (`io.github.rosemoe:editor`)
    provides the editing surface, incremental highlighting, completion UI,
    undo/redo, find/replace, line numbers, text actions and large-file handling.
  - Java highlighting and completion use Sora's `language-java` module together
    with the project index, `android.jar` class names, project/local JAR class
    names and reflection over framework members. Unimported classes are
    suggested too; accepting one inserts its import when needed. Resolved
    dependency JARs are indexed after a successful build.
  - XML, Gradle and properties highlighting use small Sora language adapters.
  - Kotlin highlighting and completion through the built-in Kotlin plugin.
  - Tabs, go-to-line and the IDE's find/replace bar.
  - Editor color schemes. Built-in Gupia Dark can be duplicated, and custom
    schemes can be created, edited, exported as JSON, and selected in
    Settings. The color picker edits background, text, gutter, current-line,
    selection, syntax, XML tag/attribute and completion colors. The same active
    scheme is used for Java, XML, Gradle and properties files.
  - Plugin API for external language and command plugins, with a Plugins screen
    for enabling, disabling and installing plugin folders.
  - Built-in shell plugin for running `/system/bin/sh` commands in the project
    directory.
- **Build and install**
  - Build console with per-step progress. Output and Problems tabs separate the
    raw log from parsed warnings and errors. Each problem can be tapped to copy
    the error, copy its file path, or open the affected file at the reported
    line.
  - Code shrinking with R8, enabled by default and switchable in Settings.
  - Dexer choice for unshrunk builds: Auto, D8, or dx. The default is dx.
  - Custom ECJ flags, configured in Settings and appended to the compiler
    command line.
  - Debug and release variants. Debug builds are marked debuggable and use a
    generated debug key. Release builds are not debuggable, require an imported
    signing keystore, and produce a separate `-release.apk`. Both variants use
    the same resource, dex and packaging pipeline; a larger release APK is
    normally caused by the release signing key/certificate. The build log
    reports the unsigned and signed sizes.
  - Debug keystore generated on first use, or import a PKCS#12 or JKS keystore
    in Settings.
  - Share or install the finished APK through a `FileProvider`.
  - File-tree folder actions include importing a file into that folder with the
    system document picker.

## Signing

Gupia's own debug builds are signed with `gupia-debug.jks` in the repository
root. The Gradle debug signing config uses alias `gupia` and the password
`gupia12` for both the store and key. This is a debug key only; do not use it
for Play Store or production releases. Keeping it in the repository gives local
and CI builds the same certificate, so they can update each other. If an older
Gupia build was signed with a different debug key, uninstall it once before
installing the first build signed with this key.

Debug builds always use a separate debug key generated on the device. Release
builds use the PKCS#12 or JKS keystore imported in Settings; Gupia refuses to
create a release APK without one. The debug key is stored at:

`/data/user/0/dev.gupia.ide/files/keys/gupia-debug.p12`

The alias and password are both `gupia`. This file is in Gupia's private app
storage and is normally not browsable without root. Import a real release
keystore in Settings to sign distributable apps.

## Build the IDE

Requirements:

- JDK 17
- Android SDK with platform 35 and build-tools 35.0.0
- `ANDROID_HOME` or `ANDROID_SDK_ROOT` pointing at the SDK

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

Run the host unit tests with:

```bash
./gradlew :app:testDebugUnitTest
```

## Use the IDE

1. Install and open Gupia.
2. Grant all-files access when the storage banner asks for it. This lets Gupia
   read and write projects in `Documents/GupiaProjects`.
3. Create a project or import a folder. Both Gradle and Eclipse layouts are
   detected automatically.
4. Edit files in the file tree, then press **Build** and choose **Debug** or
   **Release**.
5. The first build extracts `android.jar`, ECJ, dx and the native tools from the
   APK into app-private storage. R8/D8 are extracted only when a shrink build or
   the D8/Auto dexer option needs them. Later builds reuse the tools and cached
   R8 classloader.
6. To use an ADT library project, open the application project and choose
   **Add library project** from the overflow menu. Gupia appends
   `android.library.reference.N=/path/to/library` to `project.properties`.
7. When the build finishes, use **Install** or **Share**.

## Toolchain details

- The bundled `android.jar` is Android 35. A different SDK can be selected in
  Settings; Gupia looks for `platforms/android-<api>/android.jar`.
- ECJ, R8 and D8 run in-process through `DexClassLoader` from `classes.dex`
  archives stored in `assets/tools/`. R8 is version 8.2.33. R8 is loaded only
  for shrink builds. D8 is loaded only when Auto/D8 is selected or R8 fails.
  The classloader is cached for later builds. The default unshrunk dexer is
  `dx`, which does not load R8/D8. Extra ECJ flags from Settings are appended
  before the source file list; quoted values are kept together.
- `aapt` and `zipalign` are packaged as `jniLibs/*/libaapt.so` and
  `libzipalign.so`, then executed from `nativeLibraryDir`. Their shared-library
  dependencies are packaged next to them and found through
  `LD_LIBRARY_PATH`.
- The v2 signer implements the APK Signing Block, chunked SHA-256 content
  digests, the signer block, and the RSA PKCS#1 v1.5 SHA-256 signature record.
- v1 signing is included for devices below API 24. The generated projects use
  `minSdk 24`, where the v2 signature is sufficient.

## Limitations

- The Java compiler runs at source level 7. The bundled ECJ does not support
  Java 8 language features.
- Kotlin is highlighted and completed in the editor, but it is not compiled.
  Use Java projects for on-device builds. See `docs/PLUGINS.md` for the plugin
  API and packaging instructions.
- The manifest merger is intentionally small. It handles permissions,
  activities, services, receivers, providers and similar declarations from AAR
  and ADT library manifests, but it is not a complete Gradle manifest merger.
- Gradle itself is not executed. Gupia reads the Gradle model and builds with
  its own aapt/ECJ/dex pipeline.
- AAPT2 and resource shrinking are not included. R8 shrinks code only; the
  current AAPT1 resource pipeline does not produce the proto resource table
  needed by R8's resource shrinker.
- The bundled tools keep their upstream licenses: aapt, dx, R8/D8 and zipalign
  are Apache 2.0; Eclipse ECJ is EPL-2.0; `android.jar` comes from the Android
  SDK.
