package dev.gupia.ide.toolchain;

import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.X509Certificate;

/**
 * Produces the detached PKCS#7 SignedData structure used by the v1 JAR
 * signature. It signs the .SF file's bytes and includes the signing
 * certificate.
 */
public final class Pkcs7 {

    private Pkcs7() {
    }

    public static byte[] sign(byte[] content, PrivateKey key, X509Certificate certificate)
            throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] contentDigest = digest.digest(content);

        byte[] contentTypeAttribute = Der.sequence(
                Der.oid("1.2.840.113549.1.9.3"),
                Der.set(Der.oid(SigningAlgorithms.DATA_OID)));
        byte[] messageDigestAttribute = Der.sequence(
                Der.oid("1.2.840.113549.1.9.4"),
                Der.set(Der.octetString(contentDigest)));

        byte[] attributes = Der.setContent(contentTypeAttribute, messageDigestAttribute);
        byte[] signedAttributes = Der.tlv(0x31, attributes);

        Signature signer = Signature.getInstance(SigningAlgorithms.jcaSignature(key));
        signer.initSign(key);
        signer.update(signedAttributes);
        byte[] signature = signer.sign();

        byte[] issuerAndSerial = Der.sequence(
                certificate.getIssuerX500Principal().getEncoded(),
                Der.integer(certificate.getSerialNumber()));

        byte[] signerInfo = Der.sequence(
                Der.integer(1),
                issuerAndSerial,
                SigningAlgorithms.digestAlgorithm(),
                Der.tlv(0xA0, attributes),
                SigningAlgorithms.encryptionAlgorithm(key),
                Der.octetString(signature));

        byte[] signedData = Der.sequence(
                Der.integer(1),
                Der.set(SigningAlgorithms.digestAlgorithm()),
                Der.sequence(Der.oid(SigningAlgorithms.DATA_OID)),
                Der.tlv(0xA0, certificate.getEncoded()),
                Der.set(signerInfo));

        return Der.sequence(
                Der.oid(SigningAlgorithms.SIGNED_DATA_OID),
                Der.explicit(0, signedData));
    }
}
