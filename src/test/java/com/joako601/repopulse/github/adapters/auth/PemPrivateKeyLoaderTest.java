package com.joako601.repopulse.github.adapters.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.joako601.repopulse.support.TestKeys;
import java.security.interfaces.RSAPrivateCrtKey;
import org.junit.jupiter.api.Test;

class PemPrivateKeyLoaderTest {

    @Test
    void loadsPkcs1KeyAsIssuedByGitHub() {
        var key = PemPrivateKeyLoader.load(TestKeys.pkcs1Pem());

        assertThat(key.getModulus()).isEqualTo(TestKeys.publicKey().getModulus());
    }

    @Test
    void loadsPkcs8Key() {
        var key = PemPrivateKeyLoader.load(TestKeys.pkcs8Pem());

        assertThat(key.getModulus()).isEqualTo(TestKeys.publicKey().getModulus());
        assertThat(key).isInstanceOf(RSAPrivateCrtKey.class);
    }

    @Test
    void acceptsEscapedNewlinesFromEnvironmentVariables() {
        String escaped = TestKeys.pkcs1Pem().replace("\n", "\\n");

        assertThat(PemPrivateKeyLoader.load(escaped).getModulus()).isEqualTo(TestKeys.publicKey().getModulus());
    }

    @Test
    void rejectsUnsupportedFormatsWithoutLeakingContent() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> PemPrivateKeyLoader.load("-----BEGIN EC PRIVATE KEY-----\nAAAA\n-----END EC PRIVATE KEY-----"))
                .withMessageNotContaining("AAAA");
        assertThatIllegalArgumentException().isThrownBy(() -> PemPrivateKeyLoader.load(" "));
    }

    @Test
    void rejectsCorruptKey() {
        String corrupt = "-----BEGIN RSA PRIVATE KEY-----\nbm90IGEga2V5\n-----END RSA PRIVATE KEY-----";

        assertThatIllegalArgumentException().isThrownBy(() -> PemPrivateKeyLoader.load(corrupt));
    }
}
