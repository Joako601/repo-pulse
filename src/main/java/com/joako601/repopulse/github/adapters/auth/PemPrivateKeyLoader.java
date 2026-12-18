package com.joako601.repopulse.github.adapters.auth;

import java.io.ByteArrayOutputStream;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/**
 * Loads an RSA private key from PEM text using only the JDK.
 *
 * <p>GitHub hands out App keys in PKCS#1 ({@code BEGIN RSA PRIVATE KEY}), which the JDK cannot
 * read directly; those are wrapped into a PKCS#8 {@code PrivateKeyInfo} structure first. PKCS#8
 * ({@code BEGIN PRIVATE KEY}, e.g. after {@code openssl pkcs8 -topk8}) is read as is.
 */
public final class PemPrivateKeyLoader {

    private static final String PKCS1_HEADER = "-----BEGIN RSA PRIVATE KEY-----";
    private static final String PKCS1_FOOTER = "-----END RSA PRIVATE KEY-----";
    private static final String PKCS8_HEADER = "-----BEGIN PRIVATE KEY-----";
    private static final String PKCS8_FOOTER = "-----END PRIVATE KEY-----";

    /** DER of AlgorithmIdentifier { rsaEncryption (1.2.840.113549.1.1.1), NULL }. */
    private static final byte[] RSA_ALGORITHM_IDENTIFIER = {
            0x30, 0x0d, 0x06, 0x09, 0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7, 0x0d, 0x01, 0x01, 0x01, 0x05, 0x00
    };

    private PemPrivateKeyLoader() {
    }

    public static RSAPrivateKey load(String pem) {
        if (pem == null || pem.isBlank()) {
            throw new IllegalArgumentException("Private key PEM is empty");
        }
        // Keys passed through environment variables often have literal "\n" instead of newlines.
        String normalized = pem.replace("\\n", "\n").trim();
        try {
            byte[] pkcs8;
            if (normalized.startsWith(PKCS1_HEADER)) {
                pkcs8 = wrapPkcs1(decode(normalized, PKCS1_HEADER, PKCS1_FOOTER));
            } else if (normalized.startsWith(PKCS8_HEADER)) {
                pkcs8 = decode(normalized, PKCS8_HEADER, PKCS8_FOOTER);
            } else {
                throw new IllegalArgumentException(
                        "Unsupported key format: expected a PKCS#1 or PKCS#8 RSA private key in PEM");
            }
            return (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            // Never include the key material in the message.
            throw new IllegalArgumentException("Could not read the GitHub App private key: " + e.getMessage(), e);
        }
    }

    private static byte[] decode(String pem, String header, String footer) {
        int end = pem.indexOf(footer);
        if (end < 0) {
            throw new IllegalArgumentException("PEM footer " + footer + " not found");
        }
        String base64 = pem.substring(header.length(), end).replaceAll("\\s", "");
        return Base64.getDecoder().decode(base64);
    }

    /**
     * PrivateKeyInfo ::= SEQUENCE { version INTEGER (0), algorithm AlgorithmIdentifier,
     * privateKey OCTET STRING (the PKCS#1 RSAPrivateKey) }.
     */
    static byte[] wrapPkcs1(byte[] pkcs1) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(new byte[] { 0x02, 0x01, 0x00 }); // version 0
        body.writeBytes(RSA_ALGORITHM_IDENTIFIER);
        body.write(0x04); // OCTET STRING
        body.writeBytes(derLength(pkcs1.length));
        body.writeBytes(pkcs1);

        ByteArrayOutputStream sequence = new ByteArrayOutputStream();
        sequence.write(0x30); // SEQUENCE
        sequence.writeBytes(derLength(body.size()));
        sequence.writeBytes(body.toByteArray());
        return sequence.toByteArray();
    }

    /** DER definite length: short form below 128, otherwise 0x80|n followed by n big-endian bytes. */
    private static byte[] derLength(int length) {
        if (length < 0x80) {
            return new byte[] { (byte) length };
        }
        int bytes = (Integer.SIZE - Integer.numberOfLeadingZeros(length) + 7) / 8;
        byte[] encoded = new byte[1 + bytes];
        encoded[0] = (byte) (0x80 | bytes);
        for (int i = 0; i < bytes; i++) {
            encoded[bytes - i] = (byte) (length >>> (8 * i));
        }
        return encoded;
    }
}
