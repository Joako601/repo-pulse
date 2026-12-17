package com.joako601.repopulse.ingestion.domain;

import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Verifies the {@code X-Hub-Signature-256} header GitHub sends with every webhook delivery:
 * {@code "sha256=" + hex(HMAC-SHA256(secret, rawBody))}.
 *
 * <p>The signature must be computed over the exact bytes received, before any JSON parsing. The
 * comparison uses {@link MessageDigest#isEqual}, which runs in constant time for inputs of equal
 * length, so response timing does not reveal how many leading bytes of a forged signature matched.
 */
public final class WebhookSignatureVerifier {

    private static final String ALGORITHM = "HmacSHA256";
    private static final String PREFIX = "sha256=";
    private static final int SIGNATURE_HEX_LENGTH = 64;

    private final SecretKeySpec key;

    public WebhookSignatureVerifier(byte[] secret) {
        Objects.requireNonNull(secret, "secret");
        if (secret.length == 0) {
            throw new IllegalArgumentException("Webhook secret must not be empty");
        }
        this.key = new SecretKeySpec(secret.clone(), ALGORITHM);
    }

    /**
     * @param payload         raw request body
     * @param signatureHeader value of {@code X-Hub-Signature-256}, may be {@code null}
     * @return {@code true} only if the header is well formed and matches the payload
     */
    public boolean isValid(byte[] payload, String signatureHeader) {
        Objects.requireNonNull(payload, "payload");
        if (signatureHeader == null
                || !signatureHeader.startsWith(PREFIX)
                || signatureHeader.length() != PREFIX.length() + SIGNATURE_HEX_LENGTH) {
            return false;
        }
        byte[] provided;
        try {
            provided = HexFormat.of().parseHex(signatureHeader, PREFIX.length(), signatureHeader.length());
        } catch (IllegalArgumentException notHex) {
            return false;
        }
        return MessageDigest.isEqual(hmac(payload), provided);
    }

    private byte[] hmac(byte[] payload) {
        try {
            // Mac instances are not thread-safe; creating one per call is cheap compared to the I/O.
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return mac.doFinal(payload);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }
}
