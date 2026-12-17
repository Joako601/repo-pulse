package com.joako601.repopulse.ingestion.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

/**
 * Webhook endpoint settings ({@code app.webhook.*}).
 *
 * @param secret         shared secret configured in the GitHub App (env {@code GITHUB_WEBHOOK_SECRET})
 * @param maxPayloadSize larger bodies are rejected with 413 before being read completely
 */
@Validated
@ConfigurationProperties("app.webhook")
public record WebhookProperties(
        @NotBlank String secret,
        @NotNull @DefaultValue("5MB") DataSize maxPayloadSize) {

    @Override
    public String toString() {
        return "WebhookProperties[secret=***, maxPayloadSize=" + maxPayloadSize + "]";
    }
}
