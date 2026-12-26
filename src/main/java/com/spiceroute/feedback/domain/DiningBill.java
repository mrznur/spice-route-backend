package com.spiceroute.feedback.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name="bills")
public class DiningBill {
    @Id private UUID id;
    @Column(name="order_id", nullable=false, updatable=false) private UUID orderId;\n    @Column(name="dining_session_id", nullable=false, updatable=false, unique=true) private UUID diningSessionId;
    @Column(name="bill_number", nullable=false, unique=true, length=32) private String billNumber;
    @Column(nullable=false, length=3) private String currency="BDT";
    @Column(name="subtotal_bdt", nullable=false, precision=12, scale=2) private BigDecimal subtotalBdt;
    @Column(name="total_bdt", nullable=false, precision=12, scale=2) private BigDecimal totalBdt;
    @Enumerated(EnumType.STRING) @Column(nullable=false, length=16) private BillStatus status=BillStatus.UNPAID;
    @Column(name="generated_at", nullable=false) private Instant generatedAt;
    @Column(name="paid_at") private Instant paidAt;
    @PrePersist void create(){if(generatedAt==null)generatedAt=Instant.now();}
    public UUID getId(){return id;} public void setId(UUID v){id=v;}
    public UUID getOrderId(){return orderId;} public void setOrderId(UUID v){orderId=v;}\n    public UUID getDiningSessionId(){return diningSessionId;} public void setDiningSessionId(UUID v){diningSessionId=v;}
    public String getBillNumber(){return billNumber;} public void setBillNumber(String v){billNumber=v;}
    public String getCurrency(){return currency;} public BigDecimal getSubtotalBdt(){return subtotalBdt;} public void setSubtotalBdt(BigDecimal v){subtotalBdt=v;}
    public BigDecimal getTotalBdt(){return totalBdt;} public void setTotalBdt(BigDecimal v){totalBdt=v;}
    public BillStatus getStatus(){return status;} public void setStatus(BillStatus v){status=v;}
    public Instant getGeneratedAt(){return generatedAt;} public Instant getPaidAt(){return paidAt;} public void setPaidAt(Instant v){paidAt=v;}
}
