package com.joako601.repopulse.support;

import java.nio.ByteBuffer;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.Base64;

/**
 * An RSA key pair generated once per test JVM. Generated rather than committed so no private key,
 * not even a fake one, lives in the repository (and secret scanners stay quiet).
 */
public final class TestKeys {

    private static final KeyPair KEY_PAIR = generate();

    private TestKeys() {
    }

    public static RSAPublicKey publicKey() {
        return (RSAPublicKey) KEY_PAIR.getPublic();
    }

    /** {@code BEGIN PRIVATE KEY} (PKCS#8), as produced by {@code openssl pkcs8 -topk8}. */
    public static String pkcs8Pem() {
        return pem("PRIVATE KEY", KEY_PAIR.getPrivate().getEncoded());
    }

    /** {@code BEGIN RSA PRIVATE KEY} (PKCS#1), the format GitHub hands out for Apps. */
    public static String pkcs1Pem() {
        return pem("RSA PRIVATE KEY", extractPkcs1(KEY_PAIR.getPrivate().getEncoded()));
    }

    private static String pem(String type, byte[] der) {
        String body = Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(der);
        return "-----BEGIN " + type + "-----\n" + body + "\n-----END " + type + "-----\n";
    }

    /**
     * Unwraps the OCTET STRING of a PKCS#8 PrivateKeyInfo: SEQUENCE { INTEGER, SEQUENCE, OCTET STRING }.
     * Independent from the production wrapper so the two check each other.
     */
    private static byte[] extractPkcs1(byte[] pkcs8) {
        ByteBuffer der = ByteBuffer.wrap(pkcs8);
        expectTag(der, 0x30);
        readLength(der);
        expectTag(der, 0x02);
        skip(der, readLength(der)); // version
        expectTag(der, 0x30);
        skip(der, readLength(der)); // AlgorithmIdentifier
        expectTag(der, 0x04);
        int length = readLength(der);
        return Arrays.copyOfRange(pkcs8, der.position(), der.position() + length);
    }

    private static void skip(ByteBuffer der, int bytes) {
        der.position(der.position() + bytes);
    }

    private static void expectTag(ByteBuffer der, int tag) {
        int actual = der.get() & 0xff;
        if (actual != tag) {
            throw new IllegalStateException("Unexpected DER tag " + actual);
        }
    }

    private static int readLength(ByteBuffer der) {
        int first = der.get() & 0xff;
        if (first < 0x80) {
            return first;
        }
        int length = 0;
        for (int i = 0; i < (first & 0x7f); i++) {
            length = (length << 8) | (der.get() & 0xff);
        }
        return length;
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
