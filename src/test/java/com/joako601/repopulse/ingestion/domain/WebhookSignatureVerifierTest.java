package com.joako601.repopulse.ingestion.domain;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class WebhookSignatureVerifierTest {

    // Test vector published in GitHub's "Validating webhook deliveries" documentation.
    private static final String DOCS_SECRET = "It's a Secret to Everybody";
    private static final byte[] DOCS_PAYLOAD = "Hello, World!".getBytes(UTF_8);
    private static final String DOCS_SIGNATURE =
            "sha256=757107ea0eb2509fc211221cce984b8a37570b6d7586c22c46f4379c8b043e17";

    private final WebhookSignatureVerifier verifier = new WebhookSignatureVerifier(DOCS_SECRET.getBytes(UTF_8));

    @Test
    void acceptsGitHubDocumentationVector() {
        assertThat(verifier.isValid(DOCS_PAYLOAD, DOCS_SIGNATURE)).isTrue();
    }

    @Test
    void acceptsUppercaseHex() {
        String upper = "sha256=" + DOCS_SIGNATURE.substring("sha256=".length()).toUpperCase();

        assertThat(verifier.isValid(DOCS_PAYLOAD, upper)).isTrue();
    }

    @Test
    void rejectsTamperedPayload() {
        assertThat(verifier.isValid("Hello, World?".getBytes(UTF_8), DOCS_SIGNATURE)).isFalse();
    }

    @Test
    void rejectsSignatureMadeWithAnotherSecret() {
        var other = new WebhookSignatureVerifier("another secret".getBytes(UTF_8));

        assertThat(other.isValid(DOCS_PAYLOAD, DOCS_SIGNATURE)).isFalse();
    }

    @Test
    void rejectsSingleFlippedHexDigit() {
        String tampered = DOCS_SIGNATURE.substring(0, DOCS_SIGNATURE.length() - 1) + "6";

        assertThat(verifier.isValid(DOCS_PAYLOAD, tampered)).isFalse();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "757107ea0eb2509fc211221cce984b8a37570b6d7586c22c46f4379c8b043e17",          // missing prefix
            "sha1=757107ea0eb2509fc211221cce984b8a37570b6d7586c22c46f4379c8b043e17",     // wrong algorithm
            "sha256=757107ea0eb2509fc211221cce984b8a37570b6d7586c22c46f4379c8b043e",       // too short
            "sha256=757107ea0eb2509fc211221cce984b8a37570b6d7586c22c46f4379c8b043e1700",   // too long
            "sha256=zz7107ea0eb2509fc211221cce984b8a37570b6d7586c22c46f4379c8b043e17",     // not hex
            "sha256="
    })
    void rejectsMalformedHeaders(String header) {
        assertThat(verifier.isValid(DOCS_PAYLOAD, header)).isFalse();
    }

    @Test
    void refusesEmptySecret() {
        assertThatIllegalArgumentException().isThrownBy(() -> new WebhookSignatureVerifier(new byte[0]));
    }
}
