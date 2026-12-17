package com.joako601.repopulse.ingestion.application;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.joako601.repopulse.ingestion.domain.IncomingWebhook;
import com.joako601.repopulse.ingestion.domain.WebhookSignatureVerifier;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.OptionalLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Use case: accept a webhook delivery. Verifies the signature, extracts the few fields needed to
 * index the inbox row and stores it. Nothing else happens on the request thread, so GitHub gets
 * its response well within its 10-second timeout.
 */
@Service
public class ReceiveWebhookService {

    private static final Logger log = LoggerFactory.getLogger(ReceiveWebhookService.class);

    private final WebhookSignatureVerifier signatureVerifier;
    private final InboxStore inboxStore;
    private final JsonMapper jsonMapper;
    private final MeterRegistry meterRegistry;

    public ReceiveWebhookService(WebhookSignatureVerifier signatureVerifier, InboxStore inboxStore,
            JsonMapper jsonMapper, MeterRegistry meterRegistry) {
        this.signatureVerifier = signatureVerifier;
        this.inboxStore = inboxStore;
        this.jsonMapper = jsonMapper;
        this.meterRegistry = meterRegistry;
    }

    public enum Outcome { ACCEPTED, DUPLICATE }

    /**
     * @throws InvalidWebhookSignatureException if the signature is missing or wrong
     * @throws MalformedWebhookException        if a signed delivery has invalid headers or body
     */
    public Outcome receive(String deliveryId, String eventType, String signature, byte[] body) {
        if (!signatureVerifier.isValid(body, signature)) {
            // Headers of an unauthenticated request are attacker-controlled: keep them out of metric
            // tags (cardinality) and logs (log injection).
            count("unverified", "invalid_signature");
            log.warn("Rejected webhook with missing or invalid signature");
            throw new InvalidWebhookSignatureException();
        }

        IncomingWebhook webhook = parse(deliveryId, eventType, body);
        boolean stored = inboxStore.saveIfAbsent(webhook);
        Outcome outcome = stored ? Outcome.ACCEPTED : Outcome.DUPLICATE;
        count(eventType, outcome.name().toLowerCase());

        if (stored) {
            log.info("Accepted webhook: delivery={} event={} action={} installation={}",
                    deliveryId, eventType, webhook.action(), webhook.installationId());
        } else {
            log.info("Ignored duplicate webhook: delivery={} event={}", deliveryId, eventType);
        }
        return outcome;
    }

    private IncomingWebhook parse(String deliveryId, String eventType, byte[] body) {
        try {
            JsonNode root = jsonMapper.readTree(body);
            if (root == null || !root.isObject()) {
                throw new MalformedWebhookException("Webhook body must be a JSON object", null);
            }
            String action = root.path("action").stringValueOpt().orElse(null);
            OptionalLong installation = root.path("installation").path("id").longValueOpt();
            Long installationId = installation.isPresent() ? installation.getAsLong() : null;
            return new IncomingWebhook(deliveryId, eventType, action, installationId, new String(body, UTF_8));
        } catch (JacksonException e) {
            throw new MalformedWebhookException("Webhook body is not valid JSON", e);
        } catch (IllegalArgumentException e) {
            throw new MalformedWebhookException(e.getMessage(), e);
        }
    }

    private void count(String eventType, String outcome) {
        Counter.builder("webhook.deliveries")
                .description("GitHub webhook deliveries received, by outcome")
                .tag("event", eventType)
                .tag("outcome", outcome)
                .register(meterRegistry)
                .increment();
    }
}
