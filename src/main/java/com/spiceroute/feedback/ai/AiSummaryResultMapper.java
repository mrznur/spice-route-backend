package com.spiceroute.feedback.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.AiSummary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Component
public class AiSummaryResultMapper {
    private static final Logger log = LoggerFactory.getLogger(AiSummaryResultMapper.class);
    private static final int MAX_EXAMPLES_PER_FINDING = 3;
    private static final int MAX_FINDINGS_PER_SECTION = 10;
    private static final int MAX_TEXT_ITEMS = 10;
    private final ObjectMapper mapper = new ObjectMapper();

/**
     * Validates model output and persists only the supported schema.
     */
    public String sanitizeResult(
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
                    mapper.valueToTree(parseFindings(root.path("praises"), sourceComments, true))
            );

            safe.set(
                    "complaints",
                    mapper.valueToTree(parseComplaints(root.path("complaints"), sourceComments, true))
            );

            safe.set(
                    "rootCauseAnalysis",
                    mapper.valueToTree(parseRootCauses(
                            root.path("rootCauseAnalysis")
                    ))
            );

            safe.set(
                    "categoryInsights",
                    mapper.valueToTree(parseCategoryInsights(root.path("categoryInsights"), sourceComments, true))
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
            List<String> sourceComments,
            boolean useSupportingIds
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
                    mentionCount(node, sourceComments.size(), useSupportingIds),
                    parseExamples(node.path("examples"), sourceSet)
            ));
        });

        return findings;
    }

    private List<AiSummaryResponse.ComplaintFinding> parseComplaints(
            JsonNode array,
            List<String> sourceComments,
            boolean useSupportingIds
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
                    mentionCount(node, sourceComments.size(), useSupportingIds),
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
            List<String> sourceComments,
            boolean useSupportingIds
    ) {
        return new AiSummaryResponse.CategoryInsights(
                parseFindings(node.path("foodAndMenu"), sourceComments, useSupportingIds),
                parseFindings(node.path("service"), sourceComments, useSupportingIds),
                parseFindings(node.path("pricingAndValue"), sourceComments, useSupportingIds),
                parseFindings(node.path("ambienceAndCleanliness"), sourceComments, useSupportingIds)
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

    private int mentionCount(
            JsonNode node,
            int sourceCommentCount,
            boolean useSupportingIds
    ) {
        if (!useSupportingIds) {
            int count = node.path("mentionCount").asInt(0);
            return Math.max(0, Math.min(count, sourceCommentCount));
        }

        JsonNode ids = node.path("supportingCommentIds");
        if (!ids.isArray()) {
            return 0;
        }

        Set<Integer> validIds = new HashSet<>();
        ids.forEach(value -> {
            if (!value.isTextual()) {
                return;
            }

            String id = value.asText().trim();
            if (!id.matches("C[1-9][0-9]*")) {
                return;
            }

            try {
                int index = Integer.parseInt(id.substring(1));
                if (index <= sourceCommentCount) {
                    validIds.add(index);
                }
            } catch (NumberFormatException ignored) {
                // Ignore malformed IDs supplied by the model.
            }
        });

        return validIds.size();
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
    public AiSummaryResponse toResponse(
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
                    parseFindings(root.path("praises"), sourceComments, false),
                    parseComplaints(root.path("complaints"), sourceComments, false),
                    parseTextList(root.path("recurringIssues")),
                    parseTextList(root.path("suggestions")),

                    safeText(root.path("executiveOverview").asText("")),

                    parseSentiment(root.path("sentimentAnalysis")),

                    parseRootCauses(root.path("rootCauseAnalysis")),

                    parseCategoryInsights(root.path("categoryInsights"), sourceComments, false),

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
}
