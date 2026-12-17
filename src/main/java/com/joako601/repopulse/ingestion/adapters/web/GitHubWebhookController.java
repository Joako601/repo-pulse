package com.joako601.repopulse.ingestion.adapters.web;

import com.joako601.repopulse.ingestion.application.ReceiveWebhookService;
import com.joako601.repopulse.ingestion.config.WebhookProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * GitHub webhook endpoint. Responds 202 as soon as the delivery is safely in the inbox; the actual
 * processing happens asynchronously in the inbox worker.
 */
@RestController
@Tag(name = "Webhooks")
class GitHubWebhookController {

    static final String EVENT_HEADER = "X-GitHub-Event";
    static final String DELIVERY_HEADER = "X-GitHub-Delivery";
    static final String SIGNATURE_HEADER = "X-Hub-Signature-256";

    private final ReceiveWebhookService receiveWebhookService;
    private final long maxPayloadBytes;

    GitHubWebhookController(ReceiveWebhookService receiveWebhookService, WebhookProperties properties) {
        this.receiveWebhookService = receiveWebhookService;
        this.maxPayloadBytes = properties.maxPayloadSize().toBytes();
    }

    @PostMapping("/webhooks/github")
    @Operation(summary = "Receive a GitHub webhook delivery",
            description = "Called by GitHub. The body must be signed with the App's webhook secret.")
    @ApiResponse(responseCode = "202", description = "Stored for processing (also returned for duplicates)")
    @ApiResponse(responseCode = "400", description = "Missing headers or body is not a JSON object")
    @ApiResponse(responseCode = "401", description = "Missing or invalid X-Hub-Signature-256")
    @ApiResponse(responseCode = "413", description = "Payload exceeds app.webhook.max-payload-size")
    ResponseEntity<Void> receive(
            @RequestHeader(EVENT_HEADER) String eventType,
            @RequestHeader(DELIVERY_HEADER) String deliveryId,
            @RequestHeader(value = SIGNATURE_HEADER, required = false) String signature,
            HttpServletRequest request) throws IOException {

        byte[] body = readBounded(request);
        receiveWebhookService.receive(deliveryId, eventType, signature, body);
        return ResponseEntity.accepted().build();
    }

    /**
     * Reads the raw body (the HMAC must be computed over the exact bytes) without ever buffering more
     * than the configured limit, even if Content-Length is absent (chunked) or lies.
     */
    private byte[] readBounded(HttpServletRequest request) throws IOException {
        if (request.getContentLengthLong() > maxPayloadBytes) {
            throw new WebhookPayloadTooLargeException(maxPayloadBytes);
        }
        try (InputStream in = request.getInputStream()) {
            byte[] body = in.readNBytes(Math.toIntExact(maxPayloadBytes + 1));
            if (body.length > maxPayloadBytes) {
                throw new WebhookPayloadTooLargeException(maxPayloadBytes);
            }
            return body;
        }
    }
}
