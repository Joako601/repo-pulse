package com.joako601.repopulse.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;
import org.junit.jupiter.api.Test;

class ApiKeyTest {

    /** SHA-256 of "test-api-key" and "abc"; the second is a test vector of FIPS 180-2. */
    private static final String HASH = "4c806362b613f7496abf284146efd31da90e4b16169fe001841ca17290f427c4";
    private static final String ABC = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    @Test
    void identifiesTheClientByItsKey() {
        var verifier = verifier("panel:" + HASH, " script:" + ABC.toUpperCase());

        assertThat(verifier.verify("test-api-key")).contains("panel");
        assertThat(verifier.verify("abc")).contains("script");
    }

    @Test
    void rejectsWrongKeysAndTheHashItself() {
        var verifier = verifier("panel:" + HASH);

        assertThat(verifier.verify("test-api-kez")).isEmpty();
        assertThat(verifier.verify("")).isEmpty();
        assertThat(verifier.verify(HASH)).isEmpty();
    }

    @Test
    void rejectsEveryKeyWhenNoneIsConfigured() {
        assertThat(new ApiKeyVerifier(new ApiKeyProperties(null).hashesByClient()).verify("test-api-key")).isEmpty();
    }

    @Test
    void invalidConfigurationFailsWithoutRevealingTheValue() {
        assertThatIllegalArgumentException().isThrownBy(() -> verifier("panel:" + HASH, "script:my-plain-key"))
                .withMessageContaining("#2").withMessageNotContaining("my-plain-key");
        assertThatIllegalArgumentException().isThrownBy(() -> verifier("panel:" + HASH, "panel:" + ABC))
                .withMessageContaining("repeats");
        assertThat(new ApiKeyProperties(List.of("panel:" + HASH)).toString()).doesNotContain(HASH);
    }

    private static ApiKeyVerifier verifier(String... keys) {
        return new ApiKeyVerifier(new ApiKeyProperties(List.of(keys)).hashesByClient());
    }
}
