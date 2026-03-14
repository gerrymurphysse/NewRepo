package com.zerotier.niagara;

import java.io.*;
import java.nio.file.*;
import java.util.logging.Logger;

/**
 * NativeLibLoader
 *
 * Extracts and loads the libzt native shared library from the embedded
 * libzt-java.jar (or the driver JAR itself if natives are bundled).
 *
 * libzt ships its native code inside the JAR under paths like:
 *   libzt.so        (Linux x86-64)
 *   libzt.dylib     (macOS)
 *   libzt.dll       (Windows)
 *
 * Within an OSGi/Niagara environment the classloader may be isolated,
 * so we extract the native to a temp directory and call System.load()
 * with the absolute path rather than System.loadLibrary().
 *
 * This class is safe to call multiple times (idempotent).
 */
public final class NativeLibLoader {

    private static final Logger LOG = Logger.getLogger(NativeLibLoader.class.getName());

    private static volatile boolean loaded = false;
    private static final Object LOCK = new Object();

    /** Platform-specific native library name inside the JAR */
    private static final String NATIVE_LIB_NAME = nativeLibName();

    private NativeLibLoader() {}

    /**
     * Ensures the native ZeroTier library is loaded.  Must be called before
     * any ZeroTierNode or ZeroTierSocket usage.
     *
     * @throws UnsatisfiedLinkError if the native library cannot be found or loaded
     */
    public static void ensureLoaded() {
        if (loaded) return;
        synchronized (LOCK) {
            if (loaded) return;
            loadNative();
            loaded = true;
        }
    }

    // -------------------------------------------------------------------------
    // Private helpers
    // -------------------------------------------------------------------------

    private static void loadNative() {
        // 1. Try System.loadLibrary first (works if the JVM library path is set)
        try {
            System.loadLibrary("zt");
            LOG.info("[ZeroTier] Loaded libzt via System.loadLibrary(\"zt\")");
            return;
        } catch (UnsatisfiedLinkError ignored) {
            // fall through to extraction
        }

        // 2. Extract from JAR and load by absolute path
        Path tempLib = extractNativeToTemp();
        System.load(tempLib.toAbsolutePath().toString());
        LOG.info("[ZeroTier] Loaded libzt from extracted temp file: " + tempLib);
    }

    /**
     * Extracts the platform native library from the classpath (JAR) to a
     * temporary file.  The file is marked for deletion on JVM exit.
     */
    private static Path extractNativeToTemp() {
        String resourcePath = "/" + NATIVE_LIB_NAME;
        InputStream in = NativeLibLoader.class.getResourceAsStream(resourcePath);

        if (in == null) {
            // libzt JAR places the native at the JAR root without a subdirectory
            resourcePath = NATIVE_LIB_NAME;
            in = NativeLibLoader.class.getClassLoader().getResourceAsStream(resourcePath);
        }

        if (in == null) {
            throw new UnsatisfiedLinkError(
                "[ZeroTier] Cannot find native library '" + NATIVE_LIB_NAME + "' in classpath.\n" +
                "Ensure the libzt-java.jar (built with ./build.sh host-jar) is on the classpath.");
        }

        try {
            String prefix = "libzt_niagara_";
            String suffix = "." + nativeLibExtension();
            Path tempFile = Files.createTempFile(prefix, suffix);
            tempFile.toFile().deleteOnExit();

            try (InputStream src = in; OutputStream dst = Files.newOutputStream(tempFile)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = src.read(buf)) != -1) {
                    dst.write(buf, 0, n);
                }
            }
            return tempFile;

        } catch (IOException e) {
            throw new UnsatisfiedLinkError(
                "[ZeroTier] Failed to extract native library: " + e.getMessage());
        }
    }

    /** Returns the platform-specific shared library filename. */
    private static String nativeLibName() {
        String os  = System.getProperty("os.name", "").toLowerCase();
        String arch = System.getProperty("os.arch", "").toLowerCase();

        if (os.contains("win")) {
            return "libzt.dll";
        } else if (os.contains("mac") || os.contains("darwin")) {
            return "libzt.dylib";
        } else {
            // Linux / QNX / other POSIX
            return "libzt.so";
        }
    }

    /** Returns the file extension for the native library on this platform. */
    private static String nativeLibExtension() {
        String name = nativeLibName();
        int dot = name.lastIndexOf('.');
        return dot >= 0 ? name.substring(dot + 1) : "so";
    }
}
