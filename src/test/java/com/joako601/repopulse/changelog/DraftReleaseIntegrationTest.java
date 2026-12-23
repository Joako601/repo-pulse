package com.joako601.repopulse.changelog;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.patch;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.joako601.repopulse.support.GitHubPayloads.REPOSITORY_ID;
import static com.joako601.repopulse.support.GitHubStubs.REPO_PATH;
import static org.assertj.core.api.Assertions.assertThat;

import com.joako601.repopulse.changelog.application.DraftReleaseService;
import com.joako601.repopulse.changelog.application.DraftStore;
import com.joako601.repopulse.changelog.domain.ReleaseDraft;
import com.joako601.repopulse.changelog.domain.SemanticVersion;
import com.joako601.repopulse.support.GitHubPayloads;
import com.joako601.repopulse.support.GitHubPayloads.Pr;
import com.joako601.repopulse.support.GitHubReleaseStubs;
import com.joako601.repopulse.support.IntegrationTest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.json.JsonMapper;

/**
 * From the webhook of a merge to the draft release on (simulated) GitHub. The scheduled job is off in
 * tests, so each one runs the updates itself.
 */
class DraftReleaseIntegrationTest extends IntegrationTest {

    private static final String RELEASES = REPO_PATH + "/releases";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    DraftReleaseService draftReleases;

    @Autowired
    DraftStore drafts;

    @BeforeEach
    void repositoryWithOneVersion() {
        GitHubReleaseStubs.tags(GITHUB, "v1.0.0", "c0");
        GitHubReleaseStubs.mainBranch(GITHUB, "c1");
        GitHubReleaseStubs.commits(GITHUB, "c0", "c1");
        GITHUB.stubFor(get(urlPathEqualTo(RELEASES)).willReturn(okJson("[]")));
        GITHUB.stubFor(post(urlPathEqualTo(RELEASES)).willReturn(
                okJson(release(50, "v1.0.1", "any", true)).withStatus(201)));
        GITHUB.stubFor(patch(urlPathMatching(RELEASES + "/\\d+")).willReturn(
                okJson(release(50, "v1.1.0", "any", true))));
    }

    @Test
    void createsADraftAndThenUpdatesTheSameOne() {
        merge(7, "fix: crash", "c1", "main");
        assertThat(draftReleases.updateNext()).isTrue();

        GITHUB.verify(1, postRequestedFor(urlPathEqualTo(RELEASES))
                .withRequestBody(matchingJsonPath("$.tag_name", equalTo("v1.0.1")))
                .withRequestBody(matchingJsonPath("$.target_commitish", equalTo("c1")))
                .withRequestBody(matchingJsonPath("$[?(@.draft == true)]"))
                .withRequestBody(matchingJsonPath("$.body", containing("- crash (#7)"))));
        assertThat(draftReleases.updateNext()).as("nothing else due").isFalse();

        GITHUB.stubFor(get(urlPathEqualTo(RELEASES + "/50")).willReturn(okJson(draft(50, "v1.0.1", "- crash (#7)"))));
        GitHubReleaseStubs.mainBranch(GITHUB, "c2");
        GitHubReleaseStubs.commits(GITHUB, "c0", "c1", "c2");
        merge(8, "feat: search", "c2", "main");
        assertThat(draftReleases.updateNext()).isTrue();

        GITHUB.verify(1, postRequestedFor(urlPathEqualTo(RELEASES)));
        GITHUB.verify(1, patchRequestedFor(urlPathEqualTo(RELEASES + "/50"))
                .withRequestBody(matchingJsonPath("$.tag_name", equalTo("v1.1.0")))
                .withRequestBody(matchingJsonPath("$.target_commitish", equalTo("c2")))
                .withRequestBody(matchingJsonPath("$.body", containing("- search (#8)")))
                .withRequestBody(matchingJsonPath("$.body", containing("- crash (#7)"))));
    }

    @Test
    void severalMergesMakeOneUpdate() {
        GitHubReleaseStubs.mainBranch(GITHUB, "c2");
        GitHubReleaseStubs.commits(GITHUB, "c0", "c1", "c2");
        merge(7, "fix: crash", "c1", "main");
        merge(8, "feat: search", "c2", "main");

        assertThat(draftReleases.updateNext()).isTrue();
        assertThat(draftReleases.updateNext()).isFalse();
    }

    @Test
    void startsANewDraftOnceTheLastOneWasPublishedOrDeleted() {
        merge(7, "fix: crash", "c1", "main");
        draftReleases.updateNext();

        GITHUB.stubFor(get(urlPathEqualTo(RELEASES + "/50")).willReturn(okJson(release(50, "v1.0.1", "any", false))));
        edit(7, "fix: crash on start", "c1");
        draftReleases.updateNext();
        GITHUB.stubFor(get(urlPathEqualTo(RELEASES + "/50")).willReturn(aResponse().withStatus(404)));
        edit(7, "fix: crash on exit", "c1");
        draftReleases.updateNext();

        GITHUB.verify(3, postRequestedFor(urlPathEqualTo(RELEASES)));
        GITHUB.verify(0, patchRequestedFor(urlPathMatching(RELEASES + "/.*")));
    }

    @Test
    void recoversItsDraftAfterAnInterruption() {
        // Created, but the service stopped before recording its id.
        GITHUB.stubFor(get(urlPathEqualTo(RELEASES)).willReturn(okJson("[" + String.join(",",
                release(60, "v1.0.0", "published, with <!-- generated-changelog:start", false),
                release(61, "v9.0.0", "someone's own draft", true),
                draft(62, "v9.0.0", "copied by a person").replace("\"Bot\"", "\"User\""),
                draft(63, "v1.0.1", "- old")) + "]")));
        merge(7, "fix: crash", "c1", "main");

        draftReleases.updateNext();

        GITHUB.verify(0, postRequestedFor(urlPathEqualTo(RELEASES)));
        GITHUB.verify(1, patchRequestedFor(urlPathMatching(RELEASES + "/\\d+")));
        GITHUB.verify(1, patchRequestedFor(urlPathEqualTo(RELEASES + "/63")));
        assertThat(column("release_id")).isEqualTo(63L);
    }

    @Test
    void writesNothingWhereItShouldNot() {
        merge(7, "feat: on another branch", "c1", "next");
        assertThat(draftReleases.updateNext()).isFalse();

        // A repository that is not enabled
        String delivery = UUID.randomUUID().toString();
        postWebhook("pull_request", delivery, mergePayload("closed", 8, "feat: x", "c1", "main").replace("hello-world", "other"));
        awaitSettled(delivery);
        assertThat(draftReleases.updateNext()).isFalse();

        // Nothing new since the last version
        GitHubReleaseStubs.tags(GITHUB, "v1.0.1", "c1");
        merge(9, "feat: released already", "c1", "main");
        assertThat(draftReleases.updateNext()).isTrue();

        GITHUB.verify(0, postRequestedFor(urlPathEqualTo(RELEASES)));
    }

    @Test
    void waitsForTheHistoryImport() {
        merge(7, "fix: crash", "c1", "main");
        jdbc.sql("update github_history_sync set completed_at = null").update();

        assertThat(draftReleases.updateNext()).isTrue();

        GITHUB.verify(0, postRequestedFor(urlPathEqualTo(RELEASES)));
        assertThat(column("attempts")).isEqualTo(0);
        assertThat(draftReleases.updateNext()).as("not before the next check").isFalse();
    }

    @Test
    void retriesLaterWithoutPermissionAndDoesNotAffectTheRest() {
        GITHUB.stubFor(get(urlPathEqualTo(REPO_PATH + "/tags")).willReturn(aResponse().withStatus(403)));
        merge(7, "fix: crash", "c1", "main");

        assertThat(draftReleases.updateNext()).isTrue();

        assertThat(column("attempts")).isEqualTo(1);
        assertThat(column("last_error")).asString().contains("403");
        assertThat(draftReleases.updateNext()).isFalse();
        String delivery = UUID.randomUUID().toString();
        postWebhook("pull_request", delivery, GitHubPayloads.pullRequest("opened", GitHubPayloads.pr()));
        awaitSettled(delivery);
        GITHUB.verify(postRequestedFor(urlPathEqualTo(REPO_PATH + "/issues/7/labels")));

        // The next merge tries again without waiting for the delay to end.
        GitHubReleaseStubs.tags(GITHUB, "v1.0.0", "c0");
        edit(7, "fix: crash on start", "c1");
        assertThat(draftReleases.updateNext()).isTrue();
        GITHUB.verify(1, postRequestedFor(urlPathEqualTo(RELEASES)));
        assertThat(column("attempts")).isEqualTo(0);
    }

    /**
     * PostgreSQL chose a plan that claimed both when its statistics were from when there was one update,
     * and the first one due was also stored first.
     */
    @Test
    void claimsOneUpdateAtATimeWhenTheStatisticsAreOutdated() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Instant leaseUntil = now.plusSeconds(60);
        drafts.requestUpdate(1, now, now);
        jdbc.sql("analyze changelog_draft").update();
        drafts.requestUpdate(2, now, now);

        var first = drafts.claimNext(now, leaseUntil).orElseThrow();
        assertThat(first.repositoryId()).isEqualTo(1);
        assertThat(claimedRepositories()).containsExactly(1L);

        var second = drafts.claimNext(now, leaseUntil).orElseThrow();
        assertThat(second.repositoryId()).isEqualTo(2);
        assertThat(claimedRepositories()).containsExactlyInAnyOrder(1L, 2L);
        assertThat(drafts.claimNext(now, leaseUntil)).isEmpty();
    }

    private void merge(int number, String title, String mergeCommit, String base) {
        send("closed", number, title, mergeCommit, base);
    }

    private void edit(int number, String title, String mergeCommit) {
        send("edited", number, title, mergeCommit, "main");
    }

    private void send(String action, int number, String title, String mergeCommit, String base) {
        GITHUB.stubFor(get(urlPathEqualTo(REPO_PATH + "/pulls/" + number)).willReturn(
                okJson(JSON.writeValueAsString(GitHubPayloads.pullRequestNode(pr(number, title))))));
        String delivery = UUID.randomUUID().toString();
        postWebhook("pull_request", delivery, mergePayload(action, number, title, mergeCommit, base));
        awaitSettled(delivery);
        jdbc.sql("""
                        insert into github_history_sync
                            (repository_id, kind, data_since, since, pass_started_at, next_run_at, completed_at)
                        values (:id, 'PULL_REQUESTS', now(), now(), now(), now(), now())
                        on conflict do nothing
                        """)
                .param("id", REPOSITORY_ID).update();
    }

    private static String mergePayload(String action, int number, String title, String mergeCommit, String base) {
        return GitHubPayloads.pullRequest(action, pr(number, title))
                .replace("c".repeat(40), mergeCommit)
                .replace("\"ref\":\"main\"", "\"ref\":\"" + base + "\"");
    }

    private static Pr pr(int number, String title) {
        return new Pr(1000 + number, number, title, "", 1, 1, "open", false, List.of(), "2026-12-01T10:15:00Z")
                .merged("2026-12-02T10:00:00Z");
    }

    /** A draft as this service writes it. */
    private static String draft(long id, String version, String notes) {
        return release(id, version, ReleaseDraft.create(SemanticVersion.parse(version).orElseThrow(), notes).body(), true);
    }

    private static String release(long id, String version, String body, boolean draft) {
        return JSON.writeValueAsString(Map.of("id", id, "tag_name", version, "name", version, "body", body,
                "target_commitish", "c0", "draft", draft, "author", Map.of("type", "Bot")));
    }

    private List<Long> claimedRepositories() {
        return jdbc.sql("select repository_id from changelog_draft where locked_until is not null")
                .query(Long.class).list();
    }

    private Object column(String name) {
        return jdbc.sql("select " + name + " from changelog_draft").query().singleValue();
    }
}
