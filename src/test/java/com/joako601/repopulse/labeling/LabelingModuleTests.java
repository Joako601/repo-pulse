package com.joako601.repopulse.labeling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import com.joako601.repopulse.TestcontainersConfiguration;
import com.joako601.repopulse.ingestion.events.PullRequestInfo;
import com.joako601.repopulse.ingestion.events.PullRequestWebhookReceived;
import com.joako601.repopulse.ingestion.events.RepositoryInfo;
import com.joako601.repopulse.labeling.application.LabelGateway;
import com.joako601.repopulse.labeling.application.LabelGateway.PullRequestContent;
import com.joako601.repopulse.shared.RepositoryRef;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Boots only the labeling module and drives it through its public trigger, the domain event. Proves
 * the module works without ingestion's or github's beans.
 */
@ApplicationModuleTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class LabelingModuleTests {

    private static final RepositoryRef REPO = new RepositoryRef(42, "octo-org", "hello-world");

    @MockitoBean
    LabelGateway gateway;

    @Test
    void reactsToPullRequestEvent(Scenario scenario) {
        var transactionActive = new AtomicReference<Boolean>();
        given(gateway.fetchPullRequest(REPO, 7)).willAnswer(call -> {
            transactionActive.set(TransactionSynchronizationManager.isActualTransactionActive());
            return new PullRequestContent("docs: explain setup", "", 3, 2, List.of("size/M"));
        });
        given(gateway.repositoryLabelKeys(REPO)).willReturn(Set.of("size/xs"));

        scenario.publish(event("synchronize"))
                .andWaitForStateChange(() -> {
                    verify(gateway, timeout(5_000)).removeLabel(REPO, 7, "size/M");
                    return true;
                })
                .andVerify(done -> {
                    verify(gateway).createLabel(eq(REPO), any());
                    verify(gateway).addLabels(REPO, 7, List.of("type/docs", "size/XS"));
                    // No database connection may be held while calling GitHub.
                    assertThat(transactionActive.get()).isFalse();
                });
    }

    private static PullRequestWebhookReceived event(String action) {
        Instant now = Instant.parse("2026-12-01T10:00:00Z");
        return new PullRequestWebhookReceived("delivery-1", action, 42,
                new RepositoryInfo(1001, "octo-org", "hello-world", "octo-org/hello-world", true, "main"),
                new PullRequestInfo(555, 7, "docs: explain setup", "octocat", "open", false, false, 3, 2, 1,
                        "abc", "main", List.of(), now, now, null, null, false, null));
    }
}
