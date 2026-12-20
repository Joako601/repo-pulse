package com.joako601.repopulse.changelog.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.joako601.repopulse.shared.RepositoryRef;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ReleasePropertiesTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner().withUserConfiguration(Config.class);

    @Test
    void enablesListedRepositoriesOnly() {
        context.withPropertyValues("app.releases.repositories=My-Org/api, other/*").run(started -> {
            var properties = started.getBean(ReleaseProperties.class);
            assertThat(properties.isEnabledFor(repository("my-org", "API"))).isTrue();
            assertThat(properties.isEnabledFor(repository("other", "anything"))).isTrue();
            assertThat(properties.isEnabledFor(repository("my-org", "api-docs"))).isFalse();
            assertThat(properties.isEnabledFor(repository("another", "api"))).isFalse();
        });
    }

    @Test
    void enablesNothingByDefault() {
        context.withPropertyValues("app.releases.repositories=").run(started ->
                assertThat(started.getBean(ReleaseProperties.class).repositories()).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = { "*", "*/*", "my-org", "my-org/", "my-org/api*", "https://github.com/my-org/api" })
    void refusesToStartWithAnUnclearEntry(String entry) {
        context.withPropertyValues("app.releases.repositories=" + entry).run(started ->
                assertThat(started).hasFailed());
    }

    private static RepositoryRef repository(String owner, String name) {
        return new RepositoryRef(1, owner, name);
    }

    @EnableConfigurationProperties(ReleaseProperties.class)
    static class Config {
    }
}
