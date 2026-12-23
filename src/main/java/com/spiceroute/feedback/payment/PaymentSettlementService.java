package com.spiceroute.feedback.payment;

import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Payment;
import com.spiceroute.feedback.domain.PaymentStatus;
import com.spiceroute.feedback.domain.Subscription;
import com.spiceroute.feedback.domain.SubscriptionPlan;
import com.spiceroute.feedback.domain.SubscriptionStatus;
import com.spiceroute.feedback.subscription.SubscriptionPlanRepository;
import com.spiceroute.feedback.subscription.SubscriptionRepository;

/**
 * Contains the payment settlement and manual-review decisions.
 *
 * Transaction boundaries remain on PaymentWorkflowService entry points;
 * this helper participates in the caller's existing transaction.
 */
final class PaymentSettlementService {

    private static final String STARTER = "STARTER";
    private static final String GROWTH = "GROWTH";
    private static final ZoneId BILLING_ZONE = ZoneId.of("Asia/Dhaka");

    private final PaymentRepository payments;
    private final SubscriptionRepository subscriptions;
    private final SubscriptionPlanRepository plans;

    PaymentSettlementService(
            PaymentRepository payments,
            SubscriptionRepository subscriptions,
            SubscriptionPlanRepository plans
    ) {
        this.payments = payments;
        this.subscriptions = subscriptions;
        this.plans = plans;
    }

    String finalizeValidation(
                String transactionId,
                String validationId,
                SslCommerzValidationResponse validation
        ) {
            Payment payment = payments
                    .findByMerchantTransactionIdForUpdate(transactionId)
                    .orElse(null);
    
            if (payment == null) return "pending";
            if (payment.getStatus() == PaymentStatus.VALID) return "success";
            if (payment.getStatus() == PaymentStatus.REVIEW_REQUIRED) return "review";
            if (payment.getStatus() != PaymentStatus.PENDING) return "pending";
    
            if (validation == null
                    || !transactionId.equals(validation.transactionId())
                    || !validationId.equals(validation.validationId())
                    || !isValidGatewayStatus(validation.status())
                    || !"BDT".equalsIgnoreCase(validation.currency())
                    || !amountMatches(payment.getAmountBdt(), validation.amount())) {
                return "pending";
            }
    
            payment.setSslcommerzValidationId(validation.validationId());
            payment.setSslcommerzTransactionId(validation.transactionId());
            payment.setSslcommerzBankTransactionId(validation.bankTransactionId());
            payment.setSslcommerzGatewayStatus(validation.status());
            payment.setSslcommerzCardType(validation.cardType());
            payment.setSslcommerzCardBrand(validation.cardBrand());
            payment.setSslcommerzCardIssuer(validation.cardIssuer());
            payment.setSslcommerzCardIssuerCountry(validation.cardIssuerCountry());
            payment.setSslcommerzCardIssuerCountryCode(validation.cardIssuerCountryCode());
            payment.setSslcommerzRiskLevel(validation.riskLevel());
            payment.setSslcommerzRiskTitle(validation.riskTitle());
            payment.setVerifiedAt(Instant.now());
    
            if (!"0".equals(validation.riskLevel())) {
                payment.setStatus(PaymentStatus.REVIEW_REQUIRED);
                payments.save(payment);
                return "review";
            }
    
            Subscription subscription = subscriptions
                    .findByRestaurantIdForUpdate(payment.getRestaurantId())
                    .orElse(null);
    
            if (subscription == null
                    || !subscription.getId().equals(payment.getSubscriptionId())
                    || subscription.isGrandfathered()) {
                return requireReview(payment);
            }
    
            SubscriptionPlan growthPlan = plans.findById(payment.getPlanId())
                    .orElse(null);
    
            if (growthPlan == null || !GROWTH.equals(growthPlan.getCode())) {
                return requireReview(payment);
            }
    
            if (!isCheckoutSnapshotStillEligible(payment, subscription)) {
                return requireReview(payment);
            }
    
            Instant now = Instant.now();
            Instant periodEnd = now.atZone(BILLING_ZONE)
                    .plusMonths(1)
                    .toInstant();
    
            subscription.setPlanId(growthPlan.getId());
            subscription.setStatus(SubscriptionStatus.ACTIVE);
            subscription.setTrialEndsAt(null);
            // Preserve trialStartedAt to prevent trial reuse.
            subscription.setCurrentPeriodStart(now);
            subscription.setCurrentPeriodEnd(periodEnd);
            subscription.setCancelAtPeriodEnd(false);
            subscription.setCancelledAt(null);
    
            payment.setStatus(PaymentStatus.VALID);
            payment.setBillingPeriodStart(now);
            payment.setBillingPeriodEnd(periodEnd);
            payment.setActivatedAt(now);
    
            subscriptions.save(subscription);
            payments.save(payment);
    
            return "success";
        }

    Payment decideAdminReview(
                UUID paymentId,
                boolean approve,
                String reason,
                UUID reviewerId
        ) {
            if (!StringUtils.hasText(reason) || reason.trim().length() > 1000) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "A review reason between 1 and 1000 characters is required."
                );
            }
    
            if (reviewerId == null) {
                throw new ApiException(
                        HttpStatus.UNAUTHORIZED,
                        "The reviewing admin could not be identified."
                );
            }
    
            Payment payment = payments.findByIdForUpdate(paymentId)
                    .orElseThrow(() -> new ApiException(
                            HttpStatus.NOT_FOUND,
                            "Payment not found."
                    ));
    
            if (payment.getStatus() != PaymentStatus.REVIEW_REQUIRED) {
                throw new ApiException(
                        HttpStatus.CONFLICT,
                        "Only payments awaiting review can be resolved."
                );
            }
    
            Instant reviewedAt = Instant.now();
    
            if (approve) {
                boolean verifiedEvidencePresent =
                        payment.getVerifiedAt() != null
                        && StringUtils.hasText(payment.getSslcommerzValidationId())
                        && StringUtils.hasText(payment.getSslcommerzTransactionId())
                        && payment.getMerchantTransactionId().equals(
                                payment.getSslcommerzTransactionId())
                        && isValidGatewayStatus(payment.getSslcommerzGatewayStatus())
                        && "BDT".equalsIgnoreCase(payment.getCurrency())
                        && payment.getAmountBdt() > 0;
    
                if (!verifiedEvidencePresent) {
                    throw new ApiException(
                            HttpStatus.CONFLICT,
                            "Payment does not contain complete, valid gateway verification evidence."
                    );
                }
    
                Subscription subscription = subscriptions
                        .findByRestaurantIdForUpdate(payment.getRestaurantId())
                        .orElseThrow(() -> new ApiException(
                                HttpStatus.CONFLICT,
                                "The restaurant subscription no longer exists."
                        ));
    
                if (!subscription.getId().equals(payment.getSubscriptionId())
                        || subscription.isGrandfathered()) {
                    throw new ApiException(
                            HttpStatus.CONFLICT,
                            "The subscription no longer matches this payment."
                    );
                }
    
                SubscriptionPlan growthPlan = plans.findById(payment.getPlanId())
                        .orElse(null);
    
                if (growthPlan == null || !GROWTH.equals(growthPlan.getCode())) {
                    throw new ApiException(
                            HttpStatus.CONFLICT,
                            "The payment does not reference a valid Growth plan."
                    );
                }
    
                if (!isCheckoutSnapshotStillEligible(payment, subscription)) {
                    throw new ApiException(
                            HttpStatus.CONFLICT,
                            "The subscription changed after checkout. This payment cannot safely activate Growth."
                    );
                }
    
                Instant periodEnd = reviewedAt.atZone(BILLING_ZONE)
                        .plusMonths(1)
                        .toInstant();
    
                subscription.setPlanId(growthPlan.getId());
                subscription.setStatus(SubscriptionStatus.ACTIVE);
                subscription.setTrialEndsAt(null);
                // Preserve trialStartedAt to prevent trial reuse.
                subscription.setCurrentPeriodStart(reviewedAt);
                subscription.setCurrentPeriodEnd(periodEnd);
                subscription.setCancelAtPeriodEnd(false);
                subscription.setCancelledAt(null);
    
                payment.setStatus(PaymentStatus.VALID);
                payment.setBillingPeriodStart(reviewedAt);
                payment.setBillingPeriodEnd(periodEnd);
                payment.setActivatedAt(reviewedAt);
    
                subscriptions.save(subscription);
            } else {
                payment.setStatus(PaymentStatus.REVIEW_REJECTED);
            }
    
            payment.setReviewedByUserId(reviewerId);
            payment.setReviewedAt(reviewedAt);
            payment.setReviewReason(reason.trim());
    
            return payments.save(payment);
        }

    private boolean isCheckoutSnapshotStillEligible(
                Payment payment,
                Subscription subscription
        ) {
            Instant checkoutAt = payment.getCheckoutStartedAt();
    
            // Old or incomplete payment records must never auto-activate.
            if (checkoutAt == null
                    || payment.getCheckoutSubscriptionStatus() == null
                    || payment.getCheckoutPlanCode() == null) {
                return false;
            }
    
            String originalPlan = payment.getCheckoutPlanCode();
    
            if (STARTER.equals(originalPlan)
                    && "ACTIVE".equals(payment.getCheckoutSubscriptionStatus())) {
    
                if (STARTER.equals(getPlanCode(subscription))
                        && subscription.getStatus() == SubscriptionStatus.ACTIVE) {
    
                    Instant trialStarted = subscription.getTrialStartedAt();
    
                    // Historical trial usage must not block a paid Growth purchase.
                    // A trial started after checkout indicates a later subscription change.
                    return trialStarted == null || !trialStarted.isAfter(checkoutAt);
                }
    
                if (GROWTH.equals(getPlanCode(subscription))
                        && subscription.getStatus() == SubscriptionStatus.TRIALING) {
    
                    return subscription.getTrialStartedAt() != null
                            && !subscription.getTrialStartedAt().isBefore(checkoutAt);
                }
    
                return false;
            }
    
            if (GROWTH.equals(originalPlan)
                    && "TRIALING".equals(payment.getCheckoutSubscriptionStatus())) {
    
                boolean originalTrialStillActive =
                        GROWTH.equals(getPlanCode(subscription))
                        && subscription.getStatus() == SubscriptionStatus.TRIALING
                        && sameInstant(
                                payment.getCheckoutTrialStartedAt(),
                                subscription.getTrialStartedAt()
                        )
                        && sameInstant(
                                payment.getCheckoutTrialEndsAt(),
                                subscription.getTrialEndsAt()
                        );
    
                if (originalTrialStillActive) return true;
    
                boolean trialEndedOrCancelledAfterCheckout =
                        STARTER.equals(getPlanCode(subscription))
                        && subscription.getStatus() == SubscriptionStatus.ACTIVE
                        && sameInstant(
                                payment.getCheckoutTrialStartedAt(),
                                subscription.getTrialStartedAt()
                        )
                        && sameInstant(
                                payment.getCheckoutTrialEndsAt(),
                                subscription.getTrialEndsAt()
                        )
                        && subscription.getCancelledAt() != null
                        && !subscription.getCancelledAt().isBefore(checkoutAt);
    
                return trialEndedOrCancelledAfterCheckout;
            }
    
            return false;
        }

    private String getPlanCode(Subscription subscription) {
            return plans.findById(subscription.getPlanId())
                    .map(SubscriptionPlan::getCode)
                    .orElse(null);
        }

    private boolean sameInstant(Instant first, Instant second) {
            return first == null ? second == null : first.equals(second);
        }

    private String requireReview(Payment payment) {
            payment.setStatus(PaymentStatus.REVIEW_REQUIRED);
            payments.save(payment);
            return "review";
        }

    private boolean isValidGatewayStatus(String status) {
            return "VALID".equalsIgnoreCase(status)
                    || "VALIDATED".equalsIgnoreCase(status);
        }

    private boolean amountMatches(long expectedBdt, String actualAmount) {
            if (!StringUtils.hasText(actualAmount)) return false;
    
            try {
                return java.math.BigDecimal.valueOf(expectedBdt)
                        .compareTo(new java.math.BigDecimal(actualAmount)) == 0;
            } catch (NumberFormatException exception) {
                return false;
            }
        }
}
