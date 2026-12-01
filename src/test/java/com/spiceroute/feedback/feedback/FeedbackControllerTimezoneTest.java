package com.spiceroute.feedback.feedback;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class FeedbackControllerTimezoneTest {

    @Test
    void listUsesConfiguredTimezoneForDateBoundaries() {
        FeedbackService service = mock(FeedbackService.class);
        FeedbackController controller =
                new FeedbackController(service, "Asia/Dhaka");

        LocalDate date = LocalDate.of(2026, 12, 1);

        controller.list(
                null, null, null,
                date, date,
                0, 20
        );

        Instant expectedFrom = Instant.parse("2026-11-30T18:00:00Z");
        Instant expectedTo = Instant.parse("2026-12-01T18:00:00Z");

        verify(service).list(
                null, null, null,
                expectedFrom, expectedTo,
                0, 20
        );

        assertEquals(
                expectedFrom,
                date.atStartOfDay(java.time.ZoneId.of("Asia/Dhaka")).toInstant()
        );
    }

    @Test
    void listKeepsMissingDateBoundariesNull() {
        FeedbackService service = mock(FeedbackService.class);
        FeedbackController controller =
                new FeedbackController(service, "Asia/Dhaka");

        controller.list(null, null, null, null, null, 0, 20);

        verify(service).list(
                null, null, null,
                null, null,
                0, 20
        );
    }
}