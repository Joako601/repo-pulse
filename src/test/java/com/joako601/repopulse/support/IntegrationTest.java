package com.joako601.repopulse.support;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.awaitility.Awaitility.await;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.joako601.repopulse.TestcontainersConfiguration;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Base class for integration tests: real PostgreSQL (Testcontainers), GitHub simulated by WireMock
 * and the full application context. Every subclass shares one cached context, so keep the
 * configuration here, not in subclasses.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({ TestcontainersConfiguration.class, PublishedEvents.class })
public abstract class IntegrationTest {

    public static final long APP_ID = 123456L;

    /** Simulated GitHub API, one per test JVM (started before the Spring context needs its URL). */
    protected static final WireMockServer GITHUB = new WireMockServer(wireMockConfig().dynamicPort().http2PlainDisabled(true));

    static {
        GITHUB.start();
        Runtime.getRuntime().addShutdownHook(new Thread(GITHUB::stop));
    }

    @DynamicPropertySource
    static void gitHubProperties(DynamicPropertyRegistry registry) {
        registry.add("app.github.api-url", GITHUB::baseUrl);
        registry.add("app.github.graphql-url", () -> GITHUB.baseUrl() + "/graphql");
        registry.add("app.github.app-id", () -> String.valueOf(APP_ID));
        registry.add("app.github.private-key", TestKeys::pkcs1Pem);
    }

    @Autowired
    protected MockMvcTester mvc;

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    protected PublishedEvents publishedEvents;

    @BeforeEach
    void resetState() {
        awaitBackgroundWork();
        GITHUB.resetAll();
        GitHubStubs.defaults(GITHUB);
        publishedEvents.clear();
        jdbc.sql("""
                truncate table webhook_inbox, event_publication, changelog_draft,
                    github_pull_request, github_repository, github_installation
                restart identity cascade
                """).update();
    }

    /**
     * Waits for the inbox worker and module listeners to finish what the previous test started.
     * Truncating underneath them would deadlock or leak their effects into the next test.
     */
    private void awaitBackgroundWork() {
        await("background work of the previous test").atMost(Duration.ofSeconds(15)).until(() ->
                jdbc.sql("""
                        select (select count(*) from webhook_inbox
                                where status = 'PENDING' or (status = 'FAILED' and next_attempt_at < 'infinity'))
                             + (select count(*) from event_publication)
                        """).query(Integer.class).single() == 0);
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

    /** Waits until the webhook and everything it caused have been processed. */
    protected void awaitSettled(String deliveryId) {
        await().atMost(Duration.ofSeconds(15)).until(() -> "PROCESSED".equals(inboxStatus(deliveryId))
                && jdbc.sql("select count(*) from event_publication").query(Integer.class).single() == 0);
    }

    protected String inboxStatus(String deliveryId) {
        return jdbc.sql("select status from webhook_inbox where delivery_id = :id")
                .param("id", deliveryId).query(String.class).optional().orElse(null);
    }

    protected int inboxCount() {
        return jdbc.sql("select count(*) from webhook_inbox").query(Integer.class).single();
    }
}
