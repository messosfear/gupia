package dev.gupia.ide.toolchain;

import java.security.Key;
import java.security.PrivateKey;

final class SigningAlgorithms {

    static final String SHA256_OID = "2.16.840.1.101.3.4.2.1";
    static final String RSA_ENCRYPTION_OID = "1.2.840.113549.1.1.1";
    static final String SHA256_WITH_RSA_OID = "1.2.840.113549.1.1.11";
    static final String ECDSA_WITH_SHA256_OID = "1.2.840.10045.4.3.2";
    static final String DATA_OID = "1.2.840.113549.1.7.1";
    static final String SIGNED_DATA_OID = "1.2.840.113549.1.7.2";

    private SigningAlgorithms() {
    }

    static boolean isEc(Key key) {
        return "EC".equalsIgnoreCase(key.getAlgorithm())
                || "ECDSA".equalsIgnoreCase(key.getAlgorithm());
    }

    static String jcaSignature(PrivateKey key) {
        return isEc(key) ? "SHA256withECDSA" : "SHA256withRSA";
    }

    static String signatureOid(PrivateKey key) {
        return isEc(key) ? ECDSA_WITH_SHA256_OID : SHA256_WITH_RSA_OID;
    }

    static String encryptionOid(PrivateKey key) {
        return isEc(key) ? ECDSA_WITH_SHA256_OID : RSA_ENCRYPTION_OID;
    }

    static byte[] digestAlgorithm() {
        return Der.sequence(Der.oid(SHA256_OID), Der.nullValue());
    }

    static byte[] signatureAlgorithm(PrivateKey key) {
        if (isEc(key)) {
            return Der.sequence(Der.oid(signatureOid(key)));
        }
        return Der.sequence(Der.oid(signatureOid(key)), Der.nullValue());
    }

    static byte[] encryptionAlgorithm(PrivateKey key) {
        if (isEc(key)) {
            return Der.sequence(Der.oid(encryptionOid(key)));
        }
        return Der.sequence(Der.oid(encryptionOid(key)), Der.nullValue());
    }

    static int apkSignatureSchemeId(PrivateKey key) {
        return isEc(key) ? 0x0201 : 0x0103;
    }
}
