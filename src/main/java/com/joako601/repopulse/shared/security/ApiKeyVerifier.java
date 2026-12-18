package com.joako601.repopulse.shared.security;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;
import java.util.Optional;

/**
 * Checks API keys against the configured hashes. A fast hash is enough because keys are long and
 * random; slow ones such as bcrypt exist to protect passwords people can remember.
 */
final class ApiKeyVerifier {

    private final Map<String, byte[]> hashesByClient;

    ApiKeyVerifier(Map<String, byte[]> hashesByClient) {
        this.hashesByClient = Map.copyOf(hashesByClient);
    }

    /** @return the name of the client the key belongs to, or empty if it is not valid */
    Optional<String> verify(String key) {
        byte[] hash = sha256(key);
        String client = null;
        // Constant time: always compares with every hash, each one completely.
        for (var entry : hashesByClient.entrySet()) {
            if (MessageDigest.isEqual(entry.getValue(), hash)) {
                client = entry.getKey();
            }
        }
        return Optional.ofNullable(client);
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java platform provides SHA-256", e);
        }
    }
}
