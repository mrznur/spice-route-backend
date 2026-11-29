
package com.spiceroute.feedback.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.spiceroute.feedback.repository.AiUsageLogRepository;

@SpringBootTest
@ActiveProfiles("test")
class AiUsageLogTransactionTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AiUsageLogService usageLogService;

    @Autowired
    private AiUsageLogRepository usageLogs;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void failureLogSurvivesOuterTransactionRollback() {
        UUID restaurantId = UUID.randomUUID();
        String slug = "transaction-test-" + restaurantId;

        jdbc.update(
                """
                INSERT INTO restaurants (id, name, slug)
                VALUES (?, ?, ?)
                """,
                restaurantId,
                "Transaction Test Restaurant",
                slug
        );

        try {
            TransactionTemplate transaction =
                    new TransactionTemplate(transactionManager);

            transaction.executeWithoutResult(status -> {
                usageLogService.recordFailure(restaurantId);

                // Roll back the outer transaction deliberately.
                status.setRollbackOnly();
            });

            Integer count = jdbc.queryForObject(
                    """
                    SELECT COUNT(*)
                    FROM ai_usage_logs
                    WHERE restaurant_id = ?
                      AND status = 'FAILED'
                    """,
                    Integer.class,
                    restaurantId
            );

            assertEquals(1, count,
                    "The FAILED usage log should survive the outer rollback.");

        } finally {
            jdbc.update(
                    "DELETE FROM restaurants WHERE id = ?",
                    restaurantId
            );
        }
    }

    @Test
    void dailyUsageCountIncludesCompletedAndFailedRequests() {
        UUID restaurantId = UUID.randomUUID();
        String slug = "quota-test-" + restaurantId;

        jdbc.update(
                """
                INSERT INTO restaurants (id, name, slug)
                VALUES (?, ?, ?)
                """,
                restaurantId,
                "Quota Test Restaurant",
                slug
        );

        Instant start = Instant.parse("2026-11-28T00:00:00Z");
        Instant end = Instant.parse("2026-11-29T00:00:00Z");

        try {
            jdbc.update(
                    """
                    INSERT INTO ai_usage_logs
                        (id, restaurant_id, status, created_at)
                    VALUES
                        (?, ?, 'COMPLETED', ?),
                        (?, ?, 'FAILED', ?),
                        (?, ?, 'COMPLETED', ?)
                    """,
                    UUID.randomUUID(), restaurantId,
                    java.sql.Timestamp.from(
                            Instant.parse("2026-11-28T05:00:00Z")
                    ),
                    UUID.randomUUID(), restaurantId,
                    java.sql.Timestamp.from(
                            Instant.parse("2026-11-28T10:00:00Z")
                    ),
                    UUID.randomUUID(), restaurantId,
                    java.sql.Timestamp.from(
                            Instant.parse("2026-11-29T00:00:00Z")
                    )
            );

            long count = usageLogs
                    .countByRestaurantIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                            restaurantId,
                            start,
                            end
                    );

            assertEquals(2, count,
                    "The count should include COMPLETED and FAILED records "
                            + "inside the time window, but exclude the next day.");

        } finally {
            jdbc.update(
                    "DELETE FROM restaurants WHERE id = ?",
                    restaurantId
            );
        }
    }
}
