
package com.spiceroute.feedback.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.spiceroute.feedback.branch.BranchService;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.AiSummary;
import com.spiceroute.feedback.domain.AiUsageLog;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.Feedback;
import com.spiceroute.feedback.repository.AiSummaryRepository;
import com.spiceroute.feedback.repository.AiUsageLogRepository;
import com.spiceroute.feedback.repository.BranchRepository;
import com.spiceroute.feedback.repository.FeedbackSpecs;
import com.spiceroute.feedback.repository.FeedbackRepository;
import com.spiceroute.feedback.security.CurrentUser;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class AiSummaryService {

    private static final Logger log =
            LoggerFactory.getLogger(AiSummaryService.class);

    private static final int MIN_COMMENTS = 5;
    private static final int MAX_RANGE_DAYS = 365;
    private static final int MAX_EXAMPLES_PER_FINDING = 3;

    private final FeedbackRepository feedbacks;
    private final AiSummaryRepository summaries;
    private final AiUsageLogRepository usageLogs;
    private final AiUsageLogService usageLogService;
    private final BranchService branchService;
    private final BranchRepository branches;
    private final GeminiClient gemini;
    private final int dailyLimit;
    private final ZoneId quotaZone;

    private final ObjectMapper mapper = new ObjectMapper();

    public AiSummaryService(
            FeedbackRepository feedbacks,
            AiSummaryRepository summaries,
            AiUsageLogRepository usageLogs,
            AiUsageLogService usageLogService,
            BranchService branchService,
            BranchRepository branches,
            GeminiClient gemini,
            @Value("${app.ai.daily-limit:20}") int dailyLimit,
            @Value("${app.ai.quota-timezone:Asia/Dhaka}") String quotaTimezone
    ) {
        this.feedbacks = feedbacks;
        this.summaries = summaries;
        this.usageLogs = usageLogs;
        this.usageLogService = usageLogService;
        this.branchService = branchService;
        this.branches = branches;
        this.gemini = gemini;

        if (dailyLimit < 1) {
            throw new IllegalArgumentException(
                    "AI daily limit must be at least 1"
            );
        }

        this.dailyLimit = dailyLimit;
        this.quotaZone = ZoneId.of(quotaTimezone);
    }

    @Transactional
    public AiSummaryResponse summarise(AiSummaryRequest req) {
        UUID userId = CurrentUser.get().userId();

        // Enforce branch access, including manager scope.
        branchService.requireAccessible(req.branchId());

        // Resolve the actual restaurant from the authorized branch.
        UUID restaurantId = branches.findById(req.branchId())
                .map(Branch::getRestaurantId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "Branch not found"
                ));

        // Validate date range.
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

        // Fetch comments for the authorized branch and date range.
        Instant from = req.dateFrom()
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant();

        Instant to = req.dateTo()
                .plusDays(1)
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant();

        var spec = FeedbackSpecs.search(
                restaurantId,
                Set.of(req.branchId()),
                req.branchId(),
                null,
                null,
                from,
                to
        );

        List<Feedback> all = feedbacks.findAll(spec);

        // Keep only rows that have a meaningful comment.
        List<String> rawComments = all.stream()
                .map(Feedback::getComment)
                .filter(c -> c != null && !c.isBlank() && c.trim().length() > 3)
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

        // Compute cache key from sorted stripped comments.
        String inputHash = hash(stripped);

        // First cache check: common cache hits do not consume quota.
        var cached = summaries.findByRestaurantIdAndBranchIdAndDateFromAndDateToAndInputHash(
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

            return toResponse(cached.get(), true, stripped);
        }

        // Serialize quota checks for this restaurant.
        // This method must run inside the current transaction.
        usageLogService.lockRestaurant(restaurantId);

        // Recheck cache after acquiring the lock.
        // Another request may have generated this summary while we waited.
        cached = summaries.findByRestaurantIdAndBranchIdAndDateFromAndDateToAndInputHash(
                restaurantId,
                req.branchId(),
                req.dateFrom(),
                req.dateTo(),
                inputHash
        );

        if (cached.isPresent()) {
            log.debug(
                    "AI summary cache hit after waiting for restaurant lock: {}",
                    restaurantId
            );

            return toResponse(cached.get(), true, stripped);
        }

        // Check this restaurant's usage for the current local calendar day.
        LocalDate today = LocalDate.now(quotaZone);

        Instant dayStart = today
                .atStartOfDay(quotaZone)
                .toInstant();

        Instant nextDayStart = today
                .plusDays(1)
                .atStartOfDay(quotaZone)
                .toInstant();

        long usedToday = usageLogs
                .countByRestaurantIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                        restaurantId,
                        dayStart,
                        nextDayStart
                );

        if (usedToday >= dailyLimit) {
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "This restaurant has reached its daily AI summary limit. "
                            + "Please try again tomorrow."
            );
        }

        // Build prompt and call Gemini.
        String prompt = AiPromptBuilder.build(stripped);

        GeminiClient.GeminiResult result;

        AiUsageLog usageLog = new AiUsageLog();
        usageLog.setRestaurantId(restaurantId);

        try {
            result = gemini.generate(prompt);
            usageLog.setInputTokens(result.inputTokens());
            usageLog.setOutputTokens(result.outputTokens());
            usageLog.setStatus("COMPLETED");
        } catch (RuntimeException ex) {
            // Persist failure independently so it survives transaction rollback.
            try {
                usageLogService.recordFailure(restaurantId);
            } catch (RuntimeException loggingEx) {
                log.error(
                        "Could not persist failed AI usage log for restaurant {}",
                        restaurantId,
                        loggingEx
                );
            }

            throw ex;
        }

        // Validate and sanitize Gemini output before persistence.
        String safeResult = sanitizeResult(result.text(), stripped);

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

        summaries.save(summary);

        usageLog.setSummaryId(summary.getId());
        usageLogs.save(usageLog);

        return toResponse(summary, false, stripped);
    }

    private String sanitizeResult(
            String rawResult,
            List<String> sourceComments
    ) {
        try {
            JsonNode root = mapper.readTree(rawResult);

            if (root == null || !root.isObject()) {
                throw new IllegalArgumentException("AI result must be a JSON object");
            }

            String sentiment = root.path("overallSentiment").asText("mixed")
                    .toLowerCase(Locale.ROOT);

            if (!Set.of("positive", "mixed", "negative").contains(sentiment)) {
                sentiment = "mixed";
            }

            List<AiSummaryResponse.Finding> praises =
                    parseFindings(root.path("praises"), sourceComments);

            List<AiSummaryResponse.Finding> complaints =
                    parseFindings(root.path("complaints"), sourceComments);

            List<String> issues = parseTextList(root.path("recurringIssues"));
            List<String> suggestions = parseTextList(root.path("suggestions"));

            var safe = mapper.createObjectNode();
            safe.put("overallSentiment", sentiment);
            safe.set("praises", mapper.valueToTree(praises));
            safe.set("complaints", mapper.valueToTree(complaints));
            safe.set("recurringIssues", mapper.valueToTree(issues));
            safe.set("suggestions", mapper.valueToTree(suggestions));

            return mapper.writeValueAsString(safe);

        } catch (Exception ex) {
            log.error("Could not validate Gemini AI summary output", ex);

            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "AI returned an invalid summary. Please try again."
            );
        }
    }

    private List<AiSummaryResponse.Finding> parseFindings(
            JsonNode array,
            List<String> sourceComments
    ) {
        List<AiSummaryResponse.Finding> findings = new ArrayList<>();

        if (!array.isArray()) {
            return findings;
        }

        Set<String> sourceSet = new HashSet<>();
        sourceComments.forEach(comment ->
                sourceSet.add(normalizeQuote(comment))
        );

        array.forEach(node -> {
            if (!node.isObject()) {
                return;
            }

            String finding = node.path("finding").asText("").trim();

            if (finding.isBlank()) {
                return;
            }

            int count = node.path("mentionCount").asInt(0);
            count = Math.max(0, Math.min(count, sourceComments.size()));

            List<String> examples = new ArrayList<>();

            JsonNode examplesNode = node.path("examples");

            if (examplesNode.isArray()) {
                examplesNode.forEach(exampleNode -> {
                    if (examples.size() >= MAX_EXAMPLES_PER_FINDING
                            || !exampleNode.isTextual()) {
                        return;
                    }

                    String example = exampleNode.asText().trim();

                    if (example.isBlank()) {
                        return;
                    }

                    if (sourceSet.contains(normalizeQuote(example))
                            && examples.stream().noneMatch(existing ->
                            normalizeQuote(existing).equals(normalizeQuote(example)))) {
                        examples.add(example);
                    }
                });
            }

            findings.add(new AiSummaryResponse.Finding(
                    finding,
                    count,
                    examples
            ));
        });

        return findings;
    }

    private List<String> parseTextList(JsonNode array) {
        List<String> values = new ArrayList<>();

        if (!array.isArray()) {
            return values;
        }

        array.forEach(node -> {
            if (!node.isTextual()) {
                return;
            }

            String value = node.asText().trim();

            if (!value.isBlank()
                    && values.size() < 10
                    && !values.contains(value)) {
                values.add(value);
            }
        });

        return values;
    }

    private String normalizeQuote(String value) {
        return value == null
                ? ""
                : value.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private AiSummaryResponse toResponse(
            AiSummary summary,
            boolean cached,
            List<String> sourceComments
    ) {
        try {
            JsonNode root = mapper.readTree(summary.getResult());

            List<AiSummaryResponse.Finding> praises =
                    parseFindings(root.path("praises"), sourceComments);

            List<AiSummaryResponse.Finding> complaints =
                    parseFindings(root.path("complaints"), sourceComments);

            List<String> issues = parseTextList(root.path("recurringIssues"));
            List<String> suggestions = parseTextList(root.path("suggestions"));

            String sentiment = root.path("overallSentiment").asText("mixed")
                    .toLowerCase(Locale.ROOT);

            if (!Set.of("positive", "mixed", "negative").contains(sentiment)) {
                sentiment = "mixed";
            }

            return new AiSummaryResponse(
                    summary.getId(),
                    summary.getBranchId(),
                    summary.getDateFrom(),
                    summary.getDateTo(),
                    summary.getCommentCount(),
                    cached,
                    summary.getCreatedAt(),
                    sentiment,
                    praises,
                    complaints,
                    issues,
                    suggestions
            );

        } catch (Exception ex) {
            log.error(
                    "Failed to parse stored AI result for summary {}",
                    summary.getId(),
                    ex
            );

            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Could not parse AI summary result"
            );
        }
    }

    private static String hash(List<String> comments) {
        try {
            List<String> sorted = comments.stream()
                    .sorted()
                    .toList();

            MessageDigest digest = MessageDigest.getInstance("SHA-256");

            sorted.forEach(c ->
                    digest.update(c.getBytes(StandardCharsets.UTF_8))
            );

            return HexFormat.of().formatHex(digest.digest());

        } catch (Exception e) {
            throw new IllegalStateException(
                    "SHA-256 not available",
                    e
            );
        }
    }
}
