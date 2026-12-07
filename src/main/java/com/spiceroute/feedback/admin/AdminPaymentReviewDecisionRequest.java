package com.spiceroute.feedback.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AdminPaymentReviewDecisionRequest(
        @NotBlank(message = "A review reason is required")
        @Size(max = 1000, message = "Review reason must not exceed 1000 characters")
        String reason
) {}
