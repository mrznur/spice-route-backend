package com.spiceroute.feedback.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name="order_payments")
public class OrderPayment {
    @Id private UUID id;
    @Column(name="bill_id", nullable=false, updatable=false) private UUID billId;
    @Column(name="merchant_transaction_id", nullable=false, unique=true, length=64) private String merchantTransactionId;
    @Column(name="idempotency_key", nullable=false, length=100) private String idempotencyKey;
    @Column(name="amount_bdt", nullable=false, precision=12, scale=2) private BigDecimal amountBdt;
    @Column(nullable=false, length=3) private String currency="BDT";
    @Enumerated(EnumType.STRING) @Column(nullable=false, length=20) private OrderPaymentStatus status=OrderPaymentStatus.PENDING;
    @Column(name="gateway_page_url", length=1000) private String gatewayPageUrl;
    @Column(name="qr_token", nullable=false, length=128) private String qrToken;
    @Column(name="customer_name", nullable=false, length=150) private String customerName;
    @Column(name="customer_email", nullable=false, length=254) private String customerEmail;
    @Column(name="customer_phone", nullable=false, length=30) private String customerPhone;
    @Column(name="customer_address", nullable=false, length=255) private String customerAddress;
    @Column(name="customer_city", nullable=false, length=100) private String customerCity;
    @Column(name="customer_postal_code", nullable=false, length=20) private String customerPostalCode;
    @Column(name="sslcommerz_validation_id", unique=true, length=100) private String sslcommerzValidationId;
    @Column(name="sslcommerz_transaction_id", length=100) private String sslcommerzTransactionId;
    @Column(name="sslcommerz_gateway_status", length=40) private String sslcommerzGatewayStatus;
    @Column(name="sslcommerz_risk_level", length=10) private String sslcommerzRiskLevel;
    @Column(name="created_at", nullable=false, updatable=false) private Instant createdAt;
    @Column(name="verified_at") private Instant verifiedAt;
    @PrePersist void create(){if(createdAt==null)createdAt=Instant.now();}
    public UUID getId(){return id;} public void setId(UUID v){id=v;}
    public UUID getBillId(){return billId;} public void setBillId(UUID v){billId=v;}
    public String getMerchantTransactionId(){return merchantTransactionId;} public void setMerchantTransactionId(String v){merchantTransactionId=v;}
    public String getIdempotencyKey(){return idempotencyKey;} public void setIdempotencyKey(String v){idempotencyKey=v;}
    public BigDecimal getAmountBdt(){return amountBdt;} public void setAmountBdt(BigDecimal v){amountBdt=v;}
    public OrderPaymentStatus getStatus(){return status;} public void setStatus(OrderPaymentStatus v){status=v;}
    public String getGatewayPageUrl(){return gatewayPageUrl;} public void setGatewayPageUrl(String v){gatewayPageUrl=v;}
    public String getQrToken(){return qrToken;} public void setQrToken(String v){qrToken=v;}
    public String getCustomerName(){return customerName;} public void setCustomerName(String v){customerName=v;}
    public String getCustomerEmail(){return customerEmail;} public void setCustomerEmail(String v){customerEmail=v;}
    public String getCustomerPhone(){return customerPhone;} public void setCustomerPhone(String v){customerPhone=v;}
    public String getCustomerAddress(){return customerAddress;} public void setCustomerAddress(String v){customerAddress=v;}
    public String getCustomerCity(){return customerCity;} public void setCustomerCity(String v){customerCity=v;}
    public String getCustomerPostalCode(){return customerPostalCode;} public void setCustomerPostalCode(String v){customerPostalCode=v;}
    public String getSslcommerzValidationId(){return sslcommerzValidationId;} public void setSslcommerzValidationId(String v){sslcommerzValidationId=v;}
    public String getSslcommerzTransactionId(){return sslcommerzTransactionId;} public void setSslcommerzTransactionId(String v){sslcommerzTransactionId=v;}
    public String getSslcommerzGatewayStatus(){return sslcommerzGatewayStatus;} public void setSslcommerzGatewayStatus(String v){sslcommerzGatewayStatus=v;}
    public String getSslcommerzRiskLevel(){return sslcommerzRiskLevel;} public void setSslcommerzRiskLevel(String v){sslcommerzRiskLevel=v;}
    public Instant getCreatedAt(){return createdAt;} public Instant getVerifiedAt(){return verifiedAt;} public void setVerifiedAt(Instant v){verifiedAt=v;}
}
