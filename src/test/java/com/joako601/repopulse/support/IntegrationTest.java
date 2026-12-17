package com.joako601.repopulse.support;

import com.joako601.repopulse.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Base class for integration tests: real PostgreSQL (Testcontainers) and the full application
 * context. Every subclass shares one cached context, so keep the configuration here, not in
 * subclasses.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({ TestcontainersConfiguration.class, PublishedEvents.class })
public abstract class IntegrationTest {

    @Autowired
    protected MockMvcTester mvc;

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    protected PublishedEvents publishedEvents;

    @BeforeEach
    void resetState() {
        publishedEvents.clear();
        jdbc.sql("""
                truncate table webhook_inbox, event_publication,
                    github_pull_request, github_repository, github_installation
                restart identity cascade
                """).update();
    }

    /** Posts a webhook signed with the test secret. */
    protected MvcTestResult postWebhook(String event, String deliveryId, String payload) {
        return postWebhook(event, deliveryId, payload, WebhookSigner.sign(payload));
    }

    protected MvcTestResult postWebhook(String event, String deliveryId, String payload, String signature) {
        var request = mvc.post().uri("/webhooks/github")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-GitHub-Event", event)
                .header("X-GitHub-Delivery", deliveryId)
                .content(payload);
        if (signature != null) {
            request.header("X-Hub-Signature-256", signature);
        }
        return request.exchange();
    }

    protected String inboxStatus(String deliveryId) {
        return jdbc.sql("select status from webhook_inbox where delivery_id = :id")
                .param("id", deliveryId).query(String.class).optional().orElse(null);
    }

    protected int inboxCount() {
        return jdbc.sql("select count(*) from webhook_inbox").query(Integer.class).single();
    }
}
