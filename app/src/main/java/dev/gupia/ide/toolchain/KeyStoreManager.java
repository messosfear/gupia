package dev.gupia.ide.toolchain;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;

import dev.gupia.ide.util.FileUtils;
import dev.gupia.ide.util.Prefs;
import dev.gupia.ide.util.SecretStore;

/**
 * Creates and loads the signing key. The default debug key is generated on the
 * device, so the IDE never needs to ship a private key in the APK.
 */
public final class KeyStoreManager {

    public static final String DEBUG_ALIAS = "gupia";
    public static final String DEBUG_PASSWORD = "gupia";

    private KeyStoreManager() {
    }

    public static File debugKeyFile(Context context) {
        return new File(context.getFilesDir(), "keys/gupia-debug.p12");
    }

    public static SigningConfig defaultConfig(Context context) throws Exception {
        File file = debugKeyFile(context);
        if (!file.isFile()) {
            createDebugKey(file);
        }
        return load(file, DEBUG_PASSWORD, DEBUG_ALIAS, DEBUG_PASSWORD);
    }

    public static SigningConfig userConfig(Context context) throws Exception {
        String path = Prefs.keystorePath(context);
        if (path == null || path.isEmpty()) {
            return defaultConfig(context);
        }
        File file = new File(path);
        if (!file.isFile()) {
            throw new IllegalStateException("Keystore not found: " + path);
        }
        String storePass = SecretStore.get(context, "ks_store", DEBUG_PASSWORD);
        String alias = Prefs.keyAlias(context);
        String keyPass = SecretStore.get(context, "ks_key", storePass);
        return load(file, storePass, alias, keyPass);
    }

    public static void rememberUserKeystore(Context context, String path, String storePass,
                                            String alias, String keyPass) {
        Prefs.setKeystorePath(context, path);
        Prefs.setKeyAlias(context, alias);
        SecretStore.put(context, "ks_store", storePass);
        SecretStore.put(context, "ks_key", keyPass);
    }

    public static void clearUserKeystore(Context context) {
        Prefs.setKeystorePath(context, null);
        SecretStore.put(context, "ks_store", null);
        SecretStore.put(context, "ks_key", null);
    }

    public static SigningConfig load(File file, String storePassword, String alias,
                                     String keyPassword) throws Exception {
        byte[] data = FileUtils.readBytes(file);
        if (JksKeyStore.isJks(data)) {
            return JksKeyStore.load(data, storePassword, alias, keyPassword);
        }
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (java.io.ByteArrayInputStream in = new java.io.ByteArrayInputStream(data)) {
            store.load(in, storePassword.toCharArray());
        }
        if (alias == null || alias.isEmpty()) {
            java.util.Enumeration<String> aliases = store.aliases();
            while (aliases.hasMoreElements()) {
                String candidate = aliases.nextElement();
                if (store.isKeyEntry(candidate)) {
                    alias = candidate;
                    break;
                }
            }
        }
        if (alias == null) {
            throw new IllegalStateException("Keystore has no key entry");
        }
        if (keyPassword == null || keyPassword.isEmpty()) {
            keyPassword = storePassword;
        }
        PrivateKey privateKey = (PrivateKey) store.getKey(alias, keyPassword.toCharArray());
        Certificate[] chain = store.getCertificateChain(alias);
        if (privateKey == null || chain == null || chain.length == 0) {
            throw new IllegalStateException("Cannot read key " + alias);
        }
        return new SigningConfig(privateKey, (X509Certificate) chain[0], alias);
    }

    private static void createDebugKey(File file) throws Exception {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new java.io.IOException("Cannot create " + parent);
        }
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        X509Certificate certificate = X509CertBuilder.build(pair, "Gupia Debug");

        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(null, null);
        store.setKeyEntry(DEBUG_ALIAS, pair.getPrivate(), DEBUG_PASSWORD.toCharArray(),
                new Certificate[]{certificate});
        try (FileOutputStream out = new FileOutputStream(file)) {
            store.store(out, DEBUG_PASSWORD.toCharArray());
        }
    }
}
