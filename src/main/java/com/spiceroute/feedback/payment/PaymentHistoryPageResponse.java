package com.spiceroute.feedback.payment;

import java.util.List;

public record PaymentHistoryPageResponse(
        List<PaymentHistoryItemResponse> content,
        long totalElements,
        int totalPages,
        int page,
        int size
) {}
