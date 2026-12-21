package com.joako601.repopulse.github;

import static org.assertj.core.api.Assertions.assertThat;

import com.joako601.repopulse.github.application.CatalogStore;
import com.joako601.repopulse.github.domain.Installation;
import com.joako601.repopulse.github.domain.PullRequest;
import com.joako601.repopulse.github.domain.PullRequestState;
import com.joako601.repopulse.github.domain.Repository;
import com.joako601.repopulse.support.IntegrationTest;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class PullRequestCatalogIntegrationTest extends IntegrationTest {

    private static final long REPO = 1001;
    private static final long OTHER_REPO = 2002;
    private static final Instant OPENED = Instant.parse("2026-10-01T00:00:00Z");
    private static final Instant FROM = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-12-08T00:00:00Z");

    @Autowired
    PullRequestCatalog pullRequests;

    @Autowired
    CatalogStore store;

    @BeforeEach
    void repositories() {
        store.saveInstallation(Installation.idOnly(4242));
        store.saveRepository(new Repository(REPO, 4242, "octo-org", "hello-world", false, "main"));
        store.saveRepository(new Repository(OTHER_REPO, 4242, "octo-org", "other", false, "main"));
    }

    @Test
    void countsOpenPullRequestsNotUpdatedSinceAMoment() {
        assertThat(pullRequests.countOpenPullRequestsNotUpdatedSince(REPO, FROM)).isZero();

        save(1, REPO, PullRequestState.OPEN, false, "2026-11-30T23:59:59Z");
        save(2, REPO, PullRequestState.OPEN, true, "2026-11-01T00:00:00Z");    // a draft
        save(3, REPO, PullRequestState.OPEN, false, "2026-12-01T00:00:00Z");   // at that very moment
        save(4, REPO, PullRequestState.OPEN, false, "2026-12-02T00:00:00Z");
        save(5, REPO, PullRequestState.CLOSED, false, "2026-11-01T00:00:00Z");
        save(6, REPO, PullRequestState.MERGED, false, "2026-11-01T00:00:00Z");
        save(7, OTHER_REPO, PullRequestState.OPEN, false, "2026-11-01T00:00:00Z");

        assertThat(pullRequests.countOpenPullRequestsNotUpdatedSince(REPO, FROM)).isEqualTo(2);
    }

    @Test
    void findsTheTitlesMergedInThePeriod() {
        assertThat(pullRequests.findMergedTitles(REPO, FROM, TO)).isEmpty();

        save(1, REPO, PullRequestState.MERGED, false, "2026-11-30T23:59:59Z");
        save(2, REPO, PullRequestState.MERGED, false, "2026-12-01T00:00:00Z");
        save(3, REPO, PullRequestState.MERGED, false, "2026-12-07T23:59:59Z");
        save(4, REPO, PullRequestState.MERGED, false, "2026-12-08T00:00:00Z"); // to is exclusive
        save(5, REPO, PullRequestState.CLOSED, false, "2026-12-03T00:00:00Z"); // without merging
        save(6, REPO, PullRequestState.OPEN, false, "2026-12-03T00:00:00Z");
        save(7, OTHER_REPO, PullRequestState.MERGED, false, "2026-12-03T00:00:00Z");

        assertThat(pullRequests.findMergedTitles(REPO, FROM, TO)).containsExactlyInAnyOrder("feat: change 2", "feat: change 3");
    }

    /** Closed or merged, if it is, when it was last updated. */
    private void save(int number, long repositoryId, PullRequestState state, boolean draft, String updatedAt) {
        Instant updated = Instant.parse(updatedAt);
        store.savePullRequestIfNewer(new PullRequest(repositoryId * 1000 + number, repositoryId, number,
                "feat: change " + number, "octocat", state, draft, 1, 1, 1, "abc", "main", OPENED,
                state == PullRequestState.MERGED ? updated : null, state == PullRequestState.OPEN ? null : updated,
                updated, state == PullRequestState.MERGED ? "def" : null, false));
    }
}
