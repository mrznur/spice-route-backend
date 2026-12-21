package com.spiceroute.feedback.ai;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record AiSummaryResponse(
        UUID summaryId,
        UUID branchId,
        LocalDate dateFrom,
        LocalDate dateTo,
        int commentCount,
        int analysedCommentCount,
        int excludedCommentCount,
        boolean cached,
        Instant generatedAt,

        // Existing fields — retained for compatibility.
        String overallSentiment,
        List<Finding> praises,
        List<ComplaintFinding> complaints,
        List<String> recurringIssues,
        List<String> suggestions,

        // Expanded report.
        String executiveOverview,
        SentimentAnalysis sentimentAnalysis,
        List<RootCause> rootCauseAnalysis,
        CategoryInsights categoryInsights,
        List<ActionPlanItem> actionPlan,
        List<BusinessOpportunity> businessOpportunities,
        List<String> dataLimitations,

        // Measured numerical evidence, separate from written feedback.
        RatingEvidenceSummary ratingEvidence
) {

    /**
     * Backward-compatible constructor for existing callers.
     */
    public AiSummaryResponse(
            UUID summaryId,
            UUID branchId,
            LocalDate dateFrom,
            LocalDate dateTo,
            int commentCount,
            boolean cached,
            Instant generatedAt,
            String overallSentiment,
            List<Finding> praises,
            List<ComplaintFinding> complaints,
            List<String> recurringIssues,
            List<String> suggestions,
            String executiveOverview,
            SentimentAnalysis sentimentAnalysis,
            List<RootCause> rootCauseAnalysis,
            CategoryInsights categoryInsights,
            List<ActionPlanItem> actionPlan,
            List<BusinessOpportunity> businessOpportunities,
            List<String> dataLimitations
    ) {
        this(
                summaryId,
                branchId,
                dateFrom,
                dateTo,
                commentCount,
                commentCount,
                0,
                cached,
                generatedAt,
                overallSentiment,
                praises,
                complaints,
                recurringIssues,
                suggestions,
                executiveOverview,
                sentimentAnalysis,
                rootCauseAnalysis,
                categoryInsights,
                actionPlan,
                businessOpportunities,
                dataLimitations,
                RatingEvidenceSummary.empty()
        );
    }

    public record RatingEvidenceSummary(
            RatingEvidence overall,
            RatingEvidence food,
            RatingEvidence service,
            RatingEvidence ambience
    ) {
        public static RatingEvidenceSummary empty() {
            return new RatingEvidenceSummary(
                    RatingEvidence.empty(),
                    RatingEvidence.empty(),
                    RatingEvidence.empty(),
                    RatingEvidence.empty()
            );
        }
    }

    public record RatingEvidence(
            Double averageRating,
            int ratingCount
    ) {
        public static RatingEvidence empty() {
            return new RatingEvidence(null, 0);
        }
    }

    public record Finding(
            String finding,
            int mentionCount,
            List<String> examples
    ) {}

    public record ComplaintFinding(
            String finding,
            int mentionCount,
            List<String> examples,
            String severity
    ) {}

    public record SentimentAnalysis(
            List<String> positive,
            List<String> neutral,
            List<String> negative
    ) {}

    public record RootCause(
            String issue,
            String evidence,
            String possibleCause,
            String confidence
    ) {}

    public record CategoryInsights(
            List<Finding> foodAndMenu,
            List<Finding> service,
            List<Finding> pricingAndValue,
            List<Finding> ambienceAndCleanliness
    ) {}

    public record ActionPlanItem(
            String title,
            String problem,
            String evidence,
            String recommendedAction,
            String priority,
            String expectedOutcome,
            String confidence
    ) {}

    public record BusinessOpportunity(
            String opportunity,
            String reason,
            String suggestedAction
    ) {}
}