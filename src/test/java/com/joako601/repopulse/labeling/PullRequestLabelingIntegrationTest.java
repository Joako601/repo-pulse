package com.joako601.repopulse.labeling;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.joako601.repopulse.support.GitHubStubs.REPO_PATH;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.joako601.repopulse.support.GitHubPayloads;
import com.joako601.repopulse.support.GitHubStubs;
import com.joako601.repopulse.support.IntegrationTest;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * The whole phase 1 flow: signed webhook → inbox → domain event → labels applied on (simulated)
 * GitHub.
 */
class PullRequestLabelingIntegrationTest extends IntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(15);
    private static final String ISSUE_LABELS = REPO_PATH + "/issues/7/labels";

    @Test
    void labelsOpenedPullRequestCreatingMissingLabels() {
        String delivery = UUID.randomUUID().toString();

        assertThat(postWebhook("pull_request", delivery, GitHubPayloads.pullRequest("opened", GitHubPayloads.pr())))
                .hasStatus(HttpStatus.ACCEPTED);
        awaitSettled(delivery);

        GITHUB.verify(1, postRequestedFor(urlEqualTo(REPO_PATH + "/labels"))
                .withRequestBody(matchingJsonPath("$.name", equalTo("type/feat"))));
        GITHUB.verify(1, postRequestedFor(urlEqualTo(REPO_PATH + "/labels"))
                .withRequestBody(matchingJsonPath("$.name", equalTo("size/S"))));
        GITHUB.verify(1, postRequestedFor(urlEqualTo(ISSUE_LABELS))
                .withHeader("Authorization", equalTo("Bearer ghs_test_token"))
                .withRequestBody(equalToJson("{\"labels\":[\"type/feat\",\"size/S\"]}")));
        assertThat(inboxStatus(delivery)).isEqualTo("PROCESSED");
    }

    @Test
    void doesNotRecreateLabelsThatAlreadyExist() {
        GITHUB.stubFor(get(urlPathEqualTo(REPO_PATH + "/labels")).willReturn(okJson("""
                [{"name":"type/feat","color":"a2eeef"},{"name":"size/S","color":"5d9801"}]""")));
        String delivery = UUID.randomUUID().toString();

        postWebhook("pull_request", delivery, GitHubPayloads.pullRequest("opened", GitHubPayloads.pr()));
        awaitSettled(delivery);

        GITHUB.verify(0, postRequestedFor(urlEqualTo(REPO_PATH + "/labels")));
        GITHUB.verify(1, postRequestedFor(urlEqualTo(ISSUE_LABELS)));
    }

    @Test
    void replacesSizeLabelWhenPullRequestGrows() {
        var grown = GitHubPayloads.pr().withChanges(180, 20).withLabels("bug", "type/feat", "size/S");
        GitHubStubs.pullRequest(GITHUB, grown);
        String delivery = UUID.randomUUID().toString();

        postWebhook("pull_request", delivery, GitHubPayloads.pullRequest("synchronize", grown));
        awaitSettled(delivery);

        GITHUB.verify(1, postRequestedFor(urlEqualTo(ISSUE_LABELS))
                .withRequestBody(equalToJson("{\"labels\":[\"size/M\"]}")));
        GITHUB.verify(1, deleteRequestedFor(urlPathMatching(ISSUE_LABELS + "/.+")));
        GITHUB.verify(1, deleteRequestedFor(urlEqualTo(ISSUE_LABELS + "/size%2FS")));
    }

    @Test
    void addsBreakingChangeLabel() {
        var breaking = GitHubPayloads.pr().withTitle("fix!: drop old field");
        GitHubStubs.pullRequest(GITHUB, breaking);
        String delivery = UUID.randomUUID().toString();

        postWebhook("pull_request", delivery, GitHubPayloads.pullRequest("edited", breaking));
        awaitSettled(delivery);

        GITHUB.verify(1, postRequestedFor(urlEqualTo(ISSUE_LABELS))
                .withRequestBody(equalToJson("{\"labels\":[\"type/fix\",\"size/S\",\"breaking-change\"]}")));
    }

    @Test
    void duplicateDeliveryLabelsOnlyOnce() {
        String delivery = UUID.randomUUID().toString();
        String payload = GitHubPayloads.pullRequest("opened", GitHubPayloads.pr());

        assertThat(postWebhook("pull_request", delivery, payload)).hasStatus(HttpStatus.ACCEPTED);
        awaitSettled(delivery);
        assertThat(postWebhook("pull_request", delivery, payload)).hasStatus(HttpStatus.ACCEPTED);

        // The duplicate never re-enters the inbox; give the worker several rounds to prove it.
        await().during(Duration.ofMillis(500)).atMost(TIMEOUT).untilAsserted(() ->
                GITHUB.verify(1, postRequestedFor(urlEqualTo(ISSUE_LABELS))));
        assertThat(inboxCount()).isEqualTo(1);
    }

    @Test
    void ignoresActionsThatDoNotAffectLabels() {
        String delivery = UUID.randomUUID().toString();

        postWebhook("pull_request", delivery, GitHubPayloads.pullRequest("labeled", GitHubPayloads.pr()));
        awaitSettled(delivery);

        GITHUB.verify(0, getRequestedFor(urlPathEqualTo(REPO_PATH + "/pulls/7")));
        GITHUB.verify(0, postRequestedFor(urlEqualTo(ISSUE_LABELS)));
    }

    @Test
    void retriesLabelingAfterGitHubFailure() {
        // Two failures, then the default stub's behavior.
        GITHUB.stubFor(get(urlPathEqualTo(REPO_PATH + "/pulls/7")).inScenario("outage")
                .whenScenarioStateIs("Started")
                .willReturn(aResponse().withStatus(500)).willSetStateTo("still down"));
        GITHUB.stubFor(get(urlPathEqualTo(REPO_PATH + "/pulls/7")).inScenario("outage")
                .whenScenarioStateIs("still down")
                .willReturn(aResponse().withStatus(503)).willSetStateTo("recovered"));
        String delivery = UUID.randomUUID().toString();

        postWebhook("pull_request", delivery, GitHubPayloads.pullRequest("opened", GitHubPayloads.pr()));

        await().atMost(TIMEOUT).untilAsserted(() ->
                GITHUB.verify(1, postRequestedFor(urlEqualTo(ISSUE_LABELS))));
        awaitSettled(delivery);
        GITHUB.verify(3, getRequestedFor(urlPathEqualTo(REPO_PATH + "/pulls/7")));
    }

    /** Inbox row finished and every module listener completed (completed publications are deleted). */
    private void awaitSettled(String deliveryId) {
        await().atMost(TIMEOUT).until(() -> "PROCESSED".equals(inboxStatus(deliveryId))
                && jdbc.sql("select count(*) from event_publication").query(Integer.class).single() == 0);
    }
}
