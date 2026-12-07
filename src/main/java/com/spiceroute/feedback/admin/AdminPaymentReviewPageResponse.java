package com.spiceroute.feedback.admin;

import java.util.List;

public record AdminPaymentReviewPageResponse(
        List<AdminPaymentReviewResponse> items,
        long totalElements,
        int totalPages,
        int page,
        int size
) {}
