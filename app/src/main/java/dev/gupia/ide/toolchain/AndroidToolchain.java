package dev.gupia.ide.toolchain;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.system.ErrnoException;
import android.system.Os;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import dalvik.system.DexClassLoader;
import dev.gupia.ide.util.FileUtils;
import dev.gupia.ide.util.Prefs;

/**
 * Owns the on-device copy of the toolchain: android.jar, ECJ, dx, aapt and
 * zipalign. Tools are bundled in the APK and extracted on first use. R8/D8 are
 * optional and extracted only when a shrink build or the D8/Auto dexer needs
 * them.
 */
public final class AndroidToolchain implements BuildTools {

    public interface Progress {
        void onProgress(String message, int percent);
    }

    private static final String ASSET_ANDROID_JAR = "sdk/android.jar";
    private static final String ASSET_ECJ = "tools/ecj-tool.zip";
    private static final String ASSET_ECJ_RESOURCES = "tools/ecj-resources.zip";
    private static final String ASSET_DX = "tools/dx-tool.zip";
    private static final String ASSET_R8 = "tools/r8-tool.zip";
    private static final String ASSET_R8_RESOURCES = "tools/r8-resources.zip";
    private static final String ASSET_LAMBDA_STUBS = "tools/core-lambda-stubs.jar";
    private static final String ECJ_RESOURCES_VERSION = "3.7.2";
    private static final String ECJ_RESOURCES_MARKER = "ecj-resources.version";

    private final Context context;
    private File extractedJar;
    private File ecjZip;
    private File dxZip;
    private File lambdaStubs;
    private volatile ClassLoader r8Loader;

    public AndroidToolchain(Context context) {
        this.context = context.getApplicationContext();
    }

    public File toolsDir() {
        return new File(context.getFilesDir(), "tools");
    }

    public File sdkDir() {
        return new File(context.getFilesDir(), "sdk");
    }

    public boolean isReady() {
        return aaptOrNull() != null && findAndroidJar(35) != null
                && new File(toolsDir(), "ecj-tool.zip").isFile()
                && ecjResourcesReady()
                && new File(toolsDir(), "dx-tool.zip").isFile();
    }

    public String status() {
        if (aaptOrNull() == null) {
            return "aapt is missing for " + Build.SUPPORTED_ABIS[0];
        }
        if (findAndroidJar(35) == null) {
            return "android.jar is not installed";
        }
        if (!new File(toolsDir(), "ecj-tool.zip").isFile()) {
            return "Java compiler is not installed";
        }
        if (!ecjResourcesReady()) {
            return "Java compiler resources are not installed";
        }
        if (!new File(toolsDir(), "dx-tool.zip").isFile()) {
            return "DEX compiler is not installed";
        }
        return "Toolchain ready";
    }

    public void installIfNeeded(Progress progress) throws IOException {
        r8Loader = null;
        File tools = toolsDir();
        File sdk = sdkDir();
        if (!tools.exists() && !tools.mkdirs()) {
            throw new IOException("Cannot create " + tools);
        }
        if (!sdk.exists() && !sdk.mkdirs()) {
            throw new IOException("Cannot create " + sdk);
        }

        if (progress != null) {
            progress.onProgress("Preparing android.jar", 5);
        }
        File targetJar = new File(sdk, "android.jar");
        if (!targetJar.isFile() || targetJar.length() == 0) {
            if (assetExists(ASSET_ANDROID_JAR)) {
                copyAsset(ASSET_ANDROID_JAR, targetJar);
            } else {
                downloadPlatform(35, targetJar, progress);
            }
        }
        extractedJar = targetJar;

        if (progress != null) {
            progress.onProgress("Preparing Java compiler", 45);
        }
        ecjZip = new File(tools, "ecj-tool.zip");
        if (!ecjZip.isFile() && assetExists(ASSET_ECJ)) {
            copyAsset(ASSET_ECJ, ecjZip);
        }
        makeReadOnly(ecjZip);
        installEcjResources(tools);
        if (progress != null) {
            progress.onProgress("Preparing DEX compiler", 70);
        }
        dxZip = new File(tools, "dx-tool.zip");
        if (!dxZip.isFile() && assetExists(ASSET_DX)) {
            copyAsset(ASSET_DX, dxZip);
        }
        makeReadOnly(dxZip);
        lambdaStubs = new File(tools, "core-lambda-stubs.jar");
        if (!lambdaStubs.isFile() && assetExists(ASSET_LAMBDA_STUBS)) {
            copyAsset(ASSET_LAMBDA_STUBS, lambdaStubs);
        }
        if (progress != null) {
            progress.onProgress("Toolchain ready", 100);
        }
    }

    public void installIfNeeded() throws IOException {
        installIfNeeded(null);
    }

    private File aaptOrNull() {
        File file = new File(context.getApplicationInfo().nativeLibraryDir, "libaapt.so");
        return file.isFile() ? file : null;
    }

    @Override
    public File androidJar(int compileSdk) throws IOException {
        File sdk = Prefs.sdkDir(context);
        if (sdk != null) {
            File found = findInSdk(sdk, compileSdk);
            if (found != null) {
                return found;
            }
        }
        File bundled = findAndroidJar(compileSdk);
        if (bundled != null) {
            return bundled;
        }
        if (extractedJar == null) {
            File target = new File(sdkDir(), "android.jar");
            if (!target.isFile()) {
                installIfNeeded();
            }
            extractedJar = target;
        }
        if (!extractedJar.isFile()) {
            throw new IOException("android.jar is not available. Open Settings and select an "
                    + "Android SDK folder, or let Gupia download the platform.");
        }
        return extractedJar;
    }

    private File findAndroidJar(int compileSdk) {
        File sdk = Prefs.sdkDir(context);
        if (sdk != null) {
            File found = findInSdk(sdk, compileSdk);
            if (found != null) {
                return found;
            }
        }
        File bundled = new File(sdkDir(), "android.jar");
        return bundled.isFile() ? bundled : null;
    }

    private File findInSdk(File sdk, int compileSdk) {
        File direct = new File(sdk, "android.jar");
        if (direct.isFile()) {
            return direct;
        }
        File exact = new File(sdk, "platforms/android-" + compileSdk + "/android.jar");
        if (exact.isFile()) {
            return exact;
        }
        File platforms = new File(sdk, "platforms");
        File[] dirs = platforms.listFiles();
        if (dirs != null) {
            File best = null;
            int bestApi = -1;
            for (File dir : dirs) {
                String name = dir.getName();
                if (!name.startsWith("android-")) {
                    continue;
                }
                try {
                    int api = Integer.parseInt(name.substring("android-".length()));
                    File jar = new File(dir, "android.jar");
                    if (jar.isFile() && (best == null || api > bestApi)) {
                        best = jar;
                        bestApi = api;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            if (best != null) {
                return best;
            }
        }
        return null;
    }

    @Override
    public File aapt() throws IOException {
        File aapt = aaptOrNull();
        if (aapt == null) {
            throw new IOException("aapt is not bundled for " + Build.SUPPORTED_ABIS[0]
                    + ". Build the app with the toolchain fetch task.");
        }
        return aapt;
    }

    @Override
    public File zipalign() throws IOException {
        File file = new File(context.getApplicationInfo().nativeLibraryDir, "libzipalign.so");
        return file.isFile() ? file : null;
    }

    @Override
    public ClassLoader ecjClassLoader() throws IOException {
        if (!ecjResourcesReady()) {
            installIfNeeded();
        }
        if (!ecjResourcesReady()) {
            throw new IOException("Java compiler resources are missing");
        }
        return dexLoader("ecj-tool.zip", ecjResourcesDir());
    }

    @Override
    public ClassLoader dxClassLoader() throws IOException {
        return dexLoader("dx-tool.zip", null);
    }

    @Override
    public synchronized ClassLoader r8ClassLoader() throws IOException {
        if (r8Loader != null && r8ToolReady()) {
            return r8Loader;
        }
        r8Loader = null;
        if (!isReady()) {
            installIfNeeded();
        }
        installR8IfNeeded();
        if (!r8ToolReady()) {
            throw new IOException("R8 shrinker is missing from the bundled toolchain");
        }
        r8Loader = dexLoader("r8-tool.zip", r8ResourcesDir());
        return r8Loader;
    }

    private ClassLoader dexLoader(String name, File resourcesDir) throws IOException {
        File zip = new File(toolsDir(), name);
        if (!zip.isFile()) {
            installIfNeeded();
        }
        if (!zip.isFile()) {
            throw new IOException("Tool archive is missing: " + name);
        }
        makeReadOnly(zip);
        File optimized = new File(context.getCodeCacheDir(), "gupia-tools");
        if (!optimized.exists() && !optimized.mkdirs()) {
            throw new IOException("Cannot create " + optimized);
        }
        if (resourcesDir != null) {
            return new ResourceDexClassLoader(zip.getAbsolutePath(), optimized.getAbsolutePath(),
                    null, AndroidToolchain.class.getClassLoader(), resourcesDir);
        }
        return new DexClassLoader(zip.getAbsolutePath(), optimized.getAbsolutePath(),
                null, AndroidToolchain.class.getClassLoader());
    }

    private File ecjResourcesDir() {
        return new File(toolsDir(), "ecj-resources");
    }

    private File r8ResourcesDir() {
        return new File(toolsDir(), "r8-resources");
    }

    private boolean r8ToolReady() {
        return new File(toolsDir(), "r8-tool.zip").isFile() && r8ResourcesReady();
    }

    private boolean r8ResourcesReady() {
        return new File(r8ResourcesDir(), "resources/new_api_database.ser").isFile()
                && new File(r8ResourcesDir(), "r8-version.properties").isFile();
    }

    private synchronized void installR8IfNeeded() throws IOException {
        if (r8ToolReady()) {
            return;
        }
        r8Loader = null;
        File tools = toolsDir();
        if (!tools.exists() && !tools.mkdirs()) {
            throw new IOException("Cannot create " + tools);
        }
        File zip = new File(tools, "r8-tool.zip");
        if (!zip.isFile() && assetExists(ASSET_R8)) {
            copyAsset(ASSET_R8, zip);
        }
        if (!zip.isFile()) {
            throw new IOException("R8 shrinker is not bundled");
        }
        makeReadOnly(zip);
        installR8Resources(tools);
    }

    private void installR8Resources(File tools) throws IOException {
        if (r8ResourcesReady()) {
            return;
        }
        File zip = new File(tools, "r8-resources.zip");
        if (!zip.isFile() && assetExists(ASSET_R8_RESOURCES)) {
            copyAsset(ASSET_R8_RESOURCES, zip);
        }
        if (!zip.isFile()) {
            throw new IOException("R8 resources are not bundled");
        }
        File destination = r8ResourcesDir();
        if (destination.exists()) {
            FileUtils.deleteRecursive(destination);
        }
        if (!destination.mkdirs()) {
            throw new IOException("Cannot create " + destination);
        }
        extractZip(zip, destination);
    }

    private boolean ecjResourcesReady() {
        File dir = ecjResourcesDir();
        if (!new File(dir, "org/eclipse/jdt/internal/compiler/batch/messages.properties").isFile()
                || !new File(dir, "org/eclipse/jdt/internal/compiler/messages.properties").isFile()
                || !new File(dir, "org/eclipse/jdt/internal/compiler/problem/messages.properties").isFile()
                || !new File(dir, "org/eclipse/jdt/internal/compiler/parser/parser1.rsc").isFile()
                || !new File(dir, "org/eclipse/jdt/internal/compiler/parser/readableNames.properties").isFile()) {
            return false;
        }
        File marker = new File(dir, ECJ_RESOURCES_MARKER);
        if (!marker.isFile()) {
            return false;
        }
        try (InputStream in = new FileInputStream(marker)) {
            byte[] buffer = new byte[64];
            int read = in.read(buffer);
            return read > 0 && new String(buffer, 0, read).trim().equals(ECJ_RESOURCES_VERSION);
        } catch (IOException e) {
            return false;
        }
    }

    private void installEcjResources(File tools) throws IOException {
        if (ecjResourcesReady()) {
            return;
        }
        File zip = new File(tools, "ecj-resources.zip");
        if (assetExists(ASSET_ECJ_RESOURCES)) {
            copyAsset(ASSET_ECJ_RESOURCES, zip);
        }
        if (!zip.isFile()) {
            throw new IOException("Java compiler resources are not bundled");
        }
        File destination = ecjResourcesDir();
        if (destination.exists()) {
            FileUtils.deleteRecursive(destination);
        }
        if (!destination.mkdirs()) {
            throw new IOException("Cannot create " + destination);
        }
        extractZip(zip, destination);
    }

    private void extractZip(File zip, File destination) throws IOException {
        String root = destination.getCanonicalPath() + File.separator;
        try (ZipInputStream in = new ZipInputStream(new BufferedInputStream(
                new FileInputStream(zip)))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                File out = new File(destination, entry.getName());
                String path = out.getCanonicalPath();
                if (!path.startsWith(root)) {
                    throw new IOException("Invalid archive entry: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    if (!out.exists() && !out.mkdirs()) {
                        throw new IOException("Cannot create " + out);
                    }
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) {
                    throw new IOException("Cannot create " + parent);
                }
                try (OutputStream output = new BufferedOutputStream(new FileOutputStream(out))) {
                    FileUtils.copy(in, output);
                }
            }
        }
    }

    private static final class ResourceDexClassLoader extends DexClassLoader {
        private final File resourcesDir;

        ResourceDexClassLoader(String dexPath, String optimizedDirectory,
                               String librarySearchPath, ClassLoader parent, File resourcesDir) {
            super(dexPath, optimizedDirectory, librarySearchPath, parent);
            this.resourcesDir = resourcesDir;
        }

        private File resource(String name) {
            File file = new File(resourcesDir, name);
            return file.isFile() ? file : null;
        }

        @Override
        public URL getResource(String name) {
            File file = resource(name);
            if (file != null) {
                try {
                    return file.toURI().toURL();
                } catch (MalformedURLException ignored) {
                }
            }
            return super.getResource(name);
        }

        @Override
        public InputStream getResourceAsStream(String name) {
            File file = resource(name);
            if (file != null) {
                try {
                    return new FileInputStream(file);
                } catch (IOException ignored) {
                }
            }
            return super.getResourceAsStream(name);
        }
    }

    private static void makeReadOnly(File file) throws IOException {
        if (!file.isFile()) {
            return;
        }
        if (file.canWrite()) {
            file.setReadOnly();
        }
        if (file.canWrite()) {
            try {
                Os.chmod(file.getAbsolutePath(), 0444);
            } catch (ErrnoException e) {
                throw new IOException("Cannot make tool archive read-only: " + file, e);
            }
        }
        if (file.canWrite()) {
            throw new IOException("Cannot make tool archive read-only: " + file);
        }
    }

    @Override
    public File lambdaStubs() {
        return lambdaStubs != null ? lambdaStubs
                : new File(toolsDir(), "core-lambda-stubs.jar");
    }

    @Override
    public File nativeLibraryDir() {
        return new File(context.getApplicationInfo().nativeLibraryDir);
    }

    private boolean assetExists(String name) {
        try {
            context.getAssets().open(name).close();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private void copyAsset(String asset, File destination) throws IOException {
        File parent = destination.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create " + parent);
        }
        File temp = new File(destination.getParentFile(), destination.getName() + ".part");
        try (InputStream in = new BufferedInputStream(context.getAssets().open(asset));
             OutputStream out = new BufferedOutputStream(new FileOutputStream(temp))) {
            FileUtils.copy(in, out);
        }
        if (!temp.renameTo(destination)) {
            if (!destination.delete() || !temp.renameTo(destination)) {
                throw new IOException("Cannot install " + destination);
            }
        }
    }

    private void downloadPlatform(int api, File destination, Progress progress) throws IOException {
        String[] suffixes = {"_r02", "_r01", ""};
        IOException last = null;
        for (String suffix : suffixes) {
            String url = "https://dl.google.com/android/repository/platform-"
                    + api + suffix + ".zip";
            File zip = new File(context.getCacheDir(), "platform-" + api + ".zip");
            try {
                download(url, zip, progress);
                extractAndroidJar(zip, destination);
                if (zip.delete()) {
                    zip = null;
                }
                return;
            } catch (IOException e) {
                last = e;
            }
        }
        throw last != null ? last : new IOException("Cannot download android.jar");
    }

    private void download(String urlText, File destination, Progress progress) throws IOException {
        HttpURLConnection connection = null;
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
            long total = connection.getContentLengthLong();
            try (InputStream in = new BufferedInputStream(connection.getInputStream());
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(destination))) {
                byte[] buffer = new byte[64 * 1024];
                long readTotal = 0;
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                    readTotal += read;
                    if (progress != null && total > 0) {
                        int percent = (int) (readTotal * 40 / total);
                        progress.onProgress("Downloading Android platform", percent);
                    }
                }
            }
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private void extractAndroidJar(File zip, File destination) throws IOException {
        try (ZipInputStream in = new ZipInputStream(new BufferedInputStream(
                new java.io.FileInputStream(zip)))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                String name = entry.getName();
                if (!entry.isDirectory() && name.endsWith("/android.jar")
                        && name.startsWith("android-")) {
                    File parent = destination.getParentFile();
                    if (parent != null && !parent.exists() && !parent.mkdirs()) {
                        throw new IOException("Cannot create " + parent);
                    }
                    try (OutputStream out = new BufferedOutputStream(
                            new FileOutputStream(destination))) {
                        FileUtils.copy(in, out);
                    }
                    return;
                }
            }
        }
        throw new IOException("android.jar not found in platform archive");
    }

    public String abiSummary() {
        return String.format(Locale.ROOT, "%s (%d ABIs)", Build.SUPPORTED_ABIS[0],
                Build.SUPPORTED_ABIS.length);
    }

    public int packageVersion() {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return 0;
        }
    }
}
