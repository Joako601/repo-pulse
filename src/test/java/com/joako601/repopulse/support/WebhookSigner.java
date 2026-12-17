package com.joako601.repopulse.support;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Signs test payloads the way GitHub does. Independent from the production verifier on purpose.
 */
public final class WebhookSigner {

    public static final String TEST_SECRET = "test-webhook-secret";

    private WebhookSigner() {
    }

    public static String sign(String payload) {
        return sign(TEST_SECRET, payload.getBytes(UTF_8));
    }

    public static String sign(String secret, byte[] payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(UTF_8), "HmacSHA256"));
            return "sha256=" + HexFormat.of().formatHex(mac.doFinal(payload));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
