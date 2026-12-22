
package com.spiceroute.feedback.feedback;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class FeedbackControllerTimezoneTest {

    @Test
    void listUsesConfiguredTimezoneForDateBoundaries() {
        FeedbackService service = mock(FeedbackService.class);
        FeedbackController controller =
                new FeedbackController(
                        service, mock(FeedbackSubmissionService.class), "Asia/Dhaka"
                );

        LocalDate date = LocalDate.of(2026, 12, 1);

        controller.list(
                null, null, null, null, null,
                date, date,
                0, 20
        );

        Instant expectedFrom = Instant.parse("2026-11-30T18:00:00Z");
        Instant expectedTo = Instant.parse("2026-12-01T18:00:00Z");

        verify(service).list(
                null, null, null, null, null,
                expectedFrom, expectedTo,
                0, 20
        );

        assertEquals(
                expectedFrom,
                date.atStartOfDay(ZoneId.of("Asia/Dhaka")).toInstant()
        );
    }

    @Test
    void listKeepsMissingDateBoundariesNull() {
        FeedbackService service = mock(FeedbackService.class);
        FeedbackController controller =
                new FeedbackController(service, mock(FeedbackSubmissionService.class), "Asia/Dhaka");

        controller.list(
                null, null, null, null, null,
                null, null,
                0, 20
        );

        verify(service).list(
                null, null, null, null, null,
                null, null,
                0, 20
        );
    }

    @Test
    void listPassesTableAndNormalizedLanguageFilters() {
        FeedbackService service = mock(FeedbackService.class);
        FeedbackController controller =
                new FeedbackController(service, mock(FeedbackSubmissionService.class), "Asia/Dhaka");

        UUID branchId = UUID.randomUUID();
        UUID tableId = UUID.randomUUID();

        controller.list(
                branchId, tableId, (short) 2, (short) 5, " BN ",
                null, null,
                1, 10
        );

        verify(service).list(
                branchId, tableId, (short) 2, (short) 5, "bn",
                null, null,
                1, 10
        );
    }
}
