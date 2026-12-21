package com.joako601.repopulse.metrics.application;

import com.joako601.repopulse.github.PullRequestCatalog;
import com.joako601.repopulse.github.PullRequestCatalog.CatalogPullRequest;
import com.joako601.repopulse.github.PullRequestCatalog.CatalogRepository;
import com.joako601.repopulse.github.PullRequestCatalog.ImportStatus;
import com.joako601.repopulse.metrics.PullRequestFlow;
import com.joako601.repopulse.metrics.domain.Interval;
import com.joako601.repopulse.metrics.domain.PullRequestFacts;
import com.joako601.repopulse.metrics.domain.PullRequestFacts.Review;
import com.joako601.repopulse.metrics.domain.PullRequestMetrics;
import com.joako601.repopulse.shared.Period;
import com.joako601.repopulse.shared.PullRequestSize;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Use cases: pull request metrics of a repository, as a summary or as a trend.
 */
@Service
public class PullRequestMetricsService implements PullRequestFlow {

    private final PullRequestCatalog catalog;

    public PullRequestMetricsService(PullRequestCatalog catalog) {
        this.catalog = catalog;
    }

    public List<CatalogRepository> repositories() {
        return catalog.repositories();
    }

    /** @throws RepositoryNotFoundException if the App has no access to the repository */
    public Summary summary(String owner, String name, Period period) {
        CatalogRepository repository = find(owner, name);
        return new Summary(fullName(repository), Coverage.of(repository, period),
                PullRequestMetrics.calculate(period, load(repository.id(), period)),
                catalog.countOpenPullRequests(repository.id()));
    }

    /** @throws RepositoryNotFoundException if the App has no access to the repository */
    public Trend trend(String owner, String name, Period period, Interval interval) {
        CatalogRepository repository = find(owner, name);
        List<PullRequestFacts> pullRequests = load(repository.id(), period);
        return new Trend(fullName(repository), Coverage.of(repository, period), interval.split(period).stream()
                .map(part -> PullRequestMetrics.calculate(part, pullRequests))
                .toList());
    }

    @Override
    public Flow of(long repositoryId, Period period) {
        PullRequestMetrics metrics = PullRequestMetrics.calculate(period, load(repositoryId, period));
        return new Flow(metrics.merged(), metrics.mergedWithoutReview(), metrics.timeToMerge(),
                metrics.timeToFirstReview(), metrics.mergedBySize());
    }

    private CatalogRepository find(String owner, String name) {
        return catalog.findRepository(owner, name).orElseThrow(() -> new RepositoryNotFoundException(owner, name));
    }

    private static String fullName(CatalogRepository repository) {
        return repository.owner() + "/" + repository.name();
    }

    private List<PullRequestFacts> load(long repositoryId, Period period) {
        return catalog.findPullRequestsActiveIn(repositoryId, period.start(), period.end()).stream()
                .map(PullRequestMetricsService::toFacts)
                .toList();
    }

    private static PullRequestFacts toFacts(CatalogPullRequest pr) {
        PullRequestSize size = pr.additions() == null || pr.deletions() == null ? null
                : PullRequestSize.of(pr.additions(), pr.deletions());
        return new PullRequestFacts(pr.authorLogin(), pr.openedAt(), pr.readyForReviewAt(), pr.mergedAt(), pr.closedAt(),
                size, pr.reviews().stream()
                        .map(review -> new Review(review.reviewerLogin(), review.reviewerIsBot(), review.submittedAt()))
                        .toList());
    }

    /**
     * How far the stored data can be trusted for a period.
     *
     * @param complete  the import finished and reaches back to the start of the period
     * @param dataSince null if the import is not scheduled yet
     */
    public record Coverage(boolean complete, Instant dataSince) {

        static Coverage of(CatalogRepository repository, Period period) {
            boolean complete = repository.importStatus() == ImportStatus.COMPLETE
                    && !period.start().isBefore(repository.dataSince());
            return new Coverage(complete, repository.dataSince());
        }
    }

    /** @param openNow pull requests open at this moment, whatever the period */
    public record Summary(String repository, Coverage coverage, PullRequestMetrics metrics, int openNow) {
    }

    public record Trend(String repository, Coverage coverage, List<PullRequestMetrics> parts) {
    }
}
