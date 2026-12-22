package com.spiceroute.feedback.payment;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.*;
import com.spiceroute.feedback.payment.PaymentRepository;
import com.spiceroute.feedback.repository.RestaurantRepository;
import com.spiceroute.feedback.repository.SubscriptionPlanRepository;
import com.spiceroute.feedback.repository.SubscriptionRepository;
import com.spiceroute.feedback.repository.UserRepository;
import com.spiceroute.feedback.security.AuthPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PaymentWorkflowServiceTest {

    private PaymentRepository payments;
    private SubscriptionRepository subscriptions;
    private SubscriptionPlanRepository plans;
    private UserRepository users;
    private RestaurantRepository restaurants;
    private com.spiceroute.feedback.subscription.SubscriptionService subscriptionLifecycle;

    private PaymentWorkflowService workflow;

    private final UUID restaurantId = UUID.randomUUID();
    private final UUID subscriptionId = UUID.randomUUID();
    private final UUID starterPlanId = UUID.randomUUID();
    private final UUID growthPlanId = UUID.randomUUID();
    private final UUID ownerId = UUID.randomUUID();

    private Subscription subscription;
    private SubscriptionPlan starterPlan;
    private SubscriptionPlan growthPlan;
    private Payment payment;

    @BeforeEach
    void setUp() {
        payments = mock(PaymentRepository.class);
        subscriptions = mock(SubscriptionRepository.class);
        plans = mock(SubscriptionPlanRepository.class);
        users = mock(UserRepository.class);
        restaurants = mock(RestaurantRepository.class);
        subscriptionLifecycle = mock(com.spiceroute.feedback.subscription.SubscriptionService.class);

        workflow = new PaymentWorkflowService(
                payments,
                subscriptions,
                plans,
                users,
                restaurants,
                subscriptionLifecycle
        );

        starterPlan = plan(starterPlanId, "STARTER", 0);
        growthPlan = plan(growthPlanId, "GROWTH", 999);

        subscription = new Subscription();
        ReflectionTestUtils.setField(subscription, "id", subscriptionId);
        subscription.setRestaurantId(restaurantId);
        subscription.setPlanId(starterPlanId);
        subscription.setStatus(SubscriptionStatus.ACTIVE);
        subscription.setGrandfathered(false);

        payment = new Payment();
        payment.setRestaurantId(restaurantId);
        payment.setSubscriptionId(subscriptionId);
        payment.setPlanId(growthPlanId);
        payment.setInitiatedByUserId(ownerId);
        payment.setMerchantTransactionId("SP1234567890123456789012345678");
        payment.setIdempotencyKey("test-checkout-1");
        payment.setAmountBdt(999);
        payment.setCurrency("BDT");
        payment.setStatus(PaymentStatus.PENDING);
        payment.setCheckoutSubscriptionStatus("ACTIVE");
        payment.setCheckoutPlanCode("STARTER");
        payment.setCheckoutStartedAt(Instant.now().minusSeconds(60));
    }

    @Test
    void recoveryLookupDoesNotExposeAnotherRestaurantsPayment() {
        UUID paymentId = UUID.randomUUID();
        UUID anotherRestaurantId = UUID.randomUUID();
        Payment anotherRestaurantsPayment = new Payment();
        anotherRestaurantsPayment.setRestaurantId(anotherRestaurantId);

        when(payments.findByIdForUpdate(paymentId))
                .thenReturn(Optional.of(anotherRestaurantsPayment));

        ApiException exception = assertThrows(
                ApiException.class,
                () -> workflow.findPaymentForRecovery(paymentId, restaurantId)
        );

        assertEquals(org.springframework.http.HttpStatus.NOT_FOUND, exception.getStatus());
        verify(payments).findByIdForUpdate(paymentId);
    }

    @Test
    void validPaymentActivatesGrowthSubscription() {
        subscription.setTrialStartedAt(null);

        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(subscription));

        when(plans.findById(growthPlanId)).thenReturn(Optional.of(growthPlan));
        when(plans.findById(starterPlanId)).thenReturn(Optional.of(starterPlan));

        when(payments.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(subscriptions.save(any(Subscription.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                "VAL-123",
                validResponse("0")
        );

        assertEquals("success", result);
        assertEquals(PaymentStatus.VALID, payment.getStatus());

        assertEquals(growthPlanId, subscription.getPlanId());
        assertEquals(SubscriptionStatus.ACTIVE, subscription.getStatus());
        assertNull(subscription.getTrialEndsAt());
        assertNotNull(subscription.getCurrentPeriodStart());
        assertNotNull(subscription.getCurrentPeriodEnd());
        assertTrue(subscription.getCurrentPeriodEnd().isAfter(
                subscription.getCurrentPeriodStart()
        ));

        assertNotNull(payment.getVerifiedAt());
        assertNotNull(payment.getActivatedAt());
        assertEquals("VAL-123", payment.getSslcommerzValidationId());

        verify(subscriptions).save(subscription);
        verify(payments).save(payment);
    }

    @Test
    void successfulPaymentPreservesPreviousTrialHistory() {
        Instant trialStarted = Instant.now().minusSeconds(3600);
        subscription.setTrialStartedAt(trialStarted);

        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(subscription));

        when(plans.findById(growthPlanId)).thenReturn(Optional.of(growthPlan));
        when(plans.findById(starterPlanId)).thenReturn(Optional.of(starterPlan));
        when(plans.findById(starterPlanId)).thenReturn(Optional.of(starterPlan));

        when(payments.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(subscriptions.save(any(Subscription.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                "VAL-123",
                validResponse("0")
        );

        assertEquals("success", result);
        assertEquals(trialStarted, subscription.getTrialStartedAt());
    }

    @Test
    void duplicateSuccessfulCallbackDoesNotReactivateSubscription() {
        payment.setStatus(PaymentStatus.VALID);

        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                "VAL-123",
                validResponse("0")
        );

        assertEquals("success", result);
        verifyNoInteractions(subscriptions);
        verifyNoInteractions(plans);
        verify(payments, never()).save(any());
    }

    @Test
    void duplicateReviewCallbackDoesNotRepeatProcessing() {
        payment.setStatus(PaymentStatus.REVIEW_REQUIRED);

        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                "VAL-123",
                validResponse("1")
        );

        assertEquals("review", result);
        verifyNoInteractions(subscriptions);
        verifyNoInteractions(plans);
        verify(payments, never()).save(any());
    }

    @Test
    void mismatchedValidationDoesNotChangePaymentOrSubscription() {
        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        SslCommerzValidationResponse invalid = new SslCommerzValidationResponse(
                "VALID",
                "A-DIFFERENT-TRANSACTION",
                "VAL-123",
                "999.00",
                "BDT",
                "BANK-123",
                "VISA",
                "VISA",
                "BANK",
                "Bangladesh",
                "BD",
                "0",
                "Safe"
        );

        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                "VAL-123",
                invalid
        );

        assertEquals("pending", result);
        assertEquals(PaymentStatus.PENDING, payment.getStatus());
        verifyNoInteractions(subscriptions);
        verifyNoInteractions(plans);
        verify(payments, never()).save(any());
    }

    @Test
    void incorrectAmountDoesNotActivateSubscription() {
        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                "VAL-123",
                validation(
                        payment.getMerchantTransactionId(),
                        "VAL-123",
                        "VALID",
                        "1000.00",
                        "BDT",
                        "0"
                )
        );

        assertEquals("pending", result);
        assertEquals(PaymentStatus.PENDING, payment.getStatus());
        verifyNoInteractions(subscriptions);
        verifyNoInteractions(plans);
        verify(payments, never()).save(any());
    }

    @Test
    void nonZeroRiskRequiresManualReviewWithoutActivatingSubscription() {
        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        when(payments.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                "VAL-123",
                validResponse("1")
        );

        assertEquals("review", result);
        assertEquals(PaymentStatus.REVIEW_REQUIRED, payment.getStatus());
        assertNotNull(payment.getVerifiedAt());
        assertEquals("1", payment.getSslcommerzRiskLevel());

        verify(payments).save(payment);
        verifyNoInteractions(subscriptions);
        verifyNoInteractions(plans);
    }

    @Test
    void missingRiskLevelRequiresManualReview() {
        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        when(payments.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                "VAL-123",
                validResponse(null)
        );

        assertEquals("review", result);
        assertEquals(PaymentStatus.REVIEW_REQUIRED, payment.getStatus());
        verifyNoInteractions(subscriptions);
    }

    @Test
    void changedSubscriptionSnapshotRequiresManualReview() {
        subscription.setPlanId(growthPlanId);
        subscription.setStatus(SubscriptionStatus.TRIALING);
        subscription.setTrialStartedAt(Instant.now().minusSeconds(3600));

        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(subscription));

        when(plans.findById(growthPlanId)).thenReturn(Optional.of(growthPlan));

        when(payments.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                "VAL-123",
                validResponse("0")
        );

        assertEquals("review", result);
        assertEquals(PaymentStatus.REVIEW_REQUIRED, payment.getStatus());

        // The changed subscription must not be overwritten by payment activation.
        assertEquals(SubscriptionStatus.TRIALING, subscription.getStatus());
        assertEquals(growthPlanId, subscription.getPlanId());

        verify(subscriptions, never()).save(any());
    }

    @Test
    void missingSubscriptionRequiresManualReview() {
        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.empty());

        when(plans.findById(growthPlanId)).thenReturn(Optional.of(growthPlan));
        when(payments.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                "VAL-123",
                validResponse("0")
        );

        assertEquals("review", result);
        assertEquals(PaymentStatus.REVIEW_REQUIRED, payment.getStatus());
        verify(subscriptions, never()).save(any());
    }

    @Test
    void gatewayFailureOnlyChangesPendingPayment() {
        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        when(payments.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        workflow.markGatewayFailed(payment.getMerchantTransactionId(), "FAILED");

        assertEquals(PaymentStatus.FAILED, payment.getStatus());
        assertEquals("FAILED", payment.getSslcommerzGatewayStatus());
        verify(payments).save(payment);
    }

    @Test
    void gatewayFailureDoesNotOverwriteAlreadyValidPayment() {
        payment.setStatus(PaymentStatus.VALID);

        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        workflow.markGatewayFailed(payment.getMerchantTransactionId(), "FAILED");

        assertEquals(PaymentStatus.VALID, payment.getStatus());
        verify(payments, never()).save(any());
    }

    @Test
    void gatewayUrlCanBeSavedForPendingPayment() {
        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        when(payments.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Payment result = workflow.saveGatewayPageUrl(
                payment.getMerchantTransactionId(),
                "https://sandbox.sslcommerz.com/gw/example"
        );

        assertSame(payment, result);
        assertEquals(
                "https://sandbox.sslcommerz.com/gw/example",
                payment.getGatewayPageUrl()
        );
        verify(payments).save(payment);
    }

    @Test
    void gatewayUrlCallbackRaceDoesNotOverwriteAlreadyValidPayment() {
        payment.setStatus(PaymentStatus.VALID);

        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        Payment result = workflow.saveGatewayPageUrl(
                payment.getMerchantTransactionId(),
                "https://sandbox.sslcommerz.com/gw/example"
        );

        assertSame(payment, result);
        assertNull(payment.getGatewayPageUrl());
        verify(payments, never()).save(any());
    }

    @Test
    void nonOwnerCannotInitiatePayment() {
        AuthPrincipal manager = new AuthPrincipal(
                ownerId,
                "manager@example.com",
                Role.MANAGER,
                restaurantId
        );

        assertThrows(
                ApiException.class,
                () -> workflow.assertOwner(manager, restaurantId)
        );

        verifyNoInteractions(users);
        verifyNoInteractions(restaurants);
    }

    @Test
    void inactiveOwnerCannotInitiatePayment() {
        User owner = owner();
        owner.setActive(false);

        when(users.findById(ownerId)).thenReturn(Optional.of(owner));

        AuthPrincipal principal = ownerPrincipal();

        assertThrows(
                ApiException.class,
                () -> workflow.assertOwner(principal, restaurantId)
        );

        verifyNoInteractions(restaurants);
    }

    @Test
    void ownerCannotBillAnotherRestaurant() {
        User owner = owner();
        owner.setRestaurantId(UUID.randomUUID());

        when(users.findById(ownerId)).thenReturn(Optional.of(owner));

        assertThrows(
                ApiException.class,
                () -> workflow.assertOwner(ownerPrincipal(), restaurantId)
        );

        verifyNoInteractions(restaurants);
    }

    @Test
    void ownerMustActuallyOwnTheRestaurant() {
        User owner = owner();

        when(users.findById(ownerId)).thenReturn(Optional.of(owner));
        when(restaurants.findByOwnerId(ownerId)).thenReturn(Optional.empty());

        assertThrows(
                ApiException.class,
                () -> workflow.assertOwner(ownerPrincipal(), restaurantId)
        );
    }


    @Test
    void adminApprovalActivatesGrowthAndRecordsAudit() {
        Instant trialStarted = Instant.now().minusSeconds(3600);
        subscription.setTrialStartedAt(trialStarted);

        Payment reviewPayment = reviewRequiredPayment();
        UUID paymentId = reviewPayment.getId();

        when(payments.findByIdForUpdate(paymentId))
                .thenReturn(Optional.of(reviewPayment));
        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(subscription));
        when(plans.findById(growthPlanId))
                .thenReturn(Optional.of(growthPlan));
        when(plans.findById(starterPlanId))
                .thenReturn(Optional.of(starterPlan));
        when(payments.save(any(Payment.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(subscriptions.save(any(Subscription.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Payment result = workflow.decideAdminReview(
                paymentId,
                true,
                "Gateway risk reviewed and accepted.",
                ownerId
        );

        assertSame(reviewPayment, result);
        assertEquals(PaymentStatus.VALID, result.getStatus());
        assertEquals(ownerId, result.getReviewedByUserId());
        assertNotNull(result.getReviewedAt());
        assertEquals("Gateway risk reviewed and accepted.", result.getReviewReason());

        assertEquals(growthPlanId, subscription.getPlanId());
        assertEquals(SubscriptionStatus.ACTIVE, subscription.getStatus());
        assertNull(subscription.getTrialEndsAt());
        assertEquals(trialStarted, subscription.getTrialStartedAt());
        assertNotNull(subscription.getCurrentPeriodStart());
        assertNotNull(subscription.getCurrentPeriodEnd());
        assertTrue(subscription.getCurrentPeriodEnd().isAfter(
                subscription.getCurrentPeriodStart()
        ));

        assertNotNull(result.getActivatedAt());
        assertEquals(
                subscription.getCurrentPeriodStart(),
                result.getBillingPeriodStart()
        );
        assertEquals(
                subscription.getCurrentPeriodEnd(),
                result.getBillingPeriodEnd()
        );

        verify(payments).findByIdForUpdate(paymentId);
        verify(subscriptions).findByRestaurantIdForUpdate(restaurantId);
        verify(subscriptions).save(subscription);
        verify(payments).save(reviewPayment);
    }

    @Test
    void adminRejectionRecordsAuditWithoutChangingSubscription() {
        Payment reviewPayment = reviewRequiredPayment();
        UUID paymentId = reviewPayment.getId();

        UUID originalPlanId = subscription.getPlanId();
        SubscriptionStatus originalStatus = subscription.getStatus();

        when(payments.findByIdForUpdate(paymentId))
                .thenReturn(Optional.of(reviewPayment));
        when(payments.save(any(Payment.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Payment result = workflow.decideAdminReview(
                paymentId,
                false,
                "Gateway risk could not be accepted.",
                ownerId
        );

        assertEquals(PaymentStatus.REVIEW_REJECTED, result.getStatus());
        assertEquals(ownerId, result.getReviewedByUserId());
        assertNotNull(result.getReviewedAt());
        assertEquals("Gateway risk could not be accepted.", result.getReviewReason());

        assertEquals(originalPlanId, subscription.getPlanId());
        assertEquals(originalStatus, subscription.getStatus());

        verify(payments).findByIdForUpdate(paymentId);
        verify(payments).save(reviewPayment);
        verifyNoInteractions(subscriptions);
        verifyNoInteractions(plans);
    }

    @Test
    void adminApprovalRejectsIncompleteGatewayEvidence() {
        Payment reviewPayment = reviewRequiredPayment();
        reviewPayment.setSslcommerzValidationId(null);
        UUID paymentId = reviewPayment.getId();

        when(payments.findByIdForUpdate(paymentId))
                .thenReturn(Optional.of(reviewPayment));

        assertThrows(
                ApiException.class,
                () -> workflow.decideAdminReview(
                        paymentId,
                        true,
                        "Reviewed.",
                        ownerId
                )
        );

        assertEquals(PaymentStatus.REVIEW_REQUIRED, reviewPayment.getStatus());
        verify(payments, never()).save(any());
        verifyNoInteractions(subscriptions);
        verifyNoInteractions(plans);
    }

    @Test
    void adminApprovalRejectsChangedSubscriptionSnapshot() {
        Payment reviewPayment = reviewRequiredPayment();
        UUID paymentId = reviewPayment.getId();

        // The subscription changed from the Starter state recorded at checkout.
        subscription.setPlanId(growthPlanId);
        subscription.setStatus(SubscriptionStatus.TRIALING);

        when(payments.findByIdForUpdate(paymentId))
                .thenReturn(Optional.of(reviewPayment));
        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(subscription));
        when(plans.findById(growthPlanId))
                .thenReturn(Optional.of(growthPlan));

        assertThrows(
                ApiException.class,
                () -> workflow.decideAdminReview(
                        paymentId,
                        true,
                        "Reviewed.",
                        ownerId
                )
        );

        assertEquals(PaymentStatus.REVIEW_REQUIRED, reviewPayment.getStatus());
        assertEquals(SubscriptionStatus.TRIALING, subscription.getStatus());
        assertEquals(growthPlanId, subscription.getPlanId());

        verify(subscriptions, never()).save(any());
        verify(payments, never()).save(any());
    }

    @Test
    void adminCannotResolvePaymentMoreThanOnce() {
        Payment reviewPayment = reviewRequiredPayment();
        reviewPayment.setStatus(PaymentStatus.REVIEW_REJECTED);
        UUID paymentId = reviewPayment.getId();

        when(payments.findByIdForUpdate(paymentId))
                .thenReturn(Optional.of(reviewPayment));

        assertThrows(
                ApiException.class,
                () -> workflow.decideAdminReview(
                        paymentId,
                        true,
                        "Attempted second decision.",
                        ownerId
                )
        );

        verify(payments).findByIdForUpdate(paymentId);
        verify(payments, never()).save(any());
        verifyNoInteractions(subscriptions);
        verifyNoInteractions(plans);
    }

    @Test
    void adminReviewRequiresNonBlankReason() {
        Payment reviewPayment = reviewRequiredPayment();

        assertThrows(
                ApiException.class,
                () -> workflow.decideAdminReview(
                        reviewPayment.getId(),
                        false,
                        "   ",
                        ownerId
                )
        );

        verifyNoInteractions(payments);
        verifyNoInteractions(subscriptions);
        verifyNoInteractions(plans);
    }

    private Payment reviewRequiredPayment() {
        Payment reviewPayment = payment;
        ReflectionTestUtils.setField(reviewPayment, "id", UUID.randomUUID());

        reviewPayment.setStatus(PaymentStatus.REVIEW_REQUIRED);
        reviewPayment.setVerifiedAt(Instant.now());
        reviewPayment.setSslcommerzValidationId("VAL-ADMIN-123");
        reviewPayment.setSslcommerzTransactionId(
                reviewPayment.getMerchantTransactionId()
        );
        reviewPayment.setSslcommerzGatewayStatus("VALID");
        reviewPayment.setSslcommerzRiskLevel("1");

        return reviewPayment;
    }

    private SubscriptionPlan plan(UUID id, String code, long price) {
        SubscriptionPlan plan = new SubscriptionPlan();
        ReflectionTestUtils.setField(plan, "id", id);
        plan.setCode(code);
        plan.setName(code);
        plan.setMonthlyPriceBdt(price);
        plan.setActive(true);
        return plan;
    }

    private User owner() {
        User owner = new User();
        ReflectionTestUtils.setField(owner, "id", ownerId);
        owner.setName("Restaurant Owner");
        owner.setEmail("owner@example.com");
        owner.setRole(Role.OWNER);
        owner.setRestaurantId(restaurantId);
        owner.setActive(true);
        return owner;
    }

    private AuthPrincipal ownerPrincipal() {
        return new AuthPrincipal(
                ownerId,
                "owner@example.com",
                Role.OWNER,
                restaurantId
        );
    }

    private SslCommerzValidationResponse validResponse(String riskLevel) {
        return validation(
                payment.getMerchantTransactionId(),
                "VAL-123",
                "VALID",
                "999.00",
                "BDT",
                riskLevel
        );
    }

    private SslCommerzValidationResponse validation(
            String transactionId,
            String validationId,
            String status,
            String amount,
            String currency,
            String riskLevel
    ) {
        return new SslCommerzValidationResponse(
                status,
                transactionId,
                validationId,
                amount,
                currency,
                "BANK-123",
                "VISA",
                "VISA",
                "TEST BANK",
                "Bangladesh",
                "BD",
                riskLevel,
                "Test risk result"
        );
    }

    @Test
    void failedPaymentCannotBecomeValidViaCallback() {
        payment.setStatus(PaymentStatus.FAILED);

        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                "VAL-123",
                validResponse("0")
        );

        assertEquals("pending", result);
        assertEquals(PaymentStatus.FAILED, payment.getStatus());
        verifyNoInteractions(subscriptions);
        verifyNoInteractions(plans);
        verify(payments, never()).save(any());
    }

    @Test
    void callbackForFailedPaymentReturnsPendingAndDoesNotActivateSubscription() {
        payment.setStatus(PaymentStatus.FAILED);

        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                "VAL-123",
                validResponse("0")
        );

        assertEquals("pending", result);
        assertEquals(PaymentStatus.FAILED, payment.getStatus());
        verifyNoInteractions(subscriptions);
        verifyNoInteractions(plans);
        verify(payments, never()).save(any());
    }

    @Test
    void reconciliationOnlyQueriesPendingPayments() {
        Payment pendingPayment = new Payment();
        pendingPayment.setRestaurantId(restaurantId);
        pendingPayment.setStatus(PaymentStatus.PENDING);
        pendingPayment.setMerchantTransactionId("PENDING-TXN");

        when(payments.findFirstByRestaurantIdAndStatusOrderByCreatedAtDesc(
                restaurantId,
                PaymentStatus.PENDING
        )).thenReturn(Optional.of(pendingPayment));

        Payment result = workflow.findPendingPayment(restaurantId);

        assertSame(pendingPayment, result);
        verify(payments).findFirstByRestaurantIdAndStatusOrderByCreatedAtDesc(
                restaurantId,
                PaymentStatus.PENDING
        );
        verifyNoMoreInteractions(payments);
    }

    @Test
    void lateSuccessAfterFailureLeavesPaymentAsFailed() {
        payment.setStatus(PaymentStatus.FAILED);

        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        workflow.markGatewayFailed(payment.getMerchantTransactionId(), "FAILED");

        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                "VAL-123",
                validResponse("0")
        );

        assertEquals("pending", result);
        assertEquals(PaymentStatus.FAILED, payment.getStatus());
        verifyNoInteractions(subscriptions);
        verifyNoInteractions(plans);
        verify(payments, never()).save(any(Payment.class));
    }

    @Test
    void nonBdtCurrencyDoesNotActivateSubscription() {
        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                "VAL-123",
                validation(
                        payment.getMerchantTransactionId(),
                        "VAL-123",
                        "VALID",
                        "999.00",
                        "USD",
                        "0"
                )
        );

        assertEquals("pending", result);
        assertEquals(PaymentStatus.PENDING, payment.getStatus());
        verifyNoInteractions(subscriptions);
        verifyNoInteractions(plans);
        verify(payments, never()).save(any());
    }

    @Test
    void unsupportedGatewayTransactionStatusDoesNotActivateSubscription() {
        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                "VAL-123",
                validation(
                        payment.getMerchantTransactionId(),
                        "VAL-123",
                        "INVALID_STATUS",
                        "999.00",
                        "BDT",
                        "0"
                )
        );

        assertEquals("pending", result);
        assertEquals(PaymentStatus.PENDING, payment.getStatus());
        verifyNoInteractions(subscriptions);
        verifyNoInteractions(plans);
        verify(payments, never()).save(any());
    }

    @Test
    void incorrectValidationTransactionIdDoesNotActivateSubscription() {
        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                "VAL-123",
                validation(
                        "WRONG-TRANSACTION-ID",
                        "VAL-123",
                        "VALID",
                        "999.00",
                        "BDT",
                        "0"
                )
        );

        assertEquals("pending", result);
        assertEquals(PaymentStatus.PENDING, payment.getStatus());
        verifyNoInteractions(subscriptions);
        verifyNoInteractions(plans);
        verify(payments, never()).save(any());
    }

    @Test
    void incorrectValidationIdDoesNotActivateSubscription() {
        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                "WRONG-VALIDATION-ID",
                validation(
                        payment.getMerchantTransactionId(),
                        "VAL-123",
                        "VALID",
                        "999.00",
                        "BDT",
                        "0"
                )
        );

        assertEquals("pending", result);
        assertEquals(PaymentStatus.PENDING, payment.getStatus());
        verifyNoInteractions(subscriptions);
        verifyNoInteractions(plans);
        verify(payments, never()).save(any());
    }

    @Test
    void invalidRiskLevelRequiresManualReview() {
        when(payments.findByMerchantTransactionIdForUpdate(
                payment.getMerchantTransactionId()
        )).thenReturn(Optional.of(payment));

        when(payments.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                "VAL-123",
                validResponse("2")
        );

        assertEquals("review", result);
        assertEquals(PaymentStatus.REVIEW_REQUIRED, payment.getStatus());
        assertEquals("2", payment.getSslcommerzRiskLevel());
        verifyNoInteractions(subscriptions);
        verifyNoInteractions(plans);
        verify(payments).save(payment);
    }
}
