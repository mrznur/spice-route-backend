package com.spiceroute.feedback.dining;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
public interface BillHistoryProjection {
 UUID getBillId(); String getBillNumber(); String getTableLabel(); UUID getSessionId();
 String getBillStatus(); BigDecimal getTotalBdt(); String getCurrency(); Instant getGeneratedAt();
 Instant getPaidAt(); String getPaymentMethod(); String getGatewayPaymentStatus();
 String getTransactionId(); Instant getCashRecordedAt(); UUID getRecordedByUserId(); String getRecordedByName();
}
