package com.spiceroute.feedback.manager;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
public record BranchBillHistoryResponse(UUID billId, String billNumber, String tableLabel, UUID sessionId,
 String billStatus, BigDecimal totalBdt, String currency, Instant generatedAt, Instant paidAt,
 String paymentMethod, String paymentStatus, String transactionId, Instant cashRecordedAt,
 UUID recordedByUserId, String recordedByName) {}
