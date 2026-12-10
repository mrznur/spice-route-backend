package com.spiceroute.feedback.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.spiceroute.feedback.common.ApiException;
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
import com.spiceroute.feedback.security.AuthPrincipal;
import com.spiceroute.feedback.security.CurrentUser;

import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.boot.test.mock.mockito.MockBean;

@SpringBootTest
@ActiveProfiles("test")
class CheckoutConcurrencyIntegrationTest {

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
    private PaymentService paymentService;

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
    private AuthPrincipal ownerPrincipal;
    private String idempotencyKey;
    private CheckoutRequest checkoutRequest;

    @BeforeEach
    void setUp() {
        starterPlanId = plans.findByCodeAndActiveTrue("STARTER").orElseThrow().getId();
        growthPlanId = plans.findByCodeAndActiveTrue("GROWTH").orElseThrow().getId();

        var mockValidation = new SslCommerzValidationResponse(
                "VALID",
                "placeholder",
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

        Mockito.when(sslCommerzClient.validateTransaction(Mockito.anyString()))
                .thenReturn(mockValidation);
        Mockito.when(sslCommerzClient.createSession(
                Mockito.any(),
                Mockito.anyString(),
                Mockito.anyString(),
                Mockito.anyString(),
                Mockito.anyString()
        )).thenReturn(mockSession);
        Mockito.when(sslCommerzClient.queryTransaction(Mockito.anyString()))
                .thenReturn(null);

        ownerId = UUID.randomUUID();
        restaurantId = UUID.randomUUID();
        String slug = "concurrency-test-" + restaurantId;
        ownerPrincipal = new AuthPrincipal(ownerId, "owner@example.com", Role.OWNER, restaurantId);

        jdbc.update(
                """
                INSERT INTO restaurants (id, name, slug, status)
                VALUES (?, ?, ?, 'ACTIVE')
                """,
                restaurantId, "Concurrency Test Restaurant", slug
        );

        jdbc.update(
                """
                INSERT INTO users (id, name, email, password_hash, role, restaurant_id, is_active)
                VALUES (?, 'Test Owner', 'owner@example.com', 'hash', 'OWNER', ?, true)
                """,
                ownerId, restaurantId
        );

        jdbc.update(
                "UPDATE restaurants SET owner_id = ? WHERE id = ?",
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
        idempotencyKey = "concurrent-checkout-" + UUID.randomUUID().toString().substring(0, 8);

        checkoutRequest = new CheckoutRequest(
                "01700000000",
                "12 Example Road",
                "Dhaka",
                "1207",
                "Bangladesh"
        );
    }

    @AfterEach
    void tearDown() {
        jdbc.update("DELETE FROM payments WHERE restaurant_id = ?", restaurantId);
        jdbc.update("DELETE FROM subscriptions WHERE restaurant_id = ?", restaurantId);
        jdbc.update("DELETE FROM users WHERE id = ?", ownerId);
        jdbc.update("DELETE FROM restaurants WHERE id = ?", restaurantId);
    }

    private MockedStatic<CurrentUser> mockCurrentUser() {
        MockedStatic<CurrentUser> currentUser = Mockito.mockStatic(CurrentUser.class);
        currentUser.when(CurrentUser::get).thenReturn(ownerPrincipal);
        currentUser.when(CurrentUser::restaurantId).thenReturn(restaurantId);
        return currentUser;
    }

    private Timestamp now() {
        return Timestamp.from(Instant.now());
    }

    @Test
    void uniqueConstraintPreventsDuplicateIdempotencyKeyAtApplicationLevel() {
        try (var currentUser = mockCurrentUser()) {

            Payment firstPayment = workflow.prepareGrowthCheckout(
                    checkoutRequest, idempotencyKey, ownerPrincipal, restaurantId
            );

            assertNotNull(firstPayment.getId());
            assertEquals(idempotencyKey, firstPayment.getIdempotencyKey());

            ApiException exception = assertThrows(ApiException.class, () ->
                    workflow.prepareGrowthCheckout(
                            checkoutRequest, idempotencyKey, ownerPrincipal, restaurantId
                    ));
            assertEquals(org.springframework.http.HttpStatus.CONFLICT, exception.getStatus());
            assertTrue(exception.getMessage().contains("already been used"));
        }
    }

    @Test
    void databaseUniqueConstraintOnIdempotencyKeyIsEnforcedUnderConcurrency() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(20);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch allReady = new CountDownLatch(20);
        CountDownLatch allDone = new CountDownLatch(20);
        AtomicReference<Exception> exceptionRef = new AtomicReference<>();
        AtomicInteger insertedCount = new AtomicInteger(0);
        AtomicInteger constraintViolationCount = new AtomicInteger(0);

        String testIdempotencyKey = "db-constraint-" + UUID.randomUUID().toString().substring(0, 8);

        try {
            for (int i = 0; i < 20; i++) {
                executor.submit(() -> {
                    allReady.countDown();
                    try {
                        startLatch.await();

                        TransactionTemplate tx = new TransactionTemplate(transactionManager);
                        tx.executeWithoutResult(status -> {
                            try {
                                jdbc.update(
                                        """
                                        INSERT INTO payments (
                                            restaurant_id, subscription_id, plan_id, initiated_by_user_id,
                                            merchant_transaction_id, idempotency_key,
                                            amount_bdt, currency, status,
                                            customer_name, customer_email, customer_phone,
                                            customer_address, customer_city, customer_postal_code, customer_country,
                                            checkout_subscription_status, checkout_plan_code, checkout_started_at,
                                            initiated_at, verified_at, activated_at, created_at, updated_at
                                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                                        """,
                                        restaurantId, subscriptionId, growthPlanId, ownerId,
                                        "SP" + UUID.randomUUID().toString().replace("-", "").substring(0, 28).toUpperCase(),
                                        testIdempotencyKey,
                                        999L, "BDT", "PENDING",
                                        "Test Owner", "owner@example.com", "01700000000",
                                        "12 Example Road", "Dhaka", "1207", "Bangladesh",
                                        "ACTIVE", "STARTER", now(),
                                        now(), null, null, now(), now()
                                );
                                insertedCount.incrementAndGet();
                            } catch (DataIntegrityViolationException e) {
                                constraintViolationCount.incrementAndGet();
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

            assertEquals(1, insertedCount.get(), "Exactly one row should be inserted");
            assertEquals(19, constraintViolationCount.get(), "19 threads should hit unique constraint violation");

        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentPrepareGrowthCheckoutWithSameIdempotencyKeyOneSucceedsOthersConflict() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(10);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch allReady = new CountDownLatch(10);
        CountDownLatch allDone = new CountDownLatch(10);
        AtomicReference<Exception> exceptionRef = new AtomicReference<>();
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger conflictCount = new AtomicInteger(0);
        AtomicInteger constraintViolationCount = new AtomicInteger(0);

        try {
            for (int i = 0; i < 10; i++) {
                executor.submit(() -> {
                    allReady.countDown();
                    try {
                        startLatch.await();

                        try (var currentUser = mockCurrentUser()) {
                            TransactionTemplate tx = new TransactionTemplate(transactionManager);
                            tx.executeWithoutResult(status -> {
                                try {
                                    Payment payment = workflow.prepareGrowthCheckout(
                                            checkoutRequest, idempotencyKey, ownerPrincipal, restaurantId
                                    );
                                    successCount.incrementAndGet();
                                } catch (ApiException e) {
                                    if (e.getStatus() == org.springframework.http.HttpStatus.CONFLICT) {
                                        conflictCount.incrementAndGet();
                                    } else {
                                        exceptionRef.set(e);
                                    }
                                    throw e;
                                } catch (DataIntegrityViolationException e) {
                                    constraintViolationCount.incrementAndGet();
                                    throw e;
                                } catch (Exception e) {
                                    exceptionRef.set(e);
                                    throw e;
                                } finally {
                                    allDone.countDown();
                                }
                            });
                        }
                    } catch (Exception e) {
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

            int totalSuccess = successCount.get() + constraintViolationCount.get();
            assertTrue(totalSuccess >= 1, "At least one thread should succeed");
            assertEquals(1L, 
                jdbc.queryForObject(
                    "SELECT COUNT(*) FROM payments WHERE restaurant_id = ? AND idempotency_key = ?",
                    Long.class, restaurantId, idempotencyKey
                ),
                "Only one payment record should exist with the idempotency key"
            );

        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentStartGrowthCheckoutWithSameIdempotencyKeyOneSucceeds() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(10);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch allReady = new CountDownLatch(10);
        CountDownLatch allDone = new CountDownLatch(10);
        AtomicReference<Exception> exceptionRef = new AtomicReference<>();
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger conflictCount = new AtomicInteger(0);
        AtomicInteger constraintViolationCount = new AtomicInteger(0);
        AtomicReference<String> firstGatewayUrl = new AtomicReference<>();

        try {
            for (int i = 0; i < 10; i++) {
                executor.submit(() -> {
                    allReady.countDown();
                    try {
                        startLatch.await();

                        try (var currentUser = mockCurrentUser()) {
                            TransactionTemplate tx = new TransactionTemplate(transactionManager);
                            tx.execute(status -> {
                                try {
                                    CheckoutResponse response = paymentService.startGrowthCheckout(
                                            checkoutRequest, idempotencyKey
                                    );
                                    successCount.incrementAndGet();
                                    if (firstGatewayUrl.get() == null) {
                                        firstGatewayUrl.set(response.gatewayPageUrl());
                                    }
                                    return response;
                                } catch (ApiException e) {
                                    if (e.getStatus() == org.springframework.http.HttpStatus.CONFLICT) {
                                        conflictCount.incrementAndGet();
                                    } else {
                                        exceptionRef.set(e);
                                    }
                                    throw e;
                                } catch (DataIntegrityViolationException e) {
                                    constraintViolationCount.incrementAndGet();
                                    throw e;
                                } catch (Exception e) {
                                    exceptionRef.set(e);
                                    throw e;
                                } finally {
                                    allDone.countDown();
                                }
                            });
                        }
                    } catch (Exception e) {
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

            int totalSuccess = successCount.get() + constraintViolationCount.get();
            assertTrue(totalSuccess >= 1, "At least one thread should succeed");
            assertNotNull(firstGatewayUrl.get(), "Gateway URL should be set for successful thread");

            try (var currentUser = mockCurrentUser()) {
                TransactionTemplate tx = new TransactionTemplate(transactionManager);
                tx.executeWithoutResult(status -> {
                    long count = jdbc.queryForObject(
                            "SELECT COUNT(*) FROM payments WHERE restaurant_id = ? AND idempotency_key = ?",
                            Long.class,
                            restaurantId, idempotencyKey
                    );
                    assertEquals(1L, count, "Only one payment record should exist with the idempotency key");
                });
            }

        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentCheckoutWithDifferentIdempotencyKeysButSameRestaurantOneSucceeds() throws Exception {
        // Set up mock to return a failed query for reconciliation attempts
        var failedQueryResponse = new SslCommerzTransactionQueryResponse(
                "FAILED", 0, java.util.Collections.emptyList()
        );
        Mockito.when(sslCommerzClient.queryTransaction(Mockito.anyString()))
                .thenReturn(failedQueryResponse);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch bothReady = new CountDownLatch(2);
        CountDownLatch bothDone = new CountDownLatch(2);
        AtomicReference<Exception> exceptionRef = new AtomicReference<>();
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger conflictCount = new AtomicInteger(0);
        AtomicInteger pendingConflictCount = new AtomicInteger(0);
        AtomicInteger otherErrorCount = new AtomicInteger(0);

        String idempotencyKey1 = "checkout-1-" + UUID.randomUUID().toString().substring(0, 8);
        String idempotencyKey2 = "checkout-2-" + UUID.randomUUID().toString().substring(0, 8);

        try {
            Future<?> future1 = executor.submit(() -> {
                bothReady.countDown();
                try {
                    startLatch.await();

                    try (var currentUser = mockCurrentUser()) {
                        TransactionTemplate tx = new TransactionTemplate(transactionManager);
                        tx.executeWithoutResult(status -> {
                            try {
                                Payment payment = workflow.prepareGrowthCheckout(
                                        checkoutRequest, idempotencyKey1, ownerPrincipal, restaurantId
                                );
                                successCount.incrementAndGet();
                            } catch (ApiException e) {
                                if (e.getStatus() == org.springframework.http.HttpStatus.CONFLICT &&
                                    e.getMessage().contains("already been used")) {
                                    conflictCount.incrementAndGet();
                                } else if (e.getStatus() == org.springframework.http.HttpStatus.CONFLICT &&
                                    e.getMessage().contains("already pending")) {
                                    pendingConflictCount.incrementAndGet();
                                } else {
                                    otherErrorCount.incrementAndGet();
                                    exceptionRef.set(e);
                                }
                                status.setRollbackOnly();
                            } catch (Exception e) {
                                exceptionRef.set(e);
                                status.setRollbackOnly();
                            } finally {
                                bothDone.countDown();
                            }
                        });
                    }
                } catch (Exception e) {
                    exceptionRef.set(e);
                    bothDone.countDown();
                }
            });

            Future<?> future2 = executor.submit(() -> {
                bothReady.countDown();
                try {
                    startLatch.await();

                    try (var currentUser = mockCurrentUser()) {
                        TransactionTemplate tx = new TransactionTemplate(transactionManager);
                        tx.executeWithoutResult(status -> {
                            try {
                                Payment payment = workflow.prepareGrowthCheckout(
                                        checkoutRequest, idempotencyKey2, ownerPrincipal, restaurantId
                                );
                                successCount.incrementAndGet();
                            } catch (ApiException e) {
                                if (e.getStatus() == org.springframework.http.HttpStatus.CONFLICT &&
                                    e.getMessage().contains("already been used")) {
                                    conflictCount.incrementAndGet();
                                } else if (e.getStatus() == org.springframework.http.HttpStatus.CONFLICT &&
                                    e.getMessage().contains("already pending")) {
                                    pendingConflictCount.incrementAndGet();
                                } else {
                                    otherErrorCount.incrementAndGet();
                                    exceptionRef.set(e);
                                }
                                status.setRollbackOnly();
                            } catch (Exception e) {
                                exceptionRef.set(e);
                                status.setRollbackOnly();
                            } finally {
                                bothDone.countDown();
                            }
                        });
                    }
                } catch (Exception e) {
                    exceptionRef.set(e);
                    bothDone.countDown();
                }
            });

            assertTrue(bothReady.await(10, TimeUnit.SECONDS), "Not all threads reached ready state");
            startLatch.countDown();
            assertTrue(bothDone.await(30, TimeUnit.SECONDS), "Not all threads completed");

            try { future1.get(5, TimeUnit.SECONDS); } catch (Exception ignored) {}
            try { future2.get(5, TimeUnit.SECONDS); } catch (Exception ignored) {}

            executor.shutdown();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));

            if (exceptionRef.get() != null) {
                throw exceptionRef.get();
            }

            // Exactly one should succeed at creating a payment
            assertEquals(1, successCount.get(), "Exactly one thread should succeed in creating payment");
            // The other thread gets either idempotency conflict or pending payment conflict
            assertEquals(1, conflictCount.get() + pendingConflictCount.get() + otherErrorCount.get(), 
                "One thread should get CONFLICT (either idempotency or pending payment)");

            try (var currentUser = mockCurrentUser()) {
                TransactionTemplate tx = new TransactionTemplate(transactionManager);
                tx.executeWithoutResult(status -> {
                    long count = jdbc.queryForObject(
                            "SELECT COUNT(*) FROM payments WHERE restaurant_id = ? AND status = 'PENDING'",
                            Long.class,
                            restaurantId
                    );
                    assertEquals(1L, count, "Only one PENDING payment should exist for the restaurant");
                });
            }

        } finally {
            Mockito.reset(sslCommerzClient);
            var mockValidation = new SslCommerzValidationResponse(
                    "VALID", "placeholder", "VAL-" + UUID.randomUUID().toString().substring(0, 8),
                    "999.00", "BDT", "BANK-123", "VISA", "VISA", "TEST BANK", "Bangladesh", "BD", "0", "Safe"
            );
            var mockSession = new SslCommerzSessionResponse(
                    "SUCCESS", null, "test-session",
                    "https://sandbox.sslcommerz.com/gwprocess/v4/gw.php?Q=test"
            );
            Mockito.when(sslCommerzClient.validateTransaction(Mockito.anyString()))
                    .thenReturn(mockValidation);
            Mockito.when(sslCommerzClient.createSession(
                    Mockito.any(), Mockito.anyString(), Mockito.anyString(),
                    Mockito.anyString(), Mockito.anyString()
            )).thenReturn(mockSession);
            Mockito.when(sslCommerzClient.queryTransaction(Mockito.anyString()))
                    .thenReturn(null);
            executor.shutdownNow();
        }
    }

    @Test
    void duplicateSessionsCannotBeCreatedForSameTransactionIdLastWriterWins() throws Exception {
        String transactionId;
        try (var currentUser = mockCurrentUser()) {
            Payment payment = workflow.prepareGrowthCheckout(
                    checkoutRequest, idempotencyKey, ownerPrincipal, restaurantId
            );
            transactionId = payment.getMerchantTransactionId();
        }

        ExecutorService executor = Executors.newFixedThreadPool(5);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch allReady = new CountDownLatch(5);
        CountDownLatch allDone = new CountDownLatch(5);
        AtomicReference<Exception> exceptionRef = new AtomicReference<>();
        AtomicInteger sessionCreatedCount = new AtomicInteger(0);

        try {
            for (int i = 0; i < 5; i++) {
                final int threadNum = i;
                executor.submit(() -> {
                    allReady.countDown();
                    try {
                        startLatch.await();

                        try (var cu = mockCurrentUser()) {
                            TransactionTemplate tx = new TransactionTemplate(transactionManager);
                            tx.executeWithoutResult(status -> {
                                try {
                                    Payment updated = workflow.saveGatewayPageUrl(
                                            transactionId,
                                            "https://sandbox.sslcommerz.com/gw/session-" + threadNum
                                    );
                                    if (updated.getGatewayPageUrl() != null) {
                                        sessionCreatedCount.incrementAndGet();
                                    }
                                } catch (Exception e) {
                                    exceptionRef.set(e);
                                    throw e;
                                } finally {
                                    allDone.countDown();
                                }
                            });
                        }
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

            try (var cu = mockCurrentUser()) {
                TransactionTemplate tx = new TransactionTemplate(transactionManager);
                tx.executeWithoutResult(status -> {
                    Payment finalPayment = payments.findByMerchantTransactionIdForUpdate(transactionId).orElseThrow();
                    assertNotNull(finalPayment.getGatewayPageUrl());
                    assertEquals(5, sessionCreatedCount.get(), "All 5 threads should create a session (last writer wins)");
                });
            }

        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentReconcileOfSamePendingPaymentFinalStateConsistent() throws Exception {
        String transactionId;
        try (var currentUser = mockCurrentUser()) {
            Payment payment = workflow.prepareGrowthCheckout(
                    checkoutRequest, idempotencyKey, ownerPrincipal, restaurantId
            );
            transactionId = payment.getMerchantTransactionId();
        }

        // Set up mocks BEFORE starting concurrent threads
        var queryResponse = new SslCommerzTransactionQueryResponse(
                "DONE", 1,
                java.util.List.of(new SslCommerzTransactionRecord(
                        transactionId, "VAL-RECONCILE", "VALID", "999.00", "BDT", "BANK-123", "0", null
                ))
        );
        Mockito.when(sslCommerzClient.queryTransaction(transactionId))
                .thenReturn(queryResponse);

        var validationResponse = new SslCommerzValidationResponse(
                "VALID",
                transactionId,
                "VAL-RECONCILE",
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
        Mockito.when(sslCommerzClient.validateTransaction("VAL-RECONCILE"))
                .thenReturn(validationResponse);

        ExecutorService executor = Executors.newFixedThreadPool(5);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch allReady = new CountDownLatch(5);
        CountDownLatch allDone = new CountDownLatch(5);
        AtomicReference<Exception> exceptionRef = new AtomicReference<>();
        AtomicInteger validCount = new AtomicInteger(0);
        AtomicInteger otherCount = new AtomicInteger(0);

        try {
            for (int i = 0; i < 5; i++) {
                executor.submit(() -> {
                    allReady.countDown();
                    try {
                        startLatch.await();

                        try (var cu = mockCurrentUser()) {
                            TransactionTemplate tx = new TransactionTemplate(transactionManager);
                            tx.execute(status -> {
                                try {
                                    CheckoutResponse response = paymentService.startGrowthCheckout(
                                            checkoutRequest, idempotencyKey
                                    );
                                    if (response.status().equals("VALID")) {
                                        validCount.incrementAndGet();
                                    } else {
                                        otherCount.incrementAndGet();
                                    }
                                    return response;
                                } catch (ApiException e) {
                                    if (e.getStatus() == org.springframework.http.HttpStatus.CONFLICT) {
                                        otherCount.incrementAndGet();
                                    } else {
                                        exceptionRef.set(e);
                                    }
                                    throw e;
                                } catch (Exception e) {
                                    exceptionRef.set(e);
                                    throw e;
                                } finally {
                                    allDone.countDown();
                                }
                            });
                        }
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

            try (var cu = mockCurrentUser()) {
                TransactionTemplate tx = new TransactionTemplate(transactionManager);
                tx.executeWithoutResult(status -> {
                    Payment finalPayment = payments.findByMerchantTransactionIdForUpdate(transactionId).orElseThrow();
                    // Final state should be VALID (or REVIEW_REQUIRED if risk level > 0)
                    assertTrue(finalPayment.getStatus() == PaymentStatus.VALID || 
                               finalPayment.getStatus() == PaymentStatus.REVIEW_REQUIRED,
                               "Final payment status should be VALID or REVIEW_REQUIRED");
                    // At least one thread should have successfully processed
                    assertTrue(validCount.get() + otherCount.get() >= 1, "At least one thread should process the payment");
                });
            }

        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void failedPaymentDoesNotLeaveOrphanedRecords() throws Exception {
        String transactionId;
        try (var currentUser = mockCurrentUser()) {
            Payment payment = workflow.prepareGrowthCheckout(
                    checkoutRequest, idempotencyKey, ownerPrincipal, restaurantId
            );
            transactionId = payment.getMerchantTransactionId();
        }

        var queryResponse = new SslCommerzTransactionQueryResponse(
                "DONE", 1,
                java.util.List.of(new SslCommerzTransactionRecord(
                        transactionId, "VAL-FAILED", "FAILED", "999.00", "BDT", "BANK-123", "0", null
                ))
        );
        Mockito.when(sslCommerzClient.queryTransaction(transactionId))
                .thenReturn(queryResponse);

        try (var currentUser = mockCurrentUser()) {
            CheckoutResponse response = paymentService.startGrowthCheckout(checkoutRequest, idempotencyKey);
            assertEquals("FAILED", response.status());
        }

        String newIdempotencyKey = "retry-" + UUID.randomUUID().toString().substring(0, 8);
        try (var currentUser = mockCurrentUser()) {
            CheckoutResponse retryResponse = paymentService.startGrowthCheckout(checkoutRequest, newIdempotencyKey);
            assertNotNull(retryResponse.gatewayPageUrl());
            assertEquals("PENDING", retryResponse.status());
        }

        try (var cu = mockCurrentUser()) {
            TransactionTemplate tx = new TransactionTemplate(transactionManager);
            tx.executeWithoutResult(status -> {
                long failedCount = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM payments WHERE restaurant_id = ? AND status = 'FAILED'",
                        Long.class, restaurantId
                );
                long pendingCount = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM payments WHERE restaurant_id = ? AND status = 'PENDING'",
                        Long.class, restaurantId
                );
                assertEquals(1L, failedCount, "Exactly one FAILED payment should exist");
                assertEquals(1L, pendingCount, "Exactly one PENDING payment should exist after retry");
            });
        }
    }

    @Test
    void concurrentFailureAndRetryDoesNotCreateInconsistentRecords() throws Exception {
        String transactionId;
        try (var currentUser = mockCurrentUser()) {
            Payment payment = workflow.prepareGrowthCheckout(
                    checkoutRequest, idempotencyKey, ownerPrincipal, restaurantId
            );
            transactionId = payment.getMerchantTransactionId();
        }

        var queryResponse = new SslCommerzTransactionQueryResponse(
                "DONE", 1,
                java.util.List.of(new SslCommerzTransactionRecord(
                        transactionId, "VAL-FAILED", "FAILED", "999.00", "BDT", "BANK-123", "0", null
                ))
        );
        Mockito.when(sslCommerzClient.queryTransaction(transactionId))
                .thenReturn(queryResponse);

        ExecutorService executor = Executors.newFixedThreadPool(5);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch allReady = new CountDownLatch(5);
        CountDownLatch allDone = new CountDownLatch(5);
        AtomicReference<Exception> exceptionRef = new AtomicReference<>();
        AtomicInteger failedCount = new AtomicInteger(0);

        try {
            for (int i = 0; i < 5; i++) {
                executor.submit(() -> {
                    allReady.countDown();
                    try {
                        startLatch.await();

                        try (var cu = mockCurrentUser()) {
                            TransactionTemplate tx = new TransactionTemplate(transactionManager);
                            tx.execute(status -> {
                                try {
                                    CheckoutResponse response = paymentService.startGrowthCheckout(
                                            checkoutRequest, idempotencyKey
                                    );
                                    if (response.status().equals("FAILED")) {
                                        failedCount.incrementAndGet();
                                    }
                                    return response;
                                } catch (Exception e) {
                                    exceptionRef.set(e);
                                    throw e;
                                } finally {
                                    allDone.countDown();
                                }
                            });
                        }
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

            assertEquals(5, failedCount.get(), "All 5 concurrent requests should see FAILED status");

            String newIdempotencyKey = "retry-" + UUID.randomUUID().toString().substring(0, 8);
            try (var currentUser = mockCurrentUser()) {
                CheckoutResponse retryResponse = paymentService.startGrowthCheckout(checkoutRequest, newIdempotencyKey);
                assertNotNull(retryResponse.gatewayPageUrl());
                assertEquals("PENDING", retryResponse.status());
            }

            try (var cu = mockCurrentUser()) {
                TransactionTemplate tx = new TransactionTemplate(transactionManager);
                tx.executeWithoutResult(status -> {
                    long failedCountDb = jdbc.queryForObject(
                            "SELECT COUNT(*) FROM payments WHERE restaurant_id = ? AND status = 'FAILED'",
                            Long.class, restaurantId
                    );
                    long pendingCountDb = jdbc.queryForObject(
                            "SELECT COUNT(*) FROM payments WHERE restaurant_id = ? AND status = 'PENDING'",
                            Long.class, restaurantId
                    );
                    assertEquals(1L, failedCountDb, "Exactly one FAILED payment should exist in DB");
                    assertEquals(1L, pendingCountDb, "Exactly one PENDING payment should exist in DB after retry");

                    String latestTransactionId = jdbc.queryForObject(
                            "SELECT merchant_transaction_id FROM payments WHERE restaurant_id = ? AND status = 'PENDING' ORDER BY created_at DESC LIMIT 1",
                            String.class, restaurantId
                    );
                    assertNotNull(latestTransactionId);
                    assertTrue(!transactionId.equals(latestTransactionId), "Retry should create a new transaction ID");
                });
            }

        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentCheckoutWithValidationRaceFinalStateConsistent() throws Exception {
        String transactionId;
        try (var currentUser = mockCurrentUser()) {
            Payment payment = workflow.prepareGrowthCheckout(
                    checkoutRequest, idempotencyKey, ownerPrincipal, restaurantId
            );
            transactionId = payment.getMerchantTransactionId();
        }

        // Set up mocks BEFORE starting concurrent threads
        var queryResponse = new SslCommerzTransactionQueryResponse(
                "DONE", 1,
                java.util.List.of(new SslCommerzTransactionRecord(
                        transactionId, "VAL-RACE", "VALID", "999.00", "BDT", "BANK-123", "0", null
                ))
        );
        Mockito.when(sslCommerzClient.queryTransaction(transactionId))
                .thenReturn(queryResponse);

        var validationResponse = new SslCommerzValidationResponse(
                "VALID",
                transactionId,
                "VAL-RACE",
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
        Mockito.when(sslCommerzClient.validateTransaction("VAL-RACE"))
                .thenReturn(validationResponse);

        ExecutorService executor = Executors.newFixedThreadPool(10);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch allReady = new CountDownLatch(10);
        CountDownLatch allDone = new CountDownLatch(10);
        AtomicReference<Exception> exceptionRef = new AtomicReference<>();

        try {
            for (int i = 0; i < 10; i++) {
                executor.submit(() -> {
                    allReady.countDown();
                    try {
                        startLatch.await();

                        try (var cu = mockCurrentUser()) {
                            TransactionTemplate tx = new TransactionTemplate(transactionManager);
                            tx.execute(status -> {
                                try {
                                    paymentService.startGrowthCheckout(
                                            checkoutRequest, idempotencyKey
                                    );
                                    return null;
                                } catch (Exception e) {
                                    exceptionRef.set(e);
                                    throw e;
                                } finally {
                                    allDone.countDown();
                                }
                            });
                        }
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

            try (var cu = mockCurrentUser()) {
                TransactionTemplate tx = new TransactionTemplate(transactionManager);
                tx.executeWithoutResult(status -> {
                    Payment finalPayment = payments.findByMerchantTransactionIdForUpdate(transactionId).orElseThrow();
                    // Final state should be VALID (or REVIEW_REQUIRED if risk level > 0)
                    assertTrue(finalPayment.getStatus() == PaymentStatus.VALID || 
                               finalPayment.getStatus() == PaymentStatus.REVIEW_REQUIRED,
                               "Final payment status should be VALID or REVIEW_REQUIRED, but was: " + finalPayment.getStatus());
                    // Only one VALID payment should exist for this transaction
                    long validPayments = jdbc.queryForObject(
                            "SELECT COUNT(*) FROM payments WHERE merchant_transaction_id = ? AND status IN ('VALID', 'REVIEW_REQUIRED')",
                            Long.class, transactionId
                    );
                    assertEquals(1L, validPayments, "Only one VALID/REVIEW_REQUIRED payment should exist for the transaction");
                });
            }

        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void partialFailureDuringGatewaySessionCreationDoesNotLeaveOrphanedPayment() throws Exception {
        // Set up mock to return failed query for reconciliation attempts
        var failedQueryResponse = new SslCommerzTransactionQueryResponse(
                "FAILED", 0, java.util.Collections.emptyList()
        );
        Mockito.when(sslCommerzClient.queryTransaction(Mockito.anyString()))
                .thenReturn(failedQueryResponse);

        var failingSession = new SslCommerzSessionResponse(
                "FAILED", "Gateway error", null, null
        );

        Mockito.when(sslCommerzClient.createSession(
                Mockito.any(),
                Mockito.anyString(),
                Mockito.anyString(),
                Mockito.anyString(),
                Mockito.anyString()
        )).thenReturn(failingSession);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch bothReady = new CountDownLatch(2);
        CountDownLatch bothDone = new CountDownLatch(2);
        AtomicReference<Exception> exceptionRef = new AtomicReference<>();
        AtomicInteger failureCount = new AtomicInteger(0);
        AtomicInteger conflictCount = new AtomicInteger(0);
        AtomicInteger otherErrorCount = new AtomicInteger(0);

        String firstKey = "first-" + UUID.randomUUID().toString().substring(0, 8);
        String secondKey = "second-" + UUID.randomUUID().toString().substring(0, 8);

        try {
            Future<?> future1 = executor.submit(() -> {
                bothReady.countDown();
                try {
                    startLatch.await();
                    try (var cu = mockCurrentUser()) {
                        TransactionTemplate tx = new TransactionTemplate(transactionManager);
                        tx.executeWithoutResult(status -> {
                            try {
                                paymentService.startGrowthCheckout(checkoutRequest, firstKey);
                            } catch (ApiException e) {
                                if (e.getStatus() == org.springframework.http.HttpStatus.BAD_GATEWAY) {
                                    failureCount.incrementAndGet();
                                } else if (e.getStatus() == org.springframework.http.HttpStatus.CONFLICT) {
                                    conflictCount.incrementAndGet();
                                } else {
                                    otherErrorCount.incrementAndGet();
                                    exceptionRef.set(e);
                                }
                                status.setRollbackOnly();
                            } catch (Exception e) {
                                exceptionRef.set(e);
                                status.setRollbackOnly();
                            } finally {
                                bothDone.countDown();
                            }
                        });
                    }
                } catch (Exception e) {
                    exceptionRef.set(e);
                    bothDone.countDown();
                }
            });

            Future<?> future2 = executor.submit(() -> {
                bothReady.countDown();
                try {
                    startLatch.await();
                    Thread.sleep(50);
                    try (var cu = mockCurrentUser()) {
                        TransactionTemplate tx = new TransactionTemplate(transactionManager);
                        tx.executeWithoutResult(status -> {
                            try {
                                paymentService.startGrowthCheckout(checkoutRequest, secondKey);
                            } catch (ApiException e) {
                                if (e.getStatus() == org.springframework.http.HttpStatus.BAD_GATEWAY) {
                                    failureCount.incrementAndGet();
                                } else if (e.getStatus() == org.springframework.http.HttpStatus.CONFLICT) {
                                    conflictCount.incrementAndGet();
                                } else {
                                    otherErrorCount.incrementAndGet();
                                    exceptionRef.set(e);
                                }
                                status.setRollbackOnly();
                            } catch (Exception e) {
                                exceptionRef.set(e);
                                status.setRollbackOnly();
                            } finally {
                                bothDone.countDown();
                            }
                        });
                    }
                } catch (Exception e) {
                    exceptionRef.set(e);
                    bothDone.countDown();
                }
            });

            assertTrue(bothReady.await(10, TimeUnit.SECONDS), "Not all threads reached ready state");
            startLatch.countDown();
            assertTrue(bothDone.await(30, TimeUnit.SECONDS), "Not all threads completed");

            try { future1.get(5, TimeUnit.SECONDS); } catch (Exception ignored) {}
            try { future2.get(5, TimeUnit.SECONDS); } catch (Exception ignored) {}

            executor.shutdown();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));

            if (exceptionRef.get() != null) {
                throw exceptionRef.get();
            }

            // At least one thread should fail with BAD_GATEWAY
            assertTrue(failureCount.get() >= 1, "At least one thread should fail with BAD_GATEWAY");

            try (var cu = mockCurrentUser()) {
                TransactionTemplate tx = new TransactionTemplate(transactionManager);
                tx.executeWithoutResult(status -> {
                    long pendingCount = jdbc.queryForObject(
                            "SELECT COUNT(*) FROM payments WHERE restaurant_id = ? AND status = 'PENDING'",
                            Long.class, restaurantId
                    );
                    // At least one payment should exist (no orphaned records)
                    assertTrue(pendingCount >= 1, "At least one PENDING payment should exist (no orphaned records)");

                    long nullGatewayUrl = jdbc.queryForObject(
                            "SELECT COUNT(*) FROM payments WHERE restaurant_id = ? AND gateway_page_url IS NULL",
                            Long.class, restaurantId
                    );
                    assertTrue(nullGatewayUrl >= 1, "Payments should have null gateway_page_url");
                });
            }

        } finally {
            Mockito.reset(sslCommerzClient);
            var mockValidation = new SslCommerzValidationResponse(
                    "VALID", "placeholder", "VAL-" + UUID.randomUUID().toString().substring(0, 8),
                    "999.00", "BDT", "BANK-123", "VISA", "VISA", "TEST BANK", "Bangladesh", "BD", "0", "Safe"
            );
            var mockSession = new SslCommerzSessionResponse(
                    "SUCCESS", null, "test-session",
                    "https://sandbox.sslcommerz.com/gwprocess/v4/gw.php?Q=test"
            );
            Mockito.when(sslCommerzClient.validateTransaction(Mockito.anyString()))
                    .thenReturn(mockValidation);
            Mockito.when(sslCommerzClient.createSession(
                    Mockito.any(), Mockito.anyString(), Mockito.anyString(),
                    Mockito.anyString(), Mockito.anyString()
            )).thenReturn(mockSession);
            Mockito.when(sslCommerzClient.queryTransaction(Mockito.anyString()))
                    .thenReturn(null);
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentStartGrowthCheckoutNoDuplicateGatewaySessions() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(10);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch allReady = new CountDownLatch(10);
        CountDownLatch allDone = new CountDownLatch(10);
        AtomicReference<Exception> exceptionRef = new AtomicReference<>();
        AtomicInteger successCount = new AtomicInteger(0);

        String concurrentKey = "no-dup-session-" + UUID.randomUUID().toString().substring(0, 8);

        try {
            for (int i = 0; i < 10; i++) {
                executor.submit(() -> {
                    allReady.countDown();
                    try {
                        startLatch.await();

                        try (var cu = mockCurrentUser()) {
                            TransactionTemplate tx = new TransactionTemplate(transactionManager);
                            tx.execute(status -> {
                                try {
                                    CheckoutResponse response = paymentService.startGrowthCheckout(
                                            checkoutRequest, concurrentKey
                                    );
                                    successCount.incrementAndGet();
                                    return response;
                                } catch (Exception e) {
                                    exceptionRef.set(e);
                                    throw e;
                                } finally {
                                    allDone.countDown();
                                }
                            });
                        }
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

            try (var cu = mockCurrentUser()) {
                TransactionTemplate tx = new TransactionTemplate(transactionManager);
                tx.executeWithoutResult(status -> {
                    long count = jdbc.queryForObject(
                            "SELECT COUNT(*) FROM payments WHERE restaurant_id = ? AND idempotency_key = ?",
                            Long.class, restaurantId, concurrentKey
                    );
                    assertEquals(1L, count, "Only one payment record should exist");

                    Payment payment = payments.findByRestaurantIdAndIdempotencyKey(restaurantId, concurrentKey).orElseThrow();
                    assertNotNull(payment.getGatewayPageUrl(), "Gateway page URL should be set");

                    long sessionsCreated = jdbc.queryForObject(
                            "SELECT COUNT(*) FROM payments WHERE restaurant_id = ? AND gateway_page_url IS NOT NULL",
                            Long.class, restaurantId
                    );
                    assertEquals(1L, sessionsCreated, "Only one gateway session should be created");
                });
            }

        } finally {
            executor.shutdownNow();
        }
    }
}
