package dev.gupia.ide.toolchain;

import java.security.PrivateKey;
import java.security.cert.X509Certificate;

public final class SigningConfig {
    public final PrivateKey privateKey;
    public final X509Certificate certificate;
    public final String alias;

    public SigningConfig(PrivateKey privateKey, X509Certificate certificate, String alias) {
        this.privateKey = privateKey;
        this.certificate = certificate;
        this.alias = alias;
    }
}
