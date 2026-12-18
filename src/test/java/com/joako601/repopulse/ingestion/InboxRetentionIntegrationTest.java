package com.joako601.repopulse.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import com.joako601.repopulse.ingestion.application.PurgeInboxService;
import com.joako601.repopulse.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class InboxRetentionIntegrationTest extends IntegrationTest {

    @Autowired
    PurgeInboxService purgeInbox;

    @Test
    void deletesOnlyFinishedWebhooksPastTheirRetention() {
        insert("old-processed", "PROCESSED", 31);
        insert("old-ignored", "IGNORED", 31);
        insert("recent-processed", "PROCESSED", 29);
        insert("old-failed", "FAILED", 31);

        assertThat(purgeInbox.purge()).isEqualTo(2);

        assertThat(jdbc.sql("select delivery_id from webhook_inbox").query(String.class).list())
                .containsExactlyInAnyOrder("recent-processed", "old-failed");
    }

    private void insert(String deliveryId, String status, int daysAgo) {
        jdbc.sql("""
                        insert into webhook_inbox (delivery_id, event_type, payload, status, next_attempt_at, processed_at)
                        values (:id, 'ping', '{}', :status, 'infinity',
                                case when :status = 'FAILED' then null else now() - make_interval(days => :days) end)
                        """)
                .param("id", deliveryId).param("status", status).param("days", daysAgo).update();
    }
}
