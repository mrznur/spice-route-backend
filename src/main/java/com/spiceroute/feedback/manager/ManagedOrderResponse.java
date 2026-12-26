package com.spiceroute.feedback.manager;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ManagedOrderResponse(
        UUID id,
        String orderNumber,
        String status,
        String tableLabel,
        Instant createdAt,
        String customerNote,
        List<Item> items,
        String billNumber,
        String billStatus,
        BigDecimal total,
        UUID sessionId,
        boolean sessionOpen,
        boolean preparationTimerEnabled,
        int preparationMinutes,
        Instant preparationStartedAt,
        Instant estimatedReadyAt
) {
    public record Item(String name, int quantity, BigDecimal unitPrice,
                       BigDecimal lineTotal, String specialInstructions) {}
}
