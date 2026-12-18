package com.joako601.repopulse.github.adapters.auth;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.joako601.repopulse.support.TestKeys;
import java.security.Signature;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class AppJwtSignerTest {

    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final AppJwtSigner signer = new AppJwtSigner(
            "123456", PemPrivateKeyLoader.load(TestKeys.pkcs1Pem()), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void producesRs256HeaderAndExpectedClaims() {
        String[] parts = signer.createJwt().split("\\.");

        assertThat(parts).hasSize(3);
        JsonNode header = decode(parts[0]);
        JsonNode claims = decode(parts[1]);
        assertThat(header.get("alg").stringValue()).isEqualTo("RS256");
        assertThat(header.get("typ").stringValue()).isEqualTo("JWT");
        assertThat(claims.get("iss").stringValue()).isEqualTo("123456");
        assertThat(claims.get("iat").longValue()).isEqualTo(NOW.getEpochSecond() - 60);
        assertThat(claims.get("exp").longValue()).isEqualTo(NOW.getEpochSecond() + 9 * 60);
    }

    @Test
    void lifetimeNeverExceedsGitHubsTenMinuteMaximum() {
        JsonNode claims = decode(signer.createJwt().split("\\.")[1]);

        assertThat(claims.get("exp").longValue() - claims.get("iat").longValue()).isLessThanOrEqualTo(600);
    }

    @Test
    void signatureVerifiesWithThePublicKey() throws Exception {
        String jwt = signer.createJwt();
        int lastDot = jwt.lastIndexOf('.');

        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(TestKeys.publicKey());
        verifier.update(jwt.substring(0, lastDot).getBytes(UTF_8));

        assertThat(verifier.verify(Base64.getUrlDecoder().decode(jwt.substring(lastDot + 1)))).isTrue();
    }

    @Test
    void usesUnpaddedBase64Url() {
        assertThat(signer.createJwt()).doesNotContain("=", "+", "/");
    }

    @Test
    void rejectsIssuerThatCouldBreakTheJson() {
        var key = PemPrivateKeyLoader.load(TestKeys.pkcs1Pem());

        assertThatIllegalArgumentException().isThrownBy(() -> new AppJwtSigner("1\",\"admin\":true", key, Clock.systemUTC()));
    }

    private static JsonNode decode(String part) {
        return JSON.readTree(Base64.getUrlDecoder().decode(part));
    }
}
