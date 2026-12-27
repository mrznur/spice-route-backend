package com.spiceroute.feedback.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "cash_bill_settlements")
public class CashBillSettlement {
    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @Column(name = "bill_id", nullable = false, updatable = false, unique = true)
    private UUID billId;

    @Column(name = "amount_bdt", nullable = false, precision = 12, scale = 2, updatable = false)
    private BigDecimal amountBdt;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency = "BDT";

    @Column(name = "recorded_by_user_id", nullable = false, updatable = false)
    private UUID recordedByUserId;

    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;

    @PrePersist
    void create() {
        if (recordedAt == null) recordedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getBillId() { return billId; }
    public void setBillId(UUID billId) { this.billId = billId; }
    public BigDecimal getAmountBdt() { return amountBdt; }
    public void setAmountBdt(BigDecimal amountBdt) { this.amountBdt = amountBdt; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public UUID getRecordedByUserId() { return recordedByUserId; }
    public void setRecordedByUserId(UUID recordedByUserId) { this.recordedByUserId = recordedByUserId; }
    public Instant getRecordedAt() { return recordedAt; }
}
