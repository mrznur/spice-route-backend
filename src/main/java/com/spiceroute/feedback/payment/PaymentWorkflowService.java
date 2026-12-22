package com.spiceroute.feedback.payment;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Locale;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Payment;
import com.spiceroute.feedback.domain.PaymentStatus;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.Subscription;
import com.spiceroute.feedback.domain.SubscriptionPlan;
import com.spiceroute.feedback.domain.SubscriptionStatus;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.repository.PaymentRepository;
import com.spiceroute.feedback.repository.RestaurantRepository;
import com.spiceroute.feedback.repository.SubscriptionPlanRepository;
import com.spiceroute.feedback.repository.SubscriptionRepository;
import com.spiceroute.feedback.repository.UserRepository;
import com.spiceroute.feedback.security.AuthPrincipal;
import com.spiceroute.feedback.subscription.SubscriptionService;

@Service
public class PaymentWorkflowService {

    private static final String STARTER = "STARTER";
    private static final String GROWTH = "GROWTH";
    private static final ZoneId BILLING_ZONE = ZoneId.of("Asia/Dhaka");

    private final PaymentRepository payments;
    private final SubscriptionRepository subscriptions;
    private final SubscriptionPlanRepository plans;
    private final UserRepository users;
    private final RestaurantRepository restaurants;
    private final SubscriptionService subscriptionLifecycle;

    public PaymentWorkflowService(
            PaymentRepository payments,
            SubscriptionRepository subscriptions,
            SubscriptionPlanRepository plans,
            UserRepository users,
            RestaurantRepository restaurants,
            SubscriptionService subscriptionLifecycle
    ) {
        this.payments = payments;
        this.subscriptions = subscriptions;
        this.plans = plans;
        this.users = users;
        this.restaurants = restaurants;
        this.subscriptionLifecycle = subscriptionLifecycle;
    }

    @Transactional(readOnly = true)
    public void assertOwner(AuthPrincipal principal, UUID restaurantId) {
        verifyOwner(principal, restaurantId);
    }

    @Transactional(readOnly = true)
    public Payment findIdempotentPayment(UUID restaurantId, String key) {
        if (!StringUtils.hasText(key)) {
            return null;
        }

        return payments.findByRestaurantIdAndIdempotencyKey(restaurantId, key)
                .orElse(null);
    }

    @Transactional(readOnly = true)
    public Payment findPendingPayment(UUID restaurantId) {
        return payments.findFirstByRestaurantIdAndStatusOrderByCreatedAtDesc(
                restaurantId,
                PaymentStatus.PENDING
        ).orElse(null);
    }

    @Transactional(readOnly = true)
    public Payment findPaymentByTransactionId(String transactionId) {
        return payments.findByMerchantTransactionId(transactionId).orElse(null);
    }

    @Transactional
    public Payment findPaymentForRecovery(UUID paymentId, UUID restaurantId) {
        Payment payment = payments.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "Payment not found."
                ));

        if (!restaurantId.equals(payment.getRestaurantId())) {
            throw new ApiException(
                    HttpStatus.NOT_FOUND,
                    "Payment not found."
            );
        }

        return payment;
    }

    @Transactional(readOnly = true)
    public org.springframework.data.domain.Page<Payment> findPayments(
            UUID restaurantId,
            org.springframework.data.domain.Pageable pageable
    ) {
        return payments.findByRestaurantId(restaurantId, pageable);
    }

    @Transactional
    public Payment prepareGrowthCheckout(
            CheckoutRequest request,
            String idempotencyKey,
            AuthPrincipal principal,
            UUID restaurantId
    ) {
        verifyOwner(principal, restaurantId);

        if (!StringUtils.hasText(idempotencyKey)
                || idempotencyKey.length() > 100) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "A valid Idempotency-Key header is required."
            );
        }

        Payment previous = payments
                .findByRestaurantIdAndIdempotencyKey(restaurantId, idempotencyKey)
                .orElse(null);

        if (previous != null) {
            if (previous.getStatus() == PaymentStatus.PENDING
                    && StringUtils.hasText(previous.getGatewayPageUrl())) {
                return previous;
            }

            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "This idempotency key has already been used. Start a new checkout if another payment is intended."
            );
        }

        Subscription subscription = subscriptions
                .findByRestaurantIdForUpdate(restaurantId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "No subscription was found for this restaurant."
                ));

        previous = payments
                .findByRestaurantIdAndIdempotencyKey(restaurantId, idempotencyKey)
                .orElse(null);

        if (previous != null) {
            if (previous.getStatus() == PaymentStatus.PENDING
                    && StringUtils.hasText(previous.getGatewayPageUrl())) {
                return previous;
            }

            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "This idempotency key has already been used."
            );
        }

        Payment pendingPayment = payments
                .findFirstByRestaurantIdAndStatusOrderByCreatedAtDesc(
                        restaurantId,
                        PaymentStatus.PENDING
                )
                .orElse(null);

        if (pendingPayment != null) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "A payment is already pending. Reconcile that checkout before starting another."
            );
        }

        subscriptionLifecycle.reconcileForCheckout(subscription);

        if (subscription.isGrandfathered()) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "This restaurant already has a grandfathered subscription."
            );
        }

        SubscriptionPlan currentPlan = plans.findById(subscription.getPlanId())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "The current subscription plan could not be found."
                ));

        Instant now = Instant.now();

        boolean starterEligible =
                STARTER.equals(currentPlan.getCode())
                && subscription.getStatus() == SubscriptionStatus.ACTIVE;

        boolean trialEligible =
                GROWTH.equals(currentPlan.getCode())
                && subscription.getStatus() == SubscriptionStatus.TRIALING
                && subscription.getTrialEndsAt() != null
                && subscription.getTrialEndsAt().isAfter(now);

        if (!starterEligible && !trialEligible) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Only an active Starter subscription or an unexpired Growth trial can start this Growth checkout."
            );
        }

        SubscriptionPlan growthPlan = plans.findByCodeAndActiveTrue(GROWTH)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "The Growth plan is not configured."
                ));

        if (growthPlan.getMonthlyPriceBdt() <= 0) {
            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "The Growth plan price is invalid."
            );
        }

        User owner = users.findById(principal.userId())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.UNAUTHORIZED,
                        "The authenticated owner account could not be found."
                ));

        Restaurant restaurant = restaurants.findByOwnerId(owner.getId())
                .filter(found -> found.getId().equals(restaurantId))
                .orElseThrow(() -> new ApiException(
                        HttpStatus.FORBIDDEN,
                        "The restaurant ownership could not be verified."
                ));

        Payment payment = new Payment();
        payment.setRestaurantId(restaurant.getId());
        payment.setSubscriptionId(subscription.getId());
        payment.setPlanId(growthPlan.getId());
        payment.setInitiatedByUserId(owner.getId());
        payment.setMerchantTransactionId(generateTransactionId());
        payment.setIdempotencyKey(idempotencyKey);
        payment.setAmountBdt(growthPlan.getMonthlyPriceBdt());
        payment.setCurrency("BDT");
        payment.setStatus(PaymentStatus.PENDING);
        payment.setCustomerName(owner.getName());
        payment.setCustomerEmail(owner.getEmail());
        payment.setCustomerPhone(request.phone().trim());
        payment.setCustomerAddress(request.address().trim());
        payment.setCustomerCity(request.city().trim());
        payment.setCustomerPostalCode(request.postalCode().trim());
        payment.setCustomerCountry(request.country().trim());

        payment.setCheckoutSubscriptionStatus(subscription.getStatus().name());
        payment.setCheckoutPlanCode(currentPlan.getCode());
        payment.setCheckoutTrialStartedAt(subscription.getTrialStartedAt());
        payment.setCheckoutTrialEndsAt(subscription.getTrialEndsAt());
        payment.setCheckoutCancelledAt(subscription.getCancelledAt());
        payment.setCheckoutStartedAt(now);

        return payments.saveAndFlush(payment);
    }

    @Transactional
    public Payment saveGatewayPageUrl(String transactionId, String gatewayPageUrl) {
        Payment payment = payments
                .findByMerchantTransactionIdForUpdate(transactionId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "The payment record could not be found."
                ));

        if (payment.getStatus() == PaymentStatus.VALID
                || payment.getStatus() == PaymentStatus.REVIEW_REQUIRED) {
            return payment;
        }

        if (payment.getStatus() != PaymentStatus.PENDING) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "The payment is no longer pending."
            );
        }

        payment.setGatewayPageUrl(gatewayPageUrl);
        return payments.save(payment);
    }

    @Transactional
    public void markGatewayFailed(String transactionId, String gatewayStatus) {
        Payment payment = payments
                .findByMerchantTransactionIdForUpdate(transactionId)
                .orElse(null);

        if (payment == null || payment.getStatus() != PaymentStatus.PENDING) {
            return;
        }

        payment.setSslcommerzGatewayStatus(gatewayStatus);
        payment.setStatus(PaymentStatus.FAILED);
        payments.save(payment);
    }

    @Transactional
    public String finalizeValidation(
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


    /**
     * Resolves a gateway-verified payment that was held for manual review.
     * The payment and subscription are locked before any decision is applied.
     */
    @Transactional
    public Payment decideAdminReview(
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

    private void verifyOwner(AuthPrincipal principal, UUID restaurantId) {
        if (principal == null || principal.role() != Role.OWNER) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "Only the restaurant owner can initiate a subscription payment."
            );
        }

        User owner = users.findById(principal.userId())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.UNAUTHORIZED,
                        "The authenticated owner account could not be found."
                ));

        if (!owner.isActive()
                || owner.getRole() != Role.OWNER
                || !restaurantId.equals(owner.getRestaurantId())) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "The authenticated account is not authorized to bill this restaurant."
            );
        }

        restaurants.findByOwnerId(owner.getId())
                .filter(found -> found.getId().equals(restaurantId))
                .orElseThrow(() -> new ApiException(
                        HttpStatus.FORBIDDEN,
                        "The restaurant ownership could not be verified."
                ));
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

    private String generateTransactionId() {
        return "SP" + UUID.randomUUID()
                .toString()
                .replace("-", "")
                .substring(0, 28)
                .toUpperCase(Locale.ROOT);
    }
}
