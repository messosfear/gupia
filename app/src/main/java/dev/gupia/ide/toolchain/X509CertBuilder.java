package dev.gupia.ide.toolchain;

import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Date;

/**
 * Builds a small self-signed X.509 certificate. This is enough for a debug
 * signing key; it deliberately contains no CA or name-constraint extensions.
 */
public final class X509CertBuilder {

    private X509CertBuilder() {
    }

    public static X509Certificate build(KeyPair pair, String commonName) throws Exception {
        PrivateKey privateKey = pair.getPrivate();
        byte[] name = name(commonName);
        BigInteger serial = new BigInteger(63, new SecureRandom()).add(BigInteger.ONE);
        Date notBefore = new Date(System.currentTimeMillis() - 24L * 60 * 60 * 1000);
        Date notAfter = new Date(System.currentTimeMillis() + 30L * 365 * 24 * 60 * 60 * 1000);

        byte[] basicConstraints = Der.sequence(
                Der.oid("2.5.29.19"),
                Der.bool(true),
                Der.octetString(Der.sequence()));
        byte[] keyUsage = Der.sequence(
                Der.oid("2.5.29.15"),
                Der.bool(true),
                Der.octetString(Der.bitString(new byte[]{(byte) 0x80})));
        byte[] extensions = Der.explicit(3, Der.sequence(basicConstraints, keyUsage));

        byte[] tbs = Der.sequence(
                Der.explicit(0, Der.integer(2)),
                Der.integer(serial),
                SigningAlgorithms.signatureAlgorithm(privateKey),
                name,
                Der.sequence(Der.time(notBefore), Der.time(notAfter)),
                name,
                pair.getPublic().getEncoded(),
                extensions);

        Signature signature = Signature.getInstance(SigningAlgorithms.jcaSignature(privateKey));
        signature.initSign(privateKey);
        signature.update(tbs);
        byte[] signed = signature.sign();

        byte[] certificate = Der.sequence(
                tbs,
                SigningAlgorithms.signatureAlgorithm(privateKey),
                Der.bitString(signed));

        CertificateFactory factory = CertificateFactory.getInstance("X.509");
        return (X509Certificate) factory.generateCertificate(
                new ByteArrayInputStream(certificate));
    }

    private static byte[] name(String commonName) {
        return Der.sequence(
                Der.set(Der.sequence(Der.oid("2.5.4.3"), Der.utf8(commonName))),
                Der.set(Der.sequence(Der.oid("2.5.4.10"), Der.utf8("Gupia"))));
    }
}
