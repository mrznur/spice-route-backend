
package com.spiceroute.feedback.subscription;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.spiceroute.feedback.repository.SubscriptionRepository;

@SpringBootTest
@ActiveProfiles("test")
class SubscriptionRepositoryConcurrencyIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private SubscriptionRepository subscriptions;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void secondTransactionWaitsUntilFirstTransactionReleasesSubscriptionLock()
            throws Exception {

        UUID restaurantId = UUID.randomUUID();
        String slug = "lock-test-" + restaurantId;

        ExecutorService executor = Executors.newFixedThreadPool(2);

        CountDownLatch firstLockAcquired = new CountDownLatch(1);
        CountDownLatch releaseFirstTransaction = new CountDownLatch(1);
        CountDownLatch secondAttemptStarted = new CountDownLatch(1);
        CountDownLatch secondLockAcquired = new CountDownLatch(1);

        try {
            jdbc.update(
                    """
                    INSERT INTO restaurants (id, name, slug, status)
                    VALUES (?, ?, ?, 'ACTIVE')
                    """,
                    restaurantId,
                    "Concurrency Test Restaurant",
                    slug
            );

            UUID starterPlanId = jdbc.queryForObject(
                    """
                    SELECT id
                    FROM subscription_plans
                    WHERE code = 'STARTER'
                    """,
                    UUID.class
            );

            assertNotNull(starterPlanId);

            jdbc.update(
                    """
                    INSERT INTO subscriptions
                        (restaurant_id, plan_id, status)
                    VALUES (?, ?, 'ACTIVE')
                    """,
                    restaurantId,
                    starterPlanId
            );

            Future<?> firstTransaction = executor.submit(() -> {
                TransactionTemplate transaction =
                        new TransactionTemplate(transactionManager);

                transaction.executeWithoutResult(status -> {
                    assertTrue(
                            subscriptions.findByRestaurantIdForUpdate(restaurantId)
                                    .isPresent()
                    );

                    firstLockAcquired.countDown();
                    await(releaseFirstTransaction);
                });
            });

            assertTrue(
                    firstLockAcquired.await(5, TimeUnit.SECONDS),
                    "First transaction did not acquire the subscription lock"
            );

            Future<?> secondTransaction = executor.submit(() -> {
                TransactionTemplate transaction =
                        new TransactionTemplate(transactionManager);

                transaction.executeWithoutResult(status -> {
                    secondAttemptStarted.countDown();

                    assertTrue(
                            subscriptions.findByRestaurantIdForUpdate(restaurantId)
                                    .isPresent()
                    );

                    secondLockAcquired.countDown();
                });
            });

            assertTrue(
                    secondAttemptStarted.await(5, TimeUnit.SECONDS),
                    "Second transaction did not start its lock attempt"
            );

            assertFalse(
                    secondLockAcquired.await(300, TimeUnit.MILLISECONDS),
                    "Second transaction acquired the lock while the first held it"
            );

            assertFalse(
                    secondTransaction.isDone(),
                    "Second transaction completed unexpectedly instead of waiting"
            );

            releaseFirstTransaction.countDown();

            assertTrue(
                    secondLockAcquired.await(5, TimeUnit.SECONDS),
                    "Second transaction did not acquire the lock after the first committed"
            );

            firstTransaction.get(5, TimeUnit.SECONDS);
            secondTransaction.get(5, TimeUnit.SECONDS);

        } finally {
            releaseFirstTransaction.countDown();
            executor.shutdown();

            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                executor.shutdownNow();
                executor.awaitTermination(5, TimeUnit.SECONDS);
            }

            jdbc.update(
                    "DELETE FROM restaurants WHERE id = ?",
                    restaurantId
            );
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new AssertionError(
                        "Timed out waiting for transaction release"
                );
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError(
                    "Transaction was interrupted",
                    exception
            );
        }
    }
}
