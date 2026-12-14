
package com.spiceroute.feedback.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.spiceroute.feedback.branch.BranchService;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.AiSummary;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.Feedback;
import com.spiceroute.feedback.repository.AiSummaryRepository;
import com.spiceroute.feedback.repository.BranchRepository;
import com.spiceroute.feedback.repository.FeedbackSpecs;
import com.spiceroute.feedback.repository.FeedbackRepository;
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
    private static final int MAX_FINDINGS_PER_SECTION = 10;
    private static final int MAX_TEXT_ITEMS = 10;

    /*
     * Increment this whenever the report schema or prompt changes
     * in a way that should invalidate previously generated reports.
     */
    private static final String REPORT_VERSION = "restaurant-report-v3";

    private final FeedbackRepository feedbacks;
    private final AiSummaryRepository summaries;
    private final BranchService branchService;
    private final BranchRepository branches;
    private final AiProvider aiProvider;
    private final AiSummaryTransactionService transactionService;
    private final SubscriptionLimitService subscriptionLimits;
    private final ZoneId zone;

    private final ObjectMapper mapper = new ObjectMapper();

    public AiSummaryService(
            FeedbackRepository feedbacks,
            AiSummaryRepository summaries,
            BranchService branchService,
            BranchRepository branches,
            AiProvider aiProvider,
            AiSummaryTransactionService transactionService,
            SubscriptionLimitService subscriptionLimits,
            @Value("${app.timezone:Asia/Dhaka}") String timezone
    ) {
        this.feedbacks = feedbacks;
        this.summaries = summaries;
        this.branchService = branchService;
        this.branches = branches;
        this.aiProvider = aiProvider;
        this.transactionService = transactionService;
        this.subscriptionLimits = subscriptionLimits;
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

        return toResponse(cached.get(), true, stripped);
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

            return toResponse(
                    reservation.cachedSummary(),
                    true,
                    stripped
            );
        }

        UUID reservationId = reservation.reservationId();

        try {
            String prompt = AiPromptBuilder.build(stripped);

            AiGenerationResult result = aiProvider.generate(prompt);

            String safeResult = sanitizeResult(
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

            return toResponse(savedSummary, false, stripped);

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

    /**
     * Validates model output and persists only the supported schema.
     */
    private String sanitizeResult(
            String rawResult,
            List<String> sourceComments
    ) {
        try {
            JsonNode root = mapper.readTree(rawResult);

            if (root == null || !root.isObject()) {
                throw new IllegalArgumentException(
                        "AI result must be a JSON object"
                );
            }

            String sentiment = normalizeEnum(
                    root.path("overallSentiment").asText("mixed"),
                    Set.of("positive", "mixed", "negative"),
                    "mixed"
            );

            var safe = mapper.createObjectNode();

            safe.put("overallSentiment", sentiment);
            safe.put(
                    "executiveOverview",
                    safeText(root.path("executiveOverview").asText(""))
            );

            safe.set(
                    "sentimentAnalysis",
                    mapper.valueToTree(parseSentiment(root.path("sentimentAnalysis")))
            );

            safe.set(
                    "praises",
                    mapper.valueToTree(parseFindings(
                            root.path("praises"),
                            sourceComments
                    ))
            );

            safe.set(
                    "complaints",
                    mapper.valueToTree(parseComplaints(
                            root.path("complaints"),
                            sourceComments
                    ))
            );

            safe.set(
                    "rootCauseAnalysis",
                    mapper.valueToTree(parseRootCauses(
                            root.path("rootCauseAnalysis")
                    ))
            );

            safe.set(
                    "categoryInsights",
                    mapper.valueToTree(parseCategoryInsights(
                            root.path("categoryInsights"),
                            sourceComments
                    ))
            );

            safe.set(
                    "actionPlan",
                    mapper.valueToTree(parseActionPlan(
                            root.path("actionPlan")
                    ))
            );

            safe.set(
                    "businessOpportunities",
                    mapper.valueToTree(parseBusinessOpportunities(
                            root.path("businessOpportunities")
                    ))
            );

            safe.set(
                    "recurringIssues",
                    mapper.valueToTree(parseTextList(
                            root.path("recurringIssues")
                    ))
            );

            safe.set(
                    "suggestions",
                    mapper.valueToTree(parseTextList(
                            root.path("suggestions")
                    ))
            );

            safe.set(
                    "dataLimitations",
                    mapper.valueToTree(parseTextList(
                            root.path("dataLimitations")
                    ))
            );

            return mapper.writeValueAsString(safe);

        } catch (Exception ex) {
            log.error("Could not validate AI summary output", ex);

            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "AI returned an invalid summary. Please try again."
            );
        }
    }

    private AiSummaryResponse.SentimentAnalysis parseSentiment(
            JsonNode node
    ) {
        return new AiSummaryResponse.SentimentAnalysis(
                parseTextList(node.path("positive")),
                parseTextList(node.path("neutral")),
                parseTextList(node.path("negative"))
        );
    }

    private List<AiSummaryResponse.Finding> parseFindings(
            JsonNode array,
            List<String> sourceComments
    ) {
        List<AiSummaryResponse.Finding> findings = new ArrayList<>();

        if (!array.isArray()) {
            return findings;
        }

        Set<String> sourceSet = buildSourceSet(sourceComments);

        array.forEach(node -> {
            if (!node.isObject()
                    || findings.size() >= MAX_FINDINGS_PER_SECTION) {
                return;
            }

            String finding = safeText(node.path("finding").asText(""));

            if (finding.isBlank()) {
                return;
            }

            findings.add(new AiSummaryResponse.Finding(
                    finding,
                    safeMentionCount(node, sourceComments.size()),
                    parseExamples(node.path("examples"), sourceSet)
            ));
        });

        return findings;
    }

    private List<AiSummaryResponse.ComplaintFinding> parseComplaints(
            JsonNode array,
            List<String> sourceComments
    ) {
        List<AiSummaryResponse.ComplaintFinding> findings =
                new ArrayList<>();

        if (!array.isArray()) {
            return findings;
        }

        Set<String> sourceSet = buildSourceSet(sourceComments);

        array.forEach(node -> {
            if (!node.isObject()
                    || findings.size() >= MAX_FINDINGS_PER_SECTION) {
                return;
            }

            String finding = safeText(node.path("finding").asText(""));

            if (finding.isBlank()) {
                return;
            }

            String severity = normalizeEnum(
                    node.path("severity").asText("medium"),
                    Set.of("low", "medium", "high"),
                    "medium"
            );

            findings.add(new AiSummaryResponse.ComplaintFinding(
                    finding,
                    safeMentionCount(node, sourceComments.size()),
                    parseExamples(node.path("examples"), sourceSet),
                    severity
            ));
        });

        return findings;
    }

    private List<AiSummaryResponse.RootCause> parseRootCauses(
            JsonNode array
    ) {
        List<AiSummaryResponse.RootCause> values = new ArrayList<>();

        if (!array.isArray()) {
            return values;
        }

        array.forEach(node -> {
            if (!node.isObject()
                    || values.size() >= MAX_FINDINGS_PER_SECTION) {
                return;
            }

            String issue = safeText(node.path("issue").asText(""));
            String evidence = safeText(node.path("evidence").asText(""));
            String cause = safeText(node.path("possibleCause").asText(""));

            if (issue.isBlank() || evidence.isBlank()) {
                return;
            }

            values.add(new AiSummaryResponse.RootCause(
                    issue,
                    evidence,
                    cause,
                    normalizeEnum(
                            node.path("confidence").asText("low"),
                            Set.of("low", "medium", "high"),
                            "low"
                    )
            ));
        });

        return values;
    }

    private AiSummaryResponse.CategoryInsights parseCategoryInsights(
            JsonNode node,
            List<String> sourceComments
    ) {
        return new AiSummaryResponse.CategoryInsights(
                parseFindings(node.path("foodAndMenu"), sourceComments),
                parseFindings(node.path("service"), sourceComments),
                parseFindings(node.path("pricingAndValue"), sourceComments),
                parseFindings(
                        node.path("ambienceAndCleanliness"),
                        sourceComments
                )
        );
    }

    private List<AiSummaryResponse.ActionPlanItem> parseActionPlan(
            JsonNode array
    ) {
        List<AiSummaryResponse.ActionPlanItem> values = new ArrayList<>();

        if (!array.isArray()) {
            return values;
        }

        array.forEach(node -> {
            if (!node.isObject()
                    || values.size() >= MAX_FINDINGS_PER_SECTION) {
                return;
            }

            String title = safeText(node.path("title").asText(""));
            String action = safeText(
                    node.path("recommendedAction").asText("")
            );

            if (title.isBlank() || action.isBlank()) {
                return;
            }

            values.add(new AiSummaryResponse.ActionPlanItem(
                    title,
                    safeText(node.path("problem").asText("")),
                    safeText(node.path("evidence").asText("")),
                    action,
                    normalizeEnum(
                            node.path("priority").asText("medium"),
                            Set.of("critical", "high", "medium", "low"),
                            "medium"
                    ),
                    safeText(node.path("expectedOutcome").asText("")),
                    normalizeEnum(
                            node.path("confidence").asText("low"),
                            Set.of("low", "medium", "high"),
                            "low"
                    )
            ));
        });

        return values;
    }

    private List<AiSummaryResponse.BusinessOpportunity>
    parseBusinessOpportunities(JsonNode array) {
        List<AiSummaryResponse.BusinessOpportunity> values =
                new ArrayList<>();

        if (!array.isArray()) {
            return values;
        }

        array.forEach(node -> {
            if (!node.isObject()
                    || values.size() >= MAX_FINDINGS_PER_SECTION) {
                return;
            }

            String opportunity = safeText(
                    node.path("opportunity").asText("")
            );

            if (opportunity.isBlank()) {
                return;
            }

            values.add(new AiSummaryResponse.BusinessOpportunity(
                    opportunity,
                    safeText(node.path("reason").asText("")),
                    safeText(node.path("suggestedAction").asText(""))
            ));
        });

        return values;
    }

    private List<String> parseTextList(JsonNode array) {
        List<String> values = new ArrayList<>();

        if (!array.isArray()) {
            return values;
        }

        array.forEach(node -> {
            if (!node.isTextual() || values.size() >= MAX_TEXT_ITEMS) {
                return;
            }

            String value = safeText(node.asText());

            if (!value.isBlank() && !values.contains(value)) {
                values.add(value);
            }
        });

        return values;
    }

    private List<String> parseExamples(
            JsonNode examplesNode,
            Set<String> sourceSet
    ) {
        List<String> examples = new ArrayList<>();

        if (!examplesNode.isArray()) {
            return examples;
        }

        examplesNode.forEach(exampleNode -> {
            if (examples.size() >= MAX_EXAMPLES_PER_FINDING
                    || !exampleNode.isTextual()) {
                return;
            }

            String example = exampleNode.asText().trim();

            if (example.isBlank()
                    || !sourceSet.contains(normalizeQuote(example))) {
                return;
            }

            if (examples.stream().noneMatch(existing ->
                    normalizeQuote(existing).equals(normalizeQuote(example)))) {
                examples.add(example);
            }
        });

        return examples;
    }

    private Set<String> buildSourceSet(List<String> sourceComments) {
        Set<String> sourceSet = new HashSet<>();

        sourceComments.forEach(comment ->
                sourceSet.add(normalizeQuote(comment))
        );

        return sourceSet;
    }

    private int safeMentionCount(
            JsonNode node,
            int sourceCommentCount
    ) {
        int count = node.path("mentionCount").asInt(0);

        return Math.max(
                0,
                Math.min(count, sourceCommentCount)
        );
    }

    private String safeText(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }

        return PiiStripper.strip(value).trim();
    }

    private String normalizeEnum(
            String value,
            Set<String> allowed,
            String fallback
    ) {
        String normalized = value == null
                ? ""
                : value.trim().toLowerCase(Locale.ROOT);

        return allowed.contains(normalized)
                ? normalized
                : fallback;
    }

    private String normalizeQuote(String value) {
        return value == null
                ? ""
                : value.trim()
                        .replaceAll("\\s+", " ")
                        .toLowerCase(Locale.ROOT);
    }

    /**
     * Reads both new reports and older cached report JSON.
     * Missing fields in older reports receive safe empty defaults.
     */
    private AiSummaryResponse toResponse(
            AiSummary summary,
            boolean cached,
            List<String> sourceComments
    ) {
        try {
            JsonNode root = mapper.readTree(summary.getResult());

            if (root == null || !root.isObject()) {
                throw new IllegalArgumentException(
                        "Stored AI report is not a JSON object"
                );
            }

            String sentiment = normalizeEnum(
                    root.path("overallSentiment").asText("mixed"),
                    Set.of("positive", "mixed", "negative"),
                    "mixed"
            );

            return new AiSummaryResponse(
                    summary.getId(),
                    summary.getBranchId(),
                    summary.getDateFrom(),
                    summary.getDateTo(),
                    summary.getCommentCount(),
                    cached,
                    summary.getCreatedAt(),

                    sentiment,
                    parseFindings(root.path("praises"), sourceComments),
                    parseComplaints(root.path("complaints"), sourceComments),
                    parseTextList(root.path("recurringIssues")),
                    parseTextList(root.path("suggestions")),

                    safeText(root.path("executiveOverview").asText("")),

                    parseSentiment(root.path("sentimentAnalysis")),

                    parseRootCauses(root.path("rootCauseAnalysis")),

                    parseCategoryInsights(
                            root.path("categoryInsights"),
                            sourceComments
                    ),

                    parseActionPlan(root.path("actionPlan")),

                    parseBusinessOpportunities(
                            root.path("businessOpportunities")
                    ),

                    parseTextList(root.path("dataLimitations"))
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
