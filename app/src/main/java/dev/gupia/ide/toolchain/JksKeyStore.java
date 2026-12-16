package dev.gupia.ide.toolchain;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal JKS reader. Android does not ship a JKS KeyStore provider, but JKS
 * files are common in Android projects. The format is stable and the private
 * key protection is a small SHA-1 based XOR stream, so the few entries we need
 * can be read directly.
 */
final class JksKeyStore {

    private static final int MAGIC = 0xFEEDFEED;
    private static final int SALT_LENGTH = 20;
    private static final int DIGEST_LENGTH = 20;

    private JksKeyStore() {
    }

    static boolean isJks(byte[] data) {
        return data != null && data.length >= 12
                && (data[0] & 0xFF) == 0xFE && (data[1] & 0xFF) == 0xED
                && (data[2] & 0xFF) == 0xFE && (data[3] & 0xFF) == 0xED;
    }

    static SigningConfig load(byte[] data, String storePassword, String alias,
                              String keyPassword) throws Exception {
        if (keyPassword == null || keyPassword.isEmpty()) {
            keyPassword = storePassword;
        }
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        if (in.readInt() != MAGIC) {
            throw new IOException("Not a JKS keystore");
        }
        int version = in.readInt();
        if (version != 1 && version != 2) {
            throw new IOException("Unsupported JKS version " + version);
        }
        int count = in.readInt();
        if (count < 0 || count > 100_000) {
            throw new IOException("Invalid JKS entry count");
        }

        String wanted = alias == null ? "" : alias;
        String foundAlias = null;
        byte[] protectedKey = null;
        List<byte[]> chain = null;
        for (int i = 0; i < count; i++) {
            int tag = in.readInt();
            String entryAlias = in.readUTF();
            in.readLong();
            if (tag == 1) {
                int keyLength = in.readInt();
                if (keyLength <= 0 || keyLength > data.length) {
                    throw new IOException("Invalid JKS key length");
                }
                byte[] key = new byte[keyLength];
                in.readFully(key);
                int chainLength = in.readInt();
                if (chainLength < 0 || chainLength > 1000) {
                    throw new IOException("Invalid JKS certificate chain");
                }
                List<byte[]> certificates = new ArrayList<>(chainLength);
                for (int j = 0; j < chainLength; j++) {
                    in.readUTF();
                    int certLength = in.readInt();
                    if (certLength <= 0 || certLength > data.length) {
                        throw new IOException("Invalid JKS certificate length");
                    }
                    byte[] cert = new byte[certLength];
                    in.readFully(cert);
                    certificates.add(cert);
                }
                if (foundAlias == null && (wanted.isEmpty() || wanted.equalsIgnoreCase(entryAlias))) {
                    foundAlias = entryAlias;
                    protectedKey = key;
                    chain = certificates;
                }
            } else if (tag == 2) {
                in.readUTF();
                int certLength = in.readInt();
                if (certLength < 0 || certLength > data.length) {
                    throw new IOException("Invalid JKS certificate length");
                }
                byte[] ignored = new byte[certLength];
                in.readFully(ignored);
            } else {
                throw new IOException("Unknown JKS entry tag " + tag);
            }
        }
        if (foundAlias == null) {
            throw new IllegalStateException(wanted.isEmpty()
                    ? "Keystore has no private key" : "Alias not found: " + wanted);
        }
        if (chain == null || chain.isEmpty()) {
            throw new IllegalStateException("Keystore has no certificate chain");
        }
        PrivateKey privateKey = recover(protectedKey, keyPassword);
        CertificateFactory factory = CertificateFactory.getInstance("X.509");
        X509Certificate certificate = (X509Certificate) factory.generateCertificate(
                new ByteArrayInputStream(chain.get(0)));
        return new SigningConfig(privateKey, certificate, foundAlias);
    }

    private static PrivateKey recover(byte[] protectedKey, String password) throws Exception {
        byte[] encrypted = encryptedData(protectedKey);
        if (encrypted.length < SALT_LENGTH + DIGEST_LENGTH + 1) {
            throw new IOException("Invalid protected key");
        }
        byte[] salt = new byte[SALT_LENGTH];
        System.arraycopy(encrypted, 0, salt, 0, SALT_LENGTH);
        int encryptedLength = encrypted.length - SALT_LENGTH - DIGEST_LENGTH;
        byte[] encryptedKey = new byte[encryptedLength];
        System.arraycopy(encrypted, SALT_LENGTH, encryptedKey, 0, encryptedLength);
        byte[] storedCheck = new byte[DIGEST_LENGTH];
        System.arraycopy(encrypted, encrypted.length - DIGEST_LENGTH, storedCheck, 0,
                DIGEST_LENGTH);

        byte[] passwordBytes = passwordBytes(password);
        MessageDigest digest = MessageDigest.getInstance("SHA-1");
        byte[] xorKey = new byte[encryptedLength];
        byte[] block = salt;
        for (int offset = 0; offset < encryptedLength; offset += DIGEST_LENGTH) {
            digest.update(passwordBytes);
            digest.update(block);
            block = digest.digest();
            System.arraycopy(block, 0, xorKey, offset,
                    Math.min(DIGEST_LENGTH, encryptedLength - offset));
        }
        byte[] plain = new byte[encryptedLength];
        for (int i = 0; i < encryptedLength; i++) {
            plain[i] = (byte) (encryptedKey[i] ^ xorKey[i]);
        }
        digest.update(passwordBytes);
        byte[] check = digest.digest(plain);
        if (!MessageDigest.isEqual(check, storedCheck)) {
            throw new IOException("Cannot recover key (wrong key password)");
        }
        return decodePrivateKey(plain);
    }

    private static byte[] encryptedData(byte[] encoded) throws IOException {
        int[] position = {0};
        if (readTag(encoded, position) != 0x30) {
            throw new IOException("Invalid protected key");
        }
        readLength(encoded, position);
        if (readTag(encoded, position) != 0x30) {
            throw new IOException("Invalid protected key algorithm");
        }
        int algorithmLength = readLength(encoded, position);
        position[0] += algorithmLength;
        if (readTag(encoded, position) != 0x04) {
            throw new IOException("Invalid protected key data");
        }
        int length = readLength(encoded, position);
        if (length <= 0 || position[0] + length > encoded.length) {
            throw new IOException("Invalid protected key length");
        }
        byte[] result = new byte[length];
        System.arraycopy(encoded, position[0], result, 0, length);
        return result;
    }

    private static int readTag(byte[] data, int[] position) throws IOException {
        if (position[0] >= data.length) {
            throw new IOException("Unexpected end of protected key");
        }
        return data[position[0]++] & 0xFF;
    }

    private static int readLength(byte[] data, int[] position) throws IOException {
        int first = readTag(data, position);
        if (first < 0x80) {
            return first;
        }
        int bytes = first & 0x7F;
        if (bytes == 0 || bytes > 4 || position[0] + bytes > data.length) {
            throw new IOException("Invalid protected key length");
        }
        int length = 0;
        for (int i = 0; i < bytes; i++) {
            length = (length << 8) | (data[position[0]++] & 0xFF);
        }
        return length;
    }

    private static PrivateKey decodePrivateKey(byte[] encoded) throws Exception {
        PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(encoded);
        String[] algorithms = {"RSA", "EC", "DSA", "Ed25519", "Ed448"};
        Exception failure = null;
        for (String algorithm : algorithms) {
            try {
                return KeyFactory.getInstance(algorithm).generatePrivate(spec);
            } catch (Exception e) {
                failure = e;
            }
        }
        throw new IOException("Unsupported private key algorithm", failure);
    }

    private static byte[] passwordBytes(String password) {
        char[] chars = password.toCharArray();
        byte[] bytes = new byte[chars.length * 2];
        for (int i = 0; i < chars.length; i++) {
            bytes[i * 2] = (byte) (chars[i] >> 8);
            bytes[i * 2 + 1] = (byte) chars[i];
        }
        return bytes;
    }
}
