package com.spiceroute.feedback.feedback;

import com.spiceroute.feedback.domain.Feedback;

import java.time.Instant;
import java.util.UUID;

public record FeedbackResponse(
        UUID id,
        UUID branchId,
        UUID tableId,
        String tableLabel,
        short rating,
        String comment,
        String customerName,
        String customerPhone,
        boolean anonymous,
        String language,
        Instant createdAt,
        Short foodRating,
        String foodComment,
        Short serviceRating,
        String serviceComment,
        Short ambienceRating,
        String ambienceComment
) {
    /**
     * Backward-compatible constructor for existing callers.
     */
    public FeedbackResponse(
            UUID id,
            UUID branchId,
            UUID tableId,
            String tableLabel,
            short rating,
            String comment,
            String customerName,
            String customerPhone,
            boolean anonymous,
            String language,
            Instant createdAt
    ) {
        this(
                id, branchId, tableId, tableLabel, rating, comment,
                customerName, customerPhone, anonymous, language, createdAt,
                null, null, null, null, null, null
        );
    }

    /**
     * Public submission response.
     * Never expose table labels or customer contact details here.
     */
    public static FeedbackResponse from(Feedback feedback) {
        return new FeedbackResponse(
                feedback.getId(),
                feedback.getBranchId(),
                feedback.getTableId(),
                null,
                feedback.getRating(),
                feedback.getComment(),
                null,
                null,
                feedback.isAnonymous(),
                feedback.getLanguage(),
                feedback.getCreatedAt(),
                feedback.getFoodRating(),
                feedback.getFoodComment(),
                feedback.getServiceRating(),
                feedback.getServiceComment(),
                feedback.getAmbienceRating(),
                feedback.getAmbienceComment()
        );
    }

    /**
     * Authenticated dashboard response.
     * Customer details are only included for non-anonymous feedback.
     */
    public static FeedbackResponse forDashboard(
            Feedback feedback,
            String tableLabel
    ) {
        return new FeedbackResponse(
                feedback.getId(),
                feedback.getBranchId(),
                feedback.getTableId(),
                tableLabel,
                feedback.getRating(),
                feedback.getComment(),
                feedback.isAnonymous() ? null : feedback.getCustomerName(),
                feedback.isAnonymous() ? null : feedback.getCustomerPhone(),
                feedback.isAnonymous(),
                feedback.getLanguage(),
                feedback.getCreatedAt(),
                feedback.getFoodRating(),
                feedback.getFoodComment(),
                feedback.getServiceRating(),
                feedback.getServiceComment(),
                feedback.getAmbienceRating(),
                feedback.getAmbienceComment()
        );
    }
}