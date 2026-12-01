
package com.spiceroute.feedback.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.AiSummary;
import com.spiceroute.feedback.domain.AiUsageLog;
import com.spiceroute.feedback.repository.AiUsageLogRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = "app.ai.daily-limit=2")
@ActiveProfiles("test")
class AiSummaryTransactionServiceTest {

    @Autowired
    private AiSummaryTransactionService transactionService;

    @Autowired
    private AiUsageLogRepository usageLogs;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID restaurantId;
    private UUID branchId;

    @AfterEach
    void cleanUp() {
        if (restaurantId != null) {
            jdbc.update(
                    "DELETE FROM restaurants WHERE id = ?",
                    restaurantId
            );
        }
    }

    @Test
    void handlesReservationCompletionFailureAndDailyLimit() {
        createRestaurantAndBranch();

        LocalDate today = LocalDate.now();

        // First request: create a PENDING reservation.
        AiSummaryTransactionService.ReservationResult failedResult =
                transactionService.reserveQuota(
                        restaurantId,
                        branchId,
                        today,
                        today,
                        "a".repeat(64)
                );

        assertFalse(failedResult.isCached());
        assertNotNull(failedResult.reservationId());

        AiUsageLog pendingLog = usageLogs.findById(
                failedResult.reservationId()
        ).orElseThrow();

        assertEquals("PENDING", pendingLog.getStatus());

        // Simulate Gemini failing.
        transactionService.failReservation(
                failedResult.reservationId()
        );

        AiUsageLog failedLog = usageLogs.findById(
                failedResult.reservationId()
        ).orElseThrow();

        assertEquals("FAILED", failedLog.getStatus());

        // Second request: create another reservation.
        AiSummaryTransactionService.ReservationResult successResult =
                transactionService.reserveQuota(
                        restaurantId,
                        branchId,
                        today,
                        today,
                        "b".repeat(64)
                );

        assertFalse(successResult.isCached());

        AiUsageLog secondPendingLog = usageLogs.findById(
                successResult.reservationId()
        ).orElseThrow();

        assertEquals("PENDING", secondPendingLog.getStatus());

        // Simulate a successful Gemini response.
        AiSummary summary = new AiSummary();
        summary.setRestaurantId(restaurantId);
        summary.setBranchId(branchId);
        summary.setDateFrom(today);
        summary.setDateTo(today);
        summary.setInputHash("b".repeat(64));
        summary.setCommentCount(5);
        summary.setResult("""
                {
                  "overallSentiment": "positive",
                  "praises": [],
                  "complaints": [],
                  "recurringIssues": [],
                  "suggestions": []
                }
                """);

        AiSummary savedSummary = transactionService.completeReservation(
                successResult.reservationId(),
                summary,
                100,
                50
        );

        assertNotNull(savedSummary.getId());

        AiUsageLog completedLog = usageLogs.findById(
                successResult.reservationId()
        ).orElseThrow();

        assertEquals("COMPLETED", completedLog.getStatus());
        assertEquals(savedSummary.getId(), completedLog.getSummaryId());
        assertEquals(100, completedLog.getInputTokens());
        assertEquals(50, completedLog.getOutputTokens());

        // FAILED + COMPLETED = 2 uses.
        // The third request must be rejected.
        ApiException exception = assertThrows(
                ApiException.class,
                () -> transactionService.reserveQuota(
                        restaurantId,
                        branchId,
                        today,
                        today,
                        "c".repeat(64)
                )
        );

        assertEquals(
                HttpStatus.TOO_MANY_REQUESTS,
                exception.getStatus()
        );
    }

    @Test
    void concurrentReservationsCannotExceedDailyLimit() throws Exception {
        createRestaurantAndBranch();

        int requestCount = 6;
        LocalDate today = LocalDate.now();

        ExecutorService executor =
                Executors.newFixedThreadPool(requestCount);

        CountDownLatch ready = new CountDownLatch(requestCount);
        CountDownLatch start = new CountDownLatch(1);

        try {
            List<Future<Boolean>> results = new ArrayList<>();

            for (int i = 0; i < requestCount; i++) {
                String inputHash = String.format("%064x", i + 1);

                results.add(executor.submit(() -> {
                    ready.countDown();

                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException(
                                "Timed out waiting for concurrent test start"
                        );
                    }

                    try {
                        transactionService.reserveQuota(
                                restaurantId,
                                branchId,
                                today,
                                today,
                                inputHash
                        );

                        return true;

                    } catch (ApiException exception) {
                        if (exception.getStatus()
                                == HttpStatus.TOO_MANY_REQUESTS) {
                            return false;
                        }

                        throw exception;
                    }
                }));
            }

            assertEquals(
                    true,
                    ready.await(10, TimeUnit.SECONDS),
                    "All requests should be ready before starting."
            );

            // Release all requests at approximately the same time.
            start.countDown();

            int successfulReservations = 0;
            int rejectedReservations = 0;

            for (Future<Boolean> result : results) {
                if (result.get(30, TimeUnit.SECONDS)) {
                    successfulReservations++;
                } else {
                    rejectedReservations++;
                }
            }

            assertEquals(
                    2,
                    successfulReservations,
                    "Only two reservations should be accepted."
            );

            assertEquals(
                    4,
                    rejectedReservations,
                    "The remaining four reservations should be rejected."
            );

            Integer storedReservations = jdbc.queryForObject(
                    """
                    SELECT COUNT(*)
                    FROM ai_usage_logs
                    WHERE restaurant_id = ?
                    """,
                    Integer.class,
                    restaurantId
            );

            assertEquals(
                    2,
                    storedReservations,
                    "The database should contain exactly two reservations."
            );

        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    private void createRestaurantAndBranch() {
        restaurantId = UUID.randomUUID();
        branchId = UUID.randomUUID();

        jdbc.update(
                """
                INSERT INTO restaurants (id, name, slug, status)
                VALUES (?, ?, ?, 'ACTIVE')
                """,
                restaurantId,
                "AI Quota Test Restaurant",
                "ai-quota-test-" + restaurantId
        );

        jdbc.update(
                """
                INSERT INTO branches (id, restaurant_id, name)
                VALUES (?, ?, ?)
                """,
                branchId,
                restaurantId,
                "AI Quota Test Branch"
        );
    }
}
