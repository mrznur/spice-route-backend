
package com.spiceroute.feedback.ai;

import com.spiceroute.feedback.branch.BranchService;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.AiSummary;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.Feedback;
import com.spiceroute.feedback.ai.AiSummaryRepository;
import com.spiceroute.feedback.branch.BranchRepository;
import com.spiceroute.feedback.feedback.FeedbackSpecs;
import com.spiceroute.feedback.feedback.FeedbackRepository;
import com.spiceroute.feedback.security.CurrentUser;
import com.spiceroute.feedback.subscription.SubscriptionLimitService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class AiSummaryService {

    private static final Logger log =
            LoggerFactory.getLogger(AiSummaryService.class);

    private static final int MIN_COMMENTS = 5;
    private static final int MAX_RANGE_DAYS = 365;

    /*
     * Increment this whenever the report schema or prompt changes
     * in a way that should invalidate previously generated reports.
     */
    private static final String REPORT_VERSION = "restaurant-report-v4-category-feedback";

    private final FeedbackRepository feedbacks;
    private final AiSummaryRepository summaries;
    private final BranchService branchService;
    private final BranchRepository branches;
    private final AiProvider aiProvider;
    private final AiSummaryTransactionService transactionService;
    private final SubscriptionLimitService subscriptionLimits;
    private final ZoneId zone;
    private final AiSummaryResultMapper resultMapper;


    public AiSummaryService(
            FeedbackRepository feedbacks,
            AiSummaryRepository summaries,
            BranchService branchService,
            BranchRepository branches,
            AiProvider aiProvider,
            AiSummaryTransactionService transactionService,
            SubscriptionLimitService subscriptionLimits,
            AiSummaryResultMapper resultMapper,
            @Value("${app.timezone:Asia/Dhaka}") String timezone
    ) {
        this.feedbacks = feedbacks;
        this.summaries = summaries;
        this.branchService = branchService;
        this.branches = branches;
        this.aiProvider = aiProvider;
        this.transactionService = transactionService;
        this.subscriptionLimits = subscriptionLimits;
        this.resultMapper = resultMapper;
        this.zone = ZoneId.of(timezone);
    }

    static DateBounds dateBounds(
            LocalDate dateFrom,
            LocalDate dateTo,
            ZoneId zone
    ) {
        return new DateBounds(
                dateFrom.atStartOfDay(zone).toInstant(),
                dateTo.plusDays(1).atStartOfDay(zone).toInstant()
        );
    }

    record DateBounds(Instant from, Instant toExclusive) {}

    /**
     * Coordinates the AI summary workflow.
     *
     * No database transaction is held while Gemini is running.
     */
    public AiSummaryResponse summarise(AiSummaryRequest req) {
        UUID userId = CurrentUser.get().userId();

        branchService.requireAccessible(req.branchId());

        UUID restaurantId = branches.findById(req.branchId())
                .map(Branch::getRestaurantId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "Branch not found"
                ));

        subscriptionLimits.requireAiSummaries(restaurantId);

        if (req.dateFrom().isAfter(req.dateTo())) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "dateFrom must not be after dateTo"
            );
        }

        if (req.dateFrom().until(
                req.dateTo(),
                java.time.temporal.ChronoUnit.DAYS
        ) > MAX_RANGE_DAYS) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "Date range cannot exceed 1 year"
            );
        }

        DateBounds bounds = dateBounds(
                req.dateFrom(),
                req.dateTo(),
                zone
        );

        var spec = FeedbackSpecs.search(
                restaurantId,
                Set.of(req.branchId()),
                req.branchId(),
                null,
                null,
                null,
                null,
                bounds.from(),
                bounds.toExclusive()
        );

        List<Feedback> all = feedbacks.findAll(spec);

        List<String> rawComments = all.stream()
                .map(feedback -> java.util.stream.Stream.of(
                        feedback.getComment(),
                        feedback.getFoodRating() == null ? null : "Food rating: " + feedback.getFoodRating() + "/5",
                        feedback.getFoodComment() == null ? null : "Food comment: " + feedback.getFoodComment(),
                        feedback.getServiceRating() == null ? null : "Service rating: " + feedback.getServiceRating() + "/5",
                        feedback.getServiceComment() == null ? null : "Service comment: " + feedback.getServiceComment(),
                        feedback.getAmbienceRating() == null ? null : "Ambience rating: " + feedback.getAmbienceRating() + "/5",
                        feedback.getAmbienceComment() == null ? null : "Ambience comment: " + feedback.getAmbienceComment()
                ).filter(value -> value != null && !value.isBlank())
                 .collect(java.util.stream.Collectors.joining("\\n")))
                .filter(value -> value.trim().length() > 3)
                .toList();

        if (rawComments.size() < MIN_COMMENTS) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "Not enough feedback to generate a summary. "
                            + "At least " + MIN_COMMENTS + " comments are required "
                            + "(found " + rawComments.size() + ")."
            );
        }

        // Strip PII before hashing or sending comments to AI.
        List<String> stripped = rawComments.stream()
                .map(PiiStripper::strip)
                .filter(s -> !s.isBlank())
                .toList();

        if (stripped.size() < MIN_COMMENTS) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "Not enough usable feedback to generate a summary."
            );
        }

        // The report version is included in the hash.
        // Old reports therefore cannot satisfy this cache lookup.
        String inputHash = hash(stripped);

        if (!req.forceRegenerate()) {
    var cached = summaries
            .findByRestaurantIdAndBranchIdAndDateFromAndDateToAndInputHash(
                    restaurantId,
                    req.branchId(),
                    req.dateFrom(),
                    req.dateTo(),
                    inputHash
            );

    if (cached.isPresent()) {
        log.debug(
                "AI summary cache hit for branch {} [{} – {}]",
                req.branchId(),
                req.dateFrom(),
                req.dateTo()
        );

        return resultMapper.toResponse(cached.get(), true, stripped);
    }
}

        AiSummaryTransactionService.ReservationResult reservation =
                transactionService.reserveQuota(
                        restaurantId,
                        req.branchId(),
                        req.dateFrom(),
                        req.dateTo(),
                        inputHash,
                        req.forceRegenerate()
                );

        if (reservation.isCached()) {
            log.debug(
                    "AI summary cache hit after waiting for restaurant lock: {}",
                    restaurantId
            );

            return resultMapper.toResponse(
                    reservation.cachedSummary(),
                    true,
                    stripped
            );
        }

        UUID reservationId = reservation.reservationId();

        try {
            String prompt = AiPromptBuilder.build(stripped);

            AiGenerationResult result = aiProvider.generate(prompt);

            String safeResult = resultMapper.sanitizeResult(
                    result.text(),
                    stripped
            );

            AiSummary summary = new AiSummary();
            summary.setRestaurantId(restaurantId);
            summary.setBranchId(req.branchId());
            summary.setRequestedBy(userId);
            summary.setDateFrom(req.dateFrom());
            summary.setDateTo(req.dateTo());
            summary.setInputHash(inputHash);
            summary.setCommentCount(stripped.size());
            summary.setResult(safeResult);
            summary.setStatus("COMPLETED");

            AiSummary savedSummary = transactionService.completeReservation(
                    reservationId,
                    summary,
                    result.inputTokens(),
                    result.outputTokens()
            );

            return resultMapper.toResponse(savedSummary, false, stripped);

        } catch (RuntimeException ex) {
            try {
                transactionService.failReservation(
                        reservationId,
                        restaurantId
                );
            } catch (RuntimeException loggingEx) {
                log.error(
                        "Could not mark AI reservation {} as FAILED",
                        reservationId,
                        loggingEx
                );
            }

            throw ex;
        }
    }

    private static String hash(List<String> comments) {
        try {
            List<String> sorted = comments.stream()
                    .sorted()
                    .toList();

            MessageDigest digest = MessageDigest.getInstance("SHA-256");

            digest.update(
                    (REPORT_VERSION + "|").getBytes(StandardCharsets.UTF_8)
            );

            sorted.forEach(comment -> {
                digest.update(comment.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '\n');
            });

            return HexFormat.of().formatHex(digest.digest());

        } catch (Exception ex) {
            throw new IllegalStateException(
                    "SHA-256 not available",
                    ex
            );
        }
    }
}
