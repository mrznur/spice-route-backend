package com.spiceroute.feedback.manager;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CashSettlementResponse(
        UUID settlementId,
        UUID billId,
        String billNumber,
        BigDecimal amountBdt,
        String currency,
        UUID recordedByUserId,
        Instant recordedAt,
        String billStatus,
        Instant paidAt
) {}
