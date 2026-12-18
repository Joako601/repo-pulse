package com.joako601.repopulse.github.adapters.auth;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.GeneralSecurityException;
import java.security.Signature;
import java.security.interfaces.RSAPrivateKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;

/**
 * Creates the short-lived JWT a GitHub App uses to authenticate as itself (RS256).
 *
 * <ul>
 *   <li>{@code iat} is set 60 seconds in the past to tolerate clock drift, as GitHub recommends.</li>
 *   <li>{@code exp} is 9 minutes after now; GitHub rejects tokens valid for more than 10 minutes, so
 *       with the backdated {@code iat} the total lifetime is exactly 10 minutes.</li>
 * </ul>
 *
 * Implemented with the JDK only: the token has a fixed header and three claims, which does not
 * justify a JWT library.
 */
public final class AppJwtSigner {

    static final Duration CLOCK_DRIFT = Duration.ofSeconds(60);
    static final Duration VALIDITY = Duration.ofMinutes(9);

    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();
    private static final String HEADER = BASE64_URL.encodeToString("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(UTF_8));

    private final String issuer;
    private final RSAPrivateKey privateKey;
    private final Clock clock;

    public AppJwtSigner(String issuer, RSAPrivateKey privateKey, Clock clock) {
        this.issuer = requireSafeIssuer(issuer);
        this.privateKey = Objects.requireNonNull(privateKey, "privateKey");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public String createJwt() {
        Instant now = clock.instant();
        String claims = "{\"iat\":%d,\"exp\":%d,\"iss\":\"%s\"}".formatted(
                now.minus(CLOCK_DRIFT).getEpochSecond(),
                now.plus(VALIDITY).getEpochSecond(),
                issuer);
        String signingInput = HEADER + "." + BASE64_URL.encodeToString(claims.getBytes(UTF_8));
        return signingInput + "." + BASE64_URL.encodeToString(sign(signingInput));
    }

    private byte[] sign(String signingInput) {
        try {
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(privateKey);
            signature.update(signingInput.getBytes(UTF_8));
            return signature.sign();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not sign GitHub App JWT", e);
        }
    }

    /** The issuer is interpolated into JSON, so only allow App IDs / Client IDs (alphanumerics). */
    private static String requireSafeIssuer(String issuer) {
        if (issuer == null || !issuer.matches("[A-Za-z0-9._-]+")) {
            throw new IllegalArgumentException("GitHub App ID / Client ID must be alphanumeric");
        }
        return issuer;
    }
}
