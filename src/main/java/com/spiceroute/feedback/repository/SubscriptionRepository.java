package com.spiceroute.feedback.repository;

import com.spiceroute.feedback.domain.Subscription;
import com.spiceroute.feedback.domain.SubscriptionStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SubscriptionRepository
        extends JpaRepository<Subscription, UUID> {

    Optional<Subscription> findByRestaurantId(UUID restaurantId);

    Optional<Subscription> findByRestaurantIdAndStatus(
            UUID restaurantId, SubscriptionStatus status);

    List<Subscription> findByStatusAndTrialEndsAtBefore(
            SubscriptionStatus status, java.time.Instant instant);

    boolean existsByRestaurantId(UUID restaurantId);
}
