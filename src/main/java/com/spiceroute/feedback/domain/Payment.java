package com.spiceroute.feedback.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payments")
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "restaurant_id", nullable = false, updatable = false)
    private UUID restaurantId;

    @Column(name = "subscription_id", nullable = false)
    private UUID subscriptionId;

    @Column(name = "plan_id", nullable = false)
    private UUID planId;

    @Column(name = "initiated_by_user_id", nullable = false, updatable = false)
    private UUID initiatedByUserId;

    @Column(name = "merchant_transaction_id", nullable = false, unique = true, length = 64)
    private String merchantTransactionId;

    @Column(name = "idempotency_key", nullable = false, length = 100)
    private String idempotencyKey;

    @Column(name = "gateway_page_url", length = 1000)
    private String gatewayPageUrl;

    @Column(name = "amount_bdt", nullable = false)
    private long amountBdt;

    @Column(nullable = false, length = 3)
    private String currency = "BDT";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus status = PaymentStatus.PENDING;

    @Column(name = "customer_name", nullable = false, length = 150)
    private String customerName;

    @Column(name = "customer_email", nullable = false, length = 254)
    private String customerEmail;

    @Column(name = "customer_phone", nullable = false, length = 30)
    private String customerPhone;

    @Column(name = "customer_address", nullable = false, length = 255)
    private String customerAddress;

    @Column(name = "customer_city", nullable = false, length = 100)
    private String customerCity;

    @Column(name = "customer_postal_code", nullable = false, length = 20)
    private String customerPostalCode;

    @Column(name = "customer_country", nullable = false, length = 100)
    private String customerCountry = "Bangladesh";

    @Column(name = "checkout_subscription_status", length = 20)
    private String checkoutSubscriptionStatus;

    @Column(name = "checkout_plan_code", length = 30)
    private String checkoutPlanCode;

    @Column(name = "checkout_trial_started_at")
    private Instant checkoutTrialStartedAt;

    @Column(name = "checkout_trial_ends_at")
    private Instant checkoutTrialEndsAt;

    @Column(name = "checkout_cancelled_at")
    private Instant checkoutCancelledAt;

    @Column(name = "checkout_started_at")
    private Instant checkoutStartedAt;

    @Column(name = "sslcommerz_validation_id", unique = true, length = 100)
    private String sslcommerzValidationId;

    @Column(name = "sslcommerz_transaction_id", length = 100)
    private String sslcommerzTransactionId;

    @Column(name = "sslcommerz_bank_transaction_id", length = 100)
    private String sslcommerzBankTransactionId;

    @Column(name = "sslcommerz_gateway_status", length = 40)
    private String sslcommerzGatewayStatus;

    @Column(name = "sslcommerz_card_type", length = 50)
    private String sslcommerzCardType;

    @Column(name = "sslcommerz_card_brand", length = 50)
    private String sslcommerzCardBrand;

    @Column(name = "sslcommerz_card_issuer", length = 150)
    private String sslcommerzCardIssuer;

    @Column(name = "sslcommerz_card_issuer_country", length = 100)
    private String sslcommerzCardIssuerCountry;

    @Column(name = "sslcommerz_card_issuer_country_code", length = 5)
    private String sslcommerzCardIssuerCountryCode;

    @Column(name = "sslcommerz_risk_level", length = 10)
    private String sslcommerzRiskLevel;

    @Column(name = "sslcommerz_risk_title", length = 255)
    private String sslcommerzRiskTitle;

    @Column(name = "reviewed_by_user_id")
    private UUID reviewedByUserId;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "review_reason", length = 1000)
    private String reviewReason;

    @Column(name = "billing_period_start")
    private Instant billingPeriodStart;

    @Column(name = "billing_period_end")
    private Instant billingPeriodEnd;

    @Column(name = "initiated_at", nullable = false, updatable = false)
    private Instant initiatedAt;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @Column(name = "activated_at")
    private Instant activatedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (initiatedAt == null) initiatedAt = now;
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getRestaurantId() { return restaurantId; }
    public void setRestaurantId(UUID v) { restaurantId = v; }
    public UUID getSubscriptionId() { return subscriptionId; }
    public void setSubscriptionId(UUID v) { subscriptionId = v; }
    public UUID getPlanId() { return planId; }
    public void setPlanId(UUID v) { planId = v; }
    public UUID getInitiatedByUserId() { return initiatedByUserId; }
    public void setInitiatedByUserId(UUID v) { initiatedByUserId = v; }
    public String getMerchantTransactionId() { return merchantTransactionId; }
    public void setMerchantTransactionId(String v) { merchantTransactionId = v; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String v) { idempotencyKey = v; }
    public String getGatewayPageUrl() { return gatewayPageUrl; }
    public void setGatewayPageUrl(String v) { gatewayPageUrl = v; }
    public long getAmountBdt() { return amountBdt; }
    public void setAmountBdt(long v) { amountBdt = v; }
    public String getCurrency() { return currency; }
    public void setCurrency(String v) { currency = v; }
    public PaymentStatus getStatus() { return status; }
    public void setStatus(PaymentStatus v) { status = v; }
    public String getCustomerName() { return customerName; }
    public void setCustomerName(String v) { customerName = v; }
    public String getCustomerEmail() { return customerEmail; }
    public void setCustomerEmail(String v) { customerEmail = v; }
    public String getCustomerPhone() { return customerPhone; }
    public void setCustomerPhone(String v) { customerPhone = v; }
    public String getCustomerAddress() { return customerAddress; }
    public void setCustomerAddress(String v) { customerAddress = v; }
    public String getCustomerCity() { return customerCity; }
    public void setCustomerCity(String v) { customerCity = v; }
    public String getCustomerPostalCode() { return customerPostalCode; }
    public void setCustomerPostalCode(String v) { customerPostalCode = v; }
    public String getCustomerCountry() { return customerCountry; }
    public void setCustomerCountry(String v) { customerCountry = v; }

    public String getCheckoutSubscriptionStatus() { return checkoutSubscriptionStatus; }
    public void setCheckoutSubscriptionStatus(String v) { checkoutSubscriptionStatus = v; }
    public String getCheckoutPlanCode() { return checkoutPlanCode; }
    public void setCheckoutPlanCode(String v) { checkoutPlanCode = v; }
    public Instant getCheckoutTrialStartedAt() { return checkoutTrialStartedAt; }
    public void setCheckoutTrialStartedAt(Instant v) { checkoutTrialStartedAt = v; }
    public Instant getCheckoutTrialEndsAt() { return checkoutTrialEndsAt; }
    public void setCheckoutTrialEndsAt(Instant v) { checkoutTrialEndsAt = v; }
    public Instant getCheckoutCancelledAt() { return checkoutCancelledAt; }
    public void setCheckoutCancelledAt(Instant v) { checkoutCancelledAt = v; }
    public Instant getCheckoutStartedAt() { return checkoutStartedAt; }
    public void setCheckoutStartedAt(Instant v) { checkoutStartedAt = v; }

    public String getSslcommerzValidationId() { return sslcommerzValidationId; }
    public void setSslcommerzValidationId(String v) { sslcommerzValidationId = v; }
    public String getSslcommerzTransactionId() { return sslcommerzTransactionId; }
    public void setSslcommerzTransactionId(String v) { sslcommerzTransactionId = v; }
    public String getSslcommerzBankTransactionId() { return sslcommerzBankTransactionId; }
    public void setSslcommerzBankTransactionId(String v) { sslcommerzBankTransactionId = v; }
    public String getSslcommerzGatewayStatus() { return sslcommerzGatewayStatus; }
    public void setSslcommerzGatewayStatus(String v) { sslcommerzGatewayStatus = v; }
    public String getSslcommerzCardType() { return sslcommerzCardType; }
    public void setSslcommerzCardType(String v) { sslcommerzCardType = v; }
    public String getSslcommerzCardBrand() { return sslcommerzCardBrand; }
    public void setSslcommerzCardBrand(String v) { sslcommerzCardBrand = v; }
    public String getSslcommerzCardIssuer() { return sslcommerzCardIssuer; }
    public void setSslcommerzCardIssuer(String v) { sslcommerzCardIssuer = v; }
    public String getSslcommerzCardIssuerCountry() { return sslcommerzCardIssuerCountry; }
    public void setSslcommerzCardIssuerCountry(String v) { sslcommerzCardIssuerCountry = v; }
    public String getSslcommerzCardIssuerCountryCode() { return sslcommerzCardIssuerCountryCode; }
    public void setSslcommerzCardIssuerCountryCode(String v) { sslcommerzCardIssuerCountryCode = v; }
    public String getSslcommerzRiskLevel() { return sslcommerzRiskLevel; }
    public void setSslcommerzRiskLevel(String v) { sslcommerzRiskLevel = v; }
    public String getSslcommerzRiskTitle() { return sslcommerzRiskTitle; }
    public void setSslcommerzRiskTitle(String v) { sslcommerzRiskTitle = v; }
    public UUID getReviewedByUserId() { return reviewedByUserId; }
    public void setReviewedByUserId(UUID v) { reviewedByUserId = v; }
    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant v) { reviewedAt = v; }
    public String getReviewReason() { return reviewReason; }
    public void setReviewReason(String v) { reviewReason = v; }

    public Instant getBillingPeriodStart() { return billingPeriodStart; }
    public void setBillingPeriodStart(Instant v) { billingPeriodStart = v; }
    public Instant getBillingPeriodEnd() { return billingPeriodEnd; }
    public void setBillingPeriodEnd(Instant v) { billingPeriodEnd = v; }
    public Instant getInitiatedAt() { return initiatedAt; }
    public Instant getVerifiedAt() { return verifiedAt; }
    public void setVerifiedAt(Instant v) { verifiedAt = v; }
    public Instant getActivatedAt() { return activatedAt; }
    public void setActivatedAt(Instant v) { activatedAt = v; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
