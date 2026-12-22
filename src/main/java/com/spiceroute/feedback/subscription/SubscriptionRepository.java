
package com.spiceroute.feedback.subscription;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.spiceroute.feedback.domain.Subscription;
import com.spiceroute.feedback.domain.SubscriptionStatus;

import jakarta.persistence.LockModeType;

public interface SubscriptionRepository
        extends JpaRepository<Subscription, UUID> {

    Optional<Subscription> findByRestaurantId(UUID restaurantId);

    /**
     * Locks the restaurant's subscription row until the current transaction
     * completes. Used to serialize subscription-limit checks and resource
     * creation for the same restaurant.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT s
            FROM Subscription s
            WHERE s.restaurantId = :restaurantId
            """)
    Optional<Subscription> findByRestaurantIdForUpdate(
            @Param("restaurantId") UUID restaurantId
    );

    Optional<Subscription> findByRestaurantIdAndStatus(
            UUID restaurantId,
            SubscriptionStatus status
    );

    List<Subscription> findByStatusAndTrialEndsAtBefore(
            SubscriptionStatus status,
            Instant instant
    );

    boolean existsByRestaurantId(UUID restaurantId);
}
