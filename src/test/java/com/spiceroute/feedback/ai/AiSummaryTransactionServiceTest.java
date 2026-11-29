
package com.spiceroute.feedback.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.UUID;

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

        assertTrue(true);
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
