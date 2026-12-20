package com.joako601.repopulse.support;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.joako601.repopulse.support.GitHubStubs.REPO_PATH;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * Stubs of what changelogs read from GitHub: the main branch, tags and the commits between them.
 */
public final class GitHubReleaseStubs {

    private GitHubReleaseStubs() {
    }

    /** The default branch is {@code main} and ends at this commit. */
    public static void mainBranch(WireMockServer github, String head) {
        github.stubFor(get(urlPathEqualTo(REPO_PATH)).willReturn(okJson("{\"default_branch\":\"main\"}")));
        github.stubFor(get(urlPathEqualTo(REPO_PATH + "/branches/main"))
                .willReturn(okJson("{\"commit\":{\"sha\":\"%s\"}}".formatted(head))));
    }

    /** @param tags alternating names and commits */
    public static void tags(WireMockServer github, String... tags) {
        StringBuilder json = new StringBuilder();
        for (int i = 0; i < tags.length; i += 2) {
            json.append(i == 0 ? "" : ",").append("{\"name\":\"%s\",\"commit\":{\"sha\":\"%s\"}}".formatted(tags[i], tags[i + 1]));
        }
        github.stubFor(get(urlPathEqualTo(REPO_PATH + "/tags")).willReturn(okJson("[" + json + "]")));
    }

    /** A straight line of commits: {@code base} and then each of {@code commits}. */
    public static void commits(WireMockServer github, String base, String... commits) {
        String[] parents = new String[commits.length];
        for (int i = 0; i < commits.length; i++) {
            parents[i] = i == 0 ? base : commits[i - 1];
        }
        String json = Arrays.stream(commits)
                .map(sha -> "{\"sha\":\"%s\",\"parents\":[{\"sha\":\"%s\"}]}"
                        .formatted(sha, parents[Arrays.asList(commits).indexOf(sha)]))
                .collect(Collectors.joining(","));
        github.stubFor(get(urlPathEqualTo(REPO_PATH + "/compare/" + base + "..." + commits[commits.length - 1]))
                .willReturn(okJson("{\"commits\":[" + json + "]}")));
    }
}
