package com.joako601.repopulse.changelog;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.joako601.repopulse.support.GitHubPayloads.INSTALLATION_ID;
import static com.joako601.repopulse.support.GitHubPayloads.REPOSITORY_ID;
import static com.joako601.repopulse.support.GitHubStubs.REPO_PATH;
import static org.assertj.core.api.Assertions.assertThat;

import com.joako601.repopulse.github.application.CatalogStore;
import com.joako601.repopulse.github.domain.Installation;
import com.joako601.repopulse.github.domain.PullRequest;
import com.joako601.repopulse.github.domain.PullRequestState;
import com.joako601.repopulse.github.domain.Repository;
import com.joako601.repopulse.support.GitHubReleaseStubs;
import com.joako601.repopulse.support.IntegrationTest;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

class ChangelogApiIntegrationTest extends IntegrationTest {

    private static final String CHANGELOG = "/api/v1/repositories/octo-org/hello-world/changelog";

    @Autowired
    CatalogStore catalog;

    @BeforeEach
    void storePullRequests() {
        catalog.saveInstallation(Installation.idOnly(INSTALLATION_ID));
        catalog.saveRepository(new Repository(REPOSITORY_ID, INSTALLATION_ID, "octo-org", "hello-world", true, "main"));
        merged(1, "feat: released before", "c1", "main");
        merged(2, "feat(api): add search", "c2", "main");
        merged(3, "Tidy up", "c3", "main");
        merged(4, "feat!: on another branch", "c2", "next");
        GitHubReleaseStubs.mainBranch(GITHUB, "c4");
        GitHubReleaseStubs.tags(GITHUB, "nightly", "c4", "v1.10.0-rc.1", "c3", "v1.9.0", "c1", "v1.2.0", "c0");
        GitHubReleaseStubs.commits(GITHUB, "c1", "c2", "c3", "c4");
    }

    @Test
    void listsWhatWasMergedSinceTheLastVersion() {
        assertThat(changelog(MediaType.APPLICATION_JSON_VALUE)).hasStatusOk().bodyJson().isStrictlyEqualTo("""
                {
                  "repository": "octo-org/hello-world", "previousVersion": "v1.9.0", "nextVersion": "v1.10.0",
                  "historyComplete": false, "unlinkedCommits": 1,
                  "sections": [
                    {"title": "Features", "changes": [
                      {"number": 2, "type": "FEAT", "scope": "api", "description": "add search", "breaking": false}]},
                    {"title": "Other changes", "changes": [
                      {"number": 3, "type": null, "scope": null, "description": "Tidy up", "breaking": false}]}
                  ]
                }""");
    }

    @Test
    void answersAsMarkdownOnRequestAndAsJsonByDefault() {
        assertThat(changelog("text/markdown")).hasStatusOk().bodyText().startsWith("""
                ## Features

                - **api:** add search (#2)
                """);
        assertThat(changelog("*/*")).hasStatusOk().hasContentTypeCompatibleWith(MediaType.APPLICATION_JSON);
    }

    @Test
    void coversEverythingWhenThereAreNoVersions() {
        GitHubReleaseStubs.tags(GITHUB);

        var response = changelog(MediaType.APPLICATION_JSON_VALUE);

        assertThat(response).bodyJson().extractingPath("$.nextVersion").isEqualTo("v0.1.0");
        assertThat(response).bodyJson().extractingPath("$.previousVersion").isNull();
        assertThat(response).bodyJson().extractingPath("$.sections[0].changes.length()").isEqualTo(2);
    }

    @Test
    void proposesNothingWhenEverythingIsReleased() {
        GitHubReleaseStubs.tags(GITHUB, "v2.0.0", "c4");

        assertThat(changelog(MediaType.APPLICATION_JSON_VALUE)).bodyJson().extractingPath("$.nextVersion").isNull();
    }

    @Test
    void requiresAnApiKeyAndAKnownRepository() {
        assertThat(mvc.get().uri(CHANGELOG)).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/api/v1/repositories/octo-org/unknown/changelog").accept("text/markdown")
                .header(HttpHeaders.AUTHORIZATION, "Bearer test-api-key")).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void explainsWhyGitHubCouldNotAnswer() {
        failTagsWith(403, null);
        assertThat(changelog(MediaType.APPLICATION_JSON_VALUE)).hasStatus(HttpStatus.BAD_GATEWAY)
                .bodyJson().extractingPath("$.detail").asString().contains("Contents permission");

        failTagsWith(500, null);
        assertThat(changelog(MediaType.APPLICATION_JSON_VALUE)).hasStatus(HttpStatus.BAD_GATEWAY);

        failTagsWith(429, "30");
        assertThat(changelog("text/markdown")).hasStatus(HttpStatus.SERVICE_UNAVAILABLE).containsHeader(HttpHeaders.RETRY_AFTER);
    }

    private static void failTagsWith(int status, String retryAfter) {
        var response = aResponse().withStatus(status);
        if (retryAfter != null) {
            response.withHeader("Retry-After", retryAfter);
        }
        GITHUB.stubFor(get(urlPathEqualTo(REPO_PATH + "/tags")).willReturn(response));
    }

    private MvcTestResult changelog(String accept) {
        return mvc.get().uri(CHANGELOG).accept(accept).header(HttpHeaders.AUTHORIZATION, "Bearer test-api-key").exchange();
    }

    private void merged(int number, String title, String mergeCommit, String base) {
        Instant at = Instant.parse("2026-12-01T00:00:00Z").plusSeconds(number);
        catalog.savePullRequestIfNewer(new PullRequest(number, REPOSITORY_ID, number, title, "octocat",
                PullRequestState.MERGED, false, 1, 1, 1, "abc", base, at, at, at, at, mergeCommit, title.contains("!:")));
    }
}
