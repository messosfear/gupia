package dev.gupia.ide.toolchain;

import java.io.File;
import java.io.IOException;

/**
 * Everything the build engine needs from the host environment. Android uses
 * {@link AndroidToolchain}; desktop unit tests use a plain JVM implementation.
 */
public interface BuildTools {

    File androidJar(int compileSdk) throws IOException;

    File aapt() throws IOException;

    /** May return null when alignment is unavailable. */
    File zipalign() throws IOException;

    ClassLoader ecjClassLoader() throws IOException;

    ClassLoader dxClassLoader() throws IOException;

    ClassLoader r8ClassLoader() throws IOException;

    File lambdaStubs() throws IOException;

    File nativeLibraryDir();
}
