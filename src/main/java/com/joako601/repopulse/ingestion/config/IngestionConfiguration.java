package com.joako601.repopulse.ingestion.config;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.joako601.repopulse.ingestion.domain.WebhookSignatureVerifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the framework-free domain objects of the ingestion module.
 */
@Configuration(proxyBeanMethods = false)
class IngestionConfiguration {

    @Bean
    WebhookSignatureVerifier webhookSignatureVerifier(WebhookProperties properties) {
        return new WebhookSignatureVerifier(properties.secret().getBytes(UTF_8));
    }
}
