package com.joako601.repopulse;

import static org.assertj.core.api.Assertions.assertThat;

import com.joako601.repopulse.support.GitHubPayloads;
import com.joako601.repopulse.support.IntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

class OperationalEndpointsIntegrationTest extends IntegrationTest {

    @Autowired
    MeterRegistry meterRegistry;

    @Test
    void exposesHealthProbesAndModuleStructure() {
        assertThat(mvc.get().uri("/actuator/health/readiness")).hasStatusOk();
        assertThat(mvc.get().uri("/actuator/health/liveness")).hasStatusOk();
        assertThat(mvc.get().uri("/actuator/modulith")).hasStatusOk().bodyText().contains("labeling");
    }

    @Test
    void doesNotExposeSensitiveEndpoints() {
        // Not exposed, so they are like any other unknown path: denied.
        assertThat(mvc.get().uri("/actuator/env")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/actuator/heapdump")).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void countsWebhookDeliveries() {
        postWebhook("ping", UUID.randomUUID().toString(), GitHubPayloads.ping());

        assertThat(meterRegistry.get("webhook.deliveries").tag("event", "ping").tag("outcome", "accepted")
                .counter().count()).isPositive();
    }

    @Test
    void documentsTheWebhookEndpoint() {
        assertThat(mvc.get().uri("/v3/api-docs")).hasStatusOk().bodyText().contains("/webhooks/github");
    }
}
