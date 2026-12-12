package com.spiceroute.feedback.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.spiceroute.feedback.domain.Payment;
import com.spiceroute.feedback.domain.PaymentStatus;
import com.spiceroute.feedback.domain.Subscription;
import com.spiceroute.feedback.domain.SubscriptionPlan;
import com.spiceroute.feedback.domain.SubscriptionStatus;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.repository.PaymentRepository;
import com.spiceroute.feedback.repository.SubscriptionPlanRepository;
import com.spiceroute.feedback.repository.SubscriptionRepository;
import com.spiceroute.feedback.repository.UserRepository;
import com.spiceroute.feedback.repository.RestaurantRepository;

@SpringBootTest
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PaymentCallbackIdempotencyIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PaymentRepository payments;

    @Autowired
    private SubscriptionRepository subscriptions;

    @Autowired
    private SubscriptionPlanRepository plans;

    @Autowired
    private UserRepository users;

    @Autowired
    private RestaurantRepository restaurants;

    @Autowired
    private PaymentWorkflowService workflow;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockBean
    private SslCommerzClient sslCommerzClient;

    private UUID restaurantId;
    private UUID subscriptionId;
    private UUID starterPlanId;
    private UUID growthPlanId;
    private UUID ownerId;
    private String merchantTransactionId;

    @BeforeEach
    void setUp() {
        starterPlanId = plans.findByCodeAndActiveTrue("STARTER").orElseThrow().getId();
        growthPlanId = plans.findByCodeAndActiveTrue("GROWTH").orElseThrow().getId();

        var mockValidation = new SslCommerzValidationResponse(
                "VALID",
                merchantTransactionId,
                "VAL-" + UUID.randomUUID().toString().substring(0, 8),
                "999.00",
                "BDT",
                "BANK-123",
                "VISA",
                "VISA",
                "TEST BANK",
                "Bangladesh",
                "BD",
                "0",
                "Safe"
        );

        var mockSession = new SslCommerzSessionResponse(
                "SUCCESS",
                null,
                "test-session",
                "https://sandbox.sslcommerz.com/gwprocess/v4/gw.php?Q=test"
        );

        org.mockito.Mockito.when(sslCommerzClient.validateTransaction(org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(mockValidation);
        org.mockito.Mockito.when(sslCommerzClient.createSession(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString()
        )).thenReturn(mockSession);
        org.mockito.Mockito.when(sslCommerzClient.queryTransaction(org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(null);

        restaurantId = UUID.randomUUID();
        String slug = "idempotency-test-" + restaurantId;

        jdbc.update(
                """
                INSERT INTO restaurants (id, name, slug, status)
                VALUES (?, ?, ?, 'ACTIVE')
                """,
                restaurantId, "Idempotency Test Restaurant", slug
        );

        ownerId = UUID.randomUUID();
        jdbc.update(
                """
                INSERT INTO users (id, name, email, password_hash, role, restaurant_id, is_active)
                VALUES (?, 'Test Owner', 'owner@example.com', 'hash', 'OWNER', ?, true)
                """,
                ownerId, restaurantId
        );

        subscriptionId = UUID.randomUUID();
        jdbc.update(
                """
                INSERT INTO subscriptions (id, restaurant_id, plan_id, status, started_at)
                VALUES (?, ?, ?, 'ACTIVE', now())
                """,
                subscriptionId, restaurantId, starterPlanId
        );

        merchantTransactionId = "SP" + UUID.randomUUID().toString().replace("-", "").substring(0, 28).toUpperCase();
    }

    @AfterEach
    void tearDown() {
        jdbc.update("DELETE FROM payments WHERE restaurant_id = ?", restaurantId);
        jdbc.update("DELETE FROM subscriptions WHERE restaurant_id = ?", restaurantId);
        jdbc.update("DELETE FROM users WHERE id = ?", ownerId);
        jdbc.update("DELETE FROM restaurants WHERE id = ?", restaurantId);
    }

    private Payment createPendingPayment() {
        Payment payment = new Payment();
        payment.setRestaurantId(restaurantId);
        payment.setSubscriptionId(subscriptionId);
        payment.setPlanId(growthPlanId);
        payment.setInitiatedByUserId(ownerId);
        payment.setMerchantTransactionId(merchantTransactionId);
        payment.setIdempotencyKey("test-key-" + merchantTransactionId);
        payment.setAmountBdt(999);
        payment.setCurrency("BDT");
        payment.setStatus(PaymentStatus.PENDING);
        payment.setCustomerName("Test Owner");
        payment.setCustomerEmail("owner@example.com");
        payment.setCustomerPhone("01700000000");
        payment.setCustomerAddress("Test Address");
        payment.setCustomerCity("Dhaka");
        payment.setCustomerPostalCode("1000");
        payment.setCustomerCountry("Bangladesh");
        payment.setCheckoutSubscriptionStatus("ACTIVE");
        payment.setCheckoutPlanCode("STARTER");
        payment.setCheckoutStartedAt(Instant.now().minusSeconds(60));
        return payments.saveAndFlush(payment);
    }

    private SslCommerzValidationResponse validValidation(String validationId) {
        return new SslCommerzValidationResponse(
                "VALID",
                merchantTransactionId,
                validationId,
                "999.00",
                "BDT",
                "BANK-123",
                "VISA",
                "VISA",
                "TEST BANK",
                "Bangladesh",
                "BD",
                "0",
                "Safe"
        );
    }

    @Test
    @Transactional
    void repeatedIpnDeliveryDoesNotActivateSubscriptionTwice() {
        Payment payment = createPendingPayment();

        String validationId1 = "VAL-123";
        String result1 = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                validationId1,
                validValidation(validationId1)
        );

        assertEquals("success", result1);

        Payment afterFirst = payments.findByMerchantTransactionIdForUpdate(merchantTransactionId).orElseThrow();
        assertEquals(PaymentStatus.VALID, afterFirst.getStatus());
        Instant firstActivatedAt = afterFirst.getActivatedAt();
        Instant firstPeriodEnd = afterFirst.getBillingPeriodEnd();

        Subscription subAfterFirst = subscriptions.findByRestaurantIdForUpdate(restaurantId).orElseThrow();
        assertEquals(SubscriptionStatus.ACTIVE, subAfterFirst.getStatus());
        assertEquals(growthPlanId, subAfterFirst.getPlanId());
        Instant firstSubPeriodEnd = subAfterFirst.getCurrentPeriodEnd();

        String validationId2 = "VAL-456";
        String result2 = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                validationId2,
                validValidation(validationId2)
        );

        assertEquals("success", result2);

        Payment afterSecond = payments.findByMerchantTransactionIdForUpdate(merchantTransactionId).orElseThrow();
        assertEquals(PaymentStatus.VALID, afterSecond.getStatus());
        assertEquals(firstActivatedAt, afterSecond.getActivatedAt());
        assertEquals(firstPeriodEnd, afterSecond.getBillingPeriodEnd());

        Subscription subAfterSecond = subscriptions.findByRestaurantIdForUpdate(restaurantId).orElseThrow();
        assertEquals(SubscriptionStatus.ACTIVE, subAfterSecond.getStatus());
        assertEquals(growthPlanId, subAfterSecond.getPlanId());
        assertEquals(firstSubPeriodEnd, subAfterSecond.getCurrentPeriodEnd());
    }

    @Test
    @Transactional
    void repeatedSuccessCallbacksDoNotExtendSubscriptionPeriods() {
        Payment payment = createPendingPayment();

        String validationId1 = "VAL-" + UUID.randomUUID().toString().substring(0, 8);
        SslCommerzValidationResponse validation = validValidation(validationId1);
        String result1 = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                validation.validationId(),
                validation
        );

        assertEquals("success", result1);

        Payment afterFirst = payments.findByMerchantTransactionIdForUpdate(merchantTransactionId).orElseThrow();
        Instant originalActivatedAt = afterFirst.getActivatedAt();
        Instant originalPeriodEnd = afterFirst.getBillingPeriodEnd();

        Subscription subAfterFirst = subscriptions.findByRestaurantIdForUpdate(restaurantId).orElseThrow();
        Instant originalSubPeriodEnd = subAfterFirst.getCurrentPeriodEnd();

        String validationId2 = "VAL-ANOTHER-" + UUID.randomUUID().toString().substring(0, 8);
        String result2 = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                validationId2,
                validValidation(validationId2)
        );

        assertEquals("success", result2);

        Payment afterSecond = payments.findByMerchantTransactionIdForUpdate(merchantTransactionId).orElseThrow();
        assertEquals(PaymentStatus.VALID, afterSecond.getStatus());
        assertEquals(originalActivatedAt, afterSecond.getActivatedAt());
        assertEquals(originalPeriodEnd, afterSecond.getBillingPeriodEnd());

        Subscription subAfterSecond = subscriptions.findByRestaurantIdForUpdate(restaurantId).orElseThrow();
        assertEquals(originalSubPeriodEnd, subAfterSecond.getCurrentPeriodEnd());
    }

    @Test
    @Transactional
    void conflictingCallbackDataCannotOverwriteAlreadyValidPayment() {
        Payment payment = createPendingPayment();

        String validationId1 = "VAL-" + UUID.randomUUID().toString().substring(0, 8);
        SslCommerzValidationResponse validation = validValidation(validationId1);
        workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                validation.validationId(),
                validation
        );

        Payment validPayment = payments.findByMerchantTransactionIdForUpdate(merchantTransactionId).orElseThrow();
        assertEquals(PaymentStatus.VALID, validPayment.getStatus());
        Instant originalVerifiedAt = validPayment.getVerifiedAt();
        String originalValidationId = validPayment.getSslcommerzValidationId();
        String originalGatewayStatus = validPayment.getSslcommerzGatewayStatus();

        SslCommerzValidationResponse conflictingValidation = new SslCommerzValidationResponse(
                "VALID",
                merchantTransactionId,
                "VAL-CONFLICT-" + UUID.randomUUID().toString().substring(0, 8),
                "999.00",
                "BDT",
                "BANK-CONFLICT",
                "MASTERCARD",
                "MASTERCARD",
                "OTHER BANK",
                "USA",
                "US",
                "1",
                "High Risk"
        );

        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                conflictingValidation.validationId(),
                conflictingValidation
        );

        assertEquals("success", result);

        Payment afterConflict = payments.findByMerchantTransactionIdForUpdate(merchantTransactionId).orElseThrow();
        assertEquals(PaymentStatus.VALID, afterConflict.getStatus());
        assertEquals(originalVerifiedAt, afterConflict.getVerifiedAt());
        assertEquals(originalValidationId, afterConflict.getSslcommerzValidationId());
        assertEquals(originalGatewayStatus, afterConflict.getSslcommerzGatewayStatus());
        assertEquals("0", afterConflict.getSslcommerzRiskLevel());
    }

    @Test
    void concurrentCallbacksCannotCauseDuplicateActivation() throws Exception {
        Payment payment = createPendingPayment();

        ExecutorService executor = Executors.newFixedThreadPool(10);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch allReady = new CountDownLatch(10);
        CountDownLatch allDone = new CountDownLatch(10);
        AtomicReference<Exception> exceptionRef = new AtomicReference<>();

        try {
            for (int i = 0; i < 10; i++) {
                final int index = i;
                executor.submit(() -> {
                    allReady.countDown();
                    try {
                        startLatch.await();

                        TransactionTemplate tx = new TransactionTemplate(transactionManager);
                        tx.executeWithoutResult(status -> {
                            try {
                                SslCommerzValidationResponse validation = new SslCommerzValidationResponse(
                                        "VALID",
                                        merchantTransactionId,
                                        "VAL-CONCURRENT-" + index,
                                        "999.00",
                                        "BDT",
                                        "BANK-" + index,
                                        "VISA",
                                        "VISA",
                                        "TEST BANK",
                                        "Bangladesh",
                                        "BD",
                                        "0",
                                        "Safe"
                                );

                                workflow.finalizeValidation(
                                        merchantTransactionId,
                                        validation.validationId(),
                                        validation
                                );
                            } catch (Exception e) {
                                exceptionRef.set(e);
                            } finally {
                                allDone.countDown();
                            }
                        });
                    } catch (Exception e) {
                        exceptionRef.set(e);
                        allDone.countDown();
                    }
                });
            }

            assertTrue(allReady.await(10, TimeUnit.SECONDS), "Not all threads reached ready state");
            startLatch.countDown();

            assertTrue(allDone.await(30, TimeUnit.SECONDS), "Not all threads completed");

            executor.shutdown();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));

            if (exceptionRef.get() != null) {
                throw exceptionRef.get();
            }

            TransactionTemplate tx = new TransactionTemplate(transactionManager);
            tx.executeWithoutResult(status -> {
                Payment finalPayment = payments.findByMerchantTransactionIdForUpdate(merchantTransactionId).orElseThrow();
                assertEquals(PaymentStatus.VALID, finalPayment.getStatus());

                Subscription finalSub = subscriptions.findByRestaurantIdForUpdate(restaurantId).orElseThrow();
                assertEquals(SubscriptionStatus.ACTIVE, finalSub.getStatus());
                assertEquals(growthPlanId, finalSub.getPlanId());

                long validCount = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM payments WHERE merchant_transaction_id = ? AND status = 'VALID'",
                        Long.class,
                        merchantTransactionId
                );
                assertEquals(1L, validCount);
            });

        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @Transactional
    void repeatedIpnWithDifferentValidationIdsStillIdempotent() {
        Payment payment = createPendingPayment();

        for (int i = 0; i < 5; i++) {
            SslCommerzValidationResponse validation = new SslCommerzValidationResponse(
                    "VALID",
                    merchantTransactionId,
                    "VAL-DIFF-" + i,
                    "999.00",
                    "BDT",
                    "BANK-" + i,
                    "VISA",
                    "VISA",
                    "TEST BANK",
                    "Bangladesh",
                    "BD",
                    "0",
                    "Safe"
            );

            String result = workflow.finalizeValidation(
                    payment.getMerchantTransactionId(),
                    validation.validationId(),
                    validation
            );

            assertEquals("success", result);
        }

        Payment finalPayment = payments.findByMerchantTransactionIdForUpdate(merchantTransactionId).orElseThrow();
        assertEquals(PaymentStatus.VALID, finalPayment.getStatus());
        assertNotNull(finalPayment.getActivatedAt());
        assertNotNull(finalPayment.getBillingPeriodEnd());
        assertEquals("0", finalPayment.getSslcommerzRiskLevel());

        Subscription finalSub = subscriptions.findByRestaurantIdForUpdate(restaurantId).orElseThrow();
        assertEquals(SubscriptionStatus.ACTIVE, finalSub.getStatus());
    }

    @Test
    @Transactional
    void callbackAfterPaymentAlreadyValidReturnsSuccessWithoutChanges() {
        Payment payment = createPendingPayment();

        String validationId1 = "VAL-" + UUID.randomUUID().toString().substring(0, 8);
        SslCommerzValidationResponse validation = validValidation(validationId1);
        workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                validation.validationId(),
                validation
        );

        Payment afterFirst = payments.findByMerchantTransactionIdForUpdate(merchantTransactionId).orElseThrow();
        Instant firstActivatedAt = afterFirst.getActivatedAt();
        String firstValidationId = afterFirst.getSslcommerzValidationId();

        String validationId2 = "VAL-LATE-" + UUID.randomUUID().toString().substring(0, 8);
        String result = workflow.finalizeValidation(
                payment.getMerchantTransactionId(),
                validationId2,
                validValidation(validationId2)
        );

        assertEquals("success", result);

        Payment afterLate = payments.findByMerchantTransactionIdForUpdate(merchantTransactionId).orElseThrow();
        assertEquals(PaymentStatus.VALID, afterLate.getStatus());
        assertEquals(firstActivatedAt, afterLate.getActivatedAt());
        assertEquals(firstValidationId, afterLate.getSslcommerzValidationId());
    }

    @Test
    void concurrentIpnAndSuccessCallbackRaceDoesNotDuplicate() throws Exception {
        Payment payment = createPendingPayment();

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch bothReady = new CountDownLatch(2);
        CountDownLatch bothDone = new CountDownLatch(2);
        AtomicReference<Exception> exceptionRef = new AtomicReference<>();

        try {
            executor.submit(() -> {
                bothReady.countDown();
                try {
                    startLatch.await();

                    TransactionTemplate tx = new TransactionTemplate(transactionManager);
                    tx.executeWithoutResult(status -> {
                        try {
                            String validationId1 = "VAL-RACE-1";
                            SslCommerzValidationResponse validation = validValidation(validationId1);
                            workflow.finalizeValidation(
                                    merchantTransactionId,
                                    validation.validationId(),
                                    validation
                            );
                        } catch (Exception e) {
                            exceptionRef.set(e);
                        } finally {
                            bothDone.countDown();
                        }
                    });
                } catch (Exception e) {
                    exceptionRef.set(e);
                    bothDone.countDown();
                }
            });

            executor.submit(() -> {
                bothReady.countDown();
                try {
                    startLatch.await();

                    TransactionTemplate tx = new TransactionTemplate(transactionManager);
                    tx.executeWithoutResult(status -> {
                        try {
                            SslCommerzValidationResponse validation = new SslCommerzValidationResponse(
                                    "VALID",
                                    merchantTransactionId,
                                    "VAL-RACE-2",
                                    "999.00",
                                    "BDT",
                                    "BANK-RACE-2",
                                    "MASTERCARD",
                                    "MASTERCARD",
                                    "OTHER BANK",
                                    "USA",
                                    "US",
                                    "0",
                                    "Safe"
                            );
                            workflow.finalizeValidation(
                                    merchantTransactionId,
                                    validation.validationId(),
                                    validation
                            );
                        } catch (Exception e) {
                            exceptionRef.set(e);
                        } finally {
                            bothDone.countDown();
                        }
                    });
                } catch (Exception e) {
                    exceptionRef.set(e);
                    bothDone.countDown();
                }
            });

            assertTrue(bothReady.await(10, TimeUnit.SECONDS), "Not all threads reached ready state");
            startLatch.countDown();

            assertTrue(bothDone.await(30, TimeUnit.SECONDS), "Not all threads completed");

            executor.shutdown();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));

            if (exceptionRef.get() != null) {
                throw exceptionRef.get();
            }

            TransactionTemplate tx = new TransactionTemplate(transactionManager);
            tx.executeWithoutResult(status -> {
                Payment finalPayment = payments.findByMerchantTransactionIdForUpdate(merchantTransactionId).orElseThrow();
                assertEquals(PaymentStatus.VALID, finalPayment.getStatus());

                Subscription finalSub = subscriptions.findByRestaurantIdForUpdate(restaurantId).orElseThrow();
                assertEquals(SubscriptionStatus.ACTIVE, finalSub.getStatus());
                assertEquals(growthPlanId, finalSub.getPlanId());

                long validCount = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM payments WHERE merchant_transaction_id = ? AND status = 'VALID'",
                        Long.class,
                        merchantTransactionId
                );
                assertEquals(1L, validCount);
            });

        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @Transactional
    void paymentRepositoryLockingBehaviorFindByMerchantTransactionIdForUpdate() {
        Payment payment = createPendingPayment();

        Payment locked1 = payments.findByMerchantTransactionIdForUpdate(merchantTransactionId).orElseThrow();
        assertNotNull(locked1);
        assertEquals(PaymentStatus.PENDING, locked1.getStatus());

        locked1.setStatus(PaymentStatus.VALID);
        locked1.setVerifiedAt(Instant.now());
        locked1.setActivatedAt(Instant.now());
        locked1.setBillingPeriodStart(Instant.now());
        locked1.setBillingPeriodEnd(Instant.now().plusSeconds(3600));
        payments.saveAndFlush(locked1);

        Payment locked2 = payments.findByMerchantTransactionIdForUpdate(merchantTransactionId).orElseThrow();
        assertEquals(PaymentStatus.VALID, locked2.getStatus());
    }
}
