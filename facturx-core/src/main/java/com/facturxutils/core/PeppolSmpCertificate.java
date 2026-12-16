package com.facturxutils.core;

import java.time.Instant;

/**
 * The certificate carried in an SMP response's XML signature.
 *
 * <p>This is deliberately separate from {@link PeppolEndpointDetails}: the
 * endpoint certificate is published as service metadata, while this
 * certificate authenticates the SMP response itself.</p>
 */
public record PeppolSmpCertificate(
    String subject,
    String issuer,
    String serialNumber,
    Instant validFrom,
    Instant validUntil,
    String publicKeyAlgorithm,
    int publicKeySizeBits,
    String signatureAlgorithm
) {
    public PeppolSmpCertificate {
        subject = text(subject);
        issuer = text(issuer);
        serialNumber = text(serialNumber);
        publicKeyAlgorithm = text(publicKeyAlgorithm);
        signatureAlgorithm = text(signatureAlgorithm);
        publicKeySizeBits = Math.max(0, publicKeySizeBits);
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }
}
