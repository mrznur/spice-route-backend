package com.spiceroute.feedback.feedback;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record SubmitFeedbackRequest(
        @NotBlank @Size(max = 64) String qrToken,

        @NotNull(message = "Rating is required")
        @Min(value = 1, message = "Rating must be between 1 and 5")
        @Max(value = 5, message = "Rating must be between 1 and 5")
        Integer rating,

        @Size(max = 1000, message = "Comment must be at most 1000 characters")
        String comment,

        @Size(max = 150)
        String customerName,

        @Pattern(regexp = "^$|^[0-9+()\\- ]{6,30}$", message = "Invalid phone number")
        String customerPhone,

        @Size(max = 10)
        String language,

        Boolean anonymous,

        @Min(value = 1, message = "Food rating must be between 1 and 5")
        @Max(value = 5, message = "Food rating must be between 1 and 5")
        Short foodRating,

        @Size(max = 1000, message = "Food comment must be at most 1000 characters")
        String foodComment,

        @Min(value = 1, message = "Service rating must be between 1 and 5")
        @Max(value = 5, message = "Service rating must be between 1 and 5")
        Short serviceRating,

        @Size(max = 1000, message = "Service comment must be at most 1000 characters")
        String serviceComment,

        @Min(value = 1, message = "Ambience rating must be between 1 and 5")
        @Max(value = 5, message = "Ambience rating must be between 1 and 5")
        Short ambienceRating,

        @Size(max = 1000, message = "Ambience comment must be at most 1000 characters")
        String ambienceComment
) {
    /**
     * Backward-compatible constructor for existing callers.
     */
    public SubmitFeedbackRequest(
            String qrToken,
            Integer rating,
            String comment,
            String customerName,
            String customerPhone,
            String language,
            Boolean anonymous
    ) {
        this(
                qrToken, rating, comment, customerName, customerPhone,
                language, anonymous,
                null, null, null, null, null, null
        );
    }
}