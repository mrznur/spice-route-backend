
package com.spiceroute.feedback.feedback;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Set;
import java.util.UUID;

import com.spiceroute.feedback.common.ApiException;

@Tag(name = "Feedback", description = "Customer feedback submission and dashboard listing")
@RestController
@RequestMapping("/api")
public class FeedbackController {

    private static final Set<String> ALLOWED_LANGUAGES =
            Set.of("en", "bn", "banglish");

    private final FeedbackService service;
    private final ZoneId zone;

    public FeedbackController(
            FeedbackService service,
            @Value("${app.timezone:Asia/Dhaka}") String timezone
    ) {
        this.service = service;
        this.zone = ZoneId.of(timezone);
    }

    /** Public — called by the customer QR page. No authentication required. */
    @PostMapping("/public/feedback")
    @ResponseStatus(HttpStatus.CREATED)
    public FeedbackResponse submit(@Valid @RequestBody SubmitFeedbackRequest req) {
        return service.submit(req);
    }

    // Backward-compatible overload for existing callers and tests.
    public FeedbackPageResponse list(
            UUID branchId,
            UUID tableId,
            Short minRating,
            Short maxRating,
            String language,
            LocalDate from,
            LocalDate to,
            int page,
            int size
    ) {
        String normalizedLanguage = language == null
                ? null
                : language.trim().toLowerCase();

        if (normalizedLanguage != null
                && !normalizedLanguage.isEmpty()
                && !ALLOWED_LANGUAGES.contains(normalizedLanguage)) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "Language must be en, bn, or banglish"
            );
        }

        Instant fromInstant = from == null
                ? null
                : from.atStartOfDay(zone).toInstant();

        Instant toInstant = to == null
                ? null
                : to.plusDays(1).atStartOfDay(zone).toInstant();

        return service.list(
                branchId, tableId, minRating, maxRating,
                normalizedLanguage, fromInstant, toInstant, page, size
        );
    }

    /** Authenticated — paginated feedback list for the dashboard. */
    @GetMapping("/feedback")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','OWNER','MANAGER')")
    public FeedbackPageResponse list(
            @RequestParam(required = false) UUID branchId,
            @RequestParam(required = false) UUID tableId,
            @RequestParam(required = false) Short minRating,
            @RequestParam(required = false) Short maxRating,
            @RequestParam(required = false) String language,
            @RequestParam(required = false) String search,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        String normalizedLanguage = language == null
                ? null
                : language.trim().toLowerCase();

        if (normalizedLanguage != null
                && !normalizedLanguage.isEmpty()
                && !ALLOWED_LANGUAGES.contains(normalizedLanguage)) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "Language must be en, bn, or banglish"
            );
        }

        Instant fromInstant = from == null
                ? null
                : from.atStartOfDay(zone).toInstant();

        Instant toInstant = to == null
                ? null
                : to.plusDays(1).atStartOfDay(zone).toInstant();

        if (search == null || search.isBlank()) {
            return service.list(
                    branchId,
                    tableId,
                    minRating,
                    maxRating,
                    normalizedLanguage,
                    fromInstant,
                    toInstant,
                    page,
                    size
            );
        }

        return service.list(
                branchId,
                tableId,
                minRating,
                maxRating,
                normalizedLanguage,
                search,
                fromInstant,
                toInstant,
                page,
                size
        );
    }

    /** Authenticated — summary stats for performance/dashboard pages. */
    @GetMapping("/feedback/stats")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','OWNER','MANAGER')")
    public FeedbackStatsResponse stats(@RequestParam(required = false) UUID branchId) {
        return service.stats(branchId);
    }
}
