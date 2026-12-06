
package com.spiceroute.feedback.subscription;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Subscription;
import com.spiceroute.feedback.domain.SubscriptionPlan;
import com.spiceroute.feedback.domain.SubscriptionStatus;
import com.spiceroute.feedback.repository.BranchRepository;
import com.spiceroute.feedback.repository.DiningTableRepository;
import com.spiceroute.feedback.repository.SubscriptionPlanRepository;
import com.spiceroute.feedback.repository.SubscriptionRepository;
import com.spiceroute.feedback.repository.UserRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SubscriptionLifecycleLimitTest {

    private SubscriptionRepository subscriptions;
    private SubscriptionPlanRepository plans;
    private BranchRepository branches;
    private DiningTableRepository tables;
    private UserRepository users;

    private SubscriptionLimitService service;

    private final UUID restaurantId = UUID.randomUUID();
    private final UUID growthId = UUID.randomUUID();
    private final UUID starterId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        subscriptions = mock(SubscriptionRepository.class);
        plans = mock(SubscriptionPlanRepository.class);
        branches = mock(BranchRepository.class);
        tables = mock(DiningTableRepository.class);
        users = mock(UserRepository.class);

        service = new SubscriptionLimitService(
                subscriptions,
                plans,
                branches,
                tables,
                users
        );
    }

    @Test
    void expiredTrialFallsBackToStarterBeforeResourceLimitCheck() {
        Subscription subscription = new Subscription();
        subscription.setRestaurantId(restaurantId);
        subscription.setPlanId(growthId);
        subscription.setStatus(SubscriptionStatus.TRIALING);

        Instant trialStartedAt = Instant.now().minusSeconds(20L * 86400);
        subscription.setTrialStartedAt(trialStartedAt);
        subscription.setTrialEndsAt(Instant.now().minusSeconds(60));

        SubscriptionPlan starter = mock(SubscriptionPlan.class);
        when(starter.getId()).thenReturn(starterId);
        when(starter.getName()).thenReturn("Starter");
        when(starter.getMaxBranches()).thenReturn(1);
        when(starter.isActive()).thenReturn(true);

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(subscription));

        when(plans.findByCodeAndActiveTrue("STARTER"))
                .thenReturn(Optional.of(starter));

        when(plans.findById(starterId))
                .thenReturn(Optional.of(starter));

        when(branches.countByRestaurantIdAndActiveTrue(restaurantId))
                .thenReturn(1L);

        when(subscriptions.save(subscription))
                .thenReturn(subscription);

        assertThrows(
                ApiException.class,
                () -> service.requireCanAddBranch(restaurantId)
        );

        assertEquals(SubscriptionStatus.ACTIVE, subscription.getStatus());
        assertEquals(starterId, subscription.getPlanId());
        assertEquals(trialStartedAt, subscription.getTrialStartedAt());
        assertFalse(subscription.isCancelAtPeriodEnd());

        verify(subscriptions).findByRestaurantIdForUpdate(restaurantId);
        verify(subscriptions).save(subscription);
        verify(branches).countByRestaurantIdAndActiveTrue(restaurantId);
    }

    @Test
    void grandfatheredSubscriptionDoesNotGetDowngraded() {
        Subscription subscription = new Subscription();
        subscription.setRestaurantId(restaurantId);
        subscription.setPlanId(growthId);
        subscription.setStatus(SubscriptionStatus.ACTIVE);
        subscription.setGrandfathered(true);
        subscription.setCancelAtPeriodEnd(true);
        subscription.setCurrentPeriodEnd(Instant.now().minusSeconds(60));

        SubscriptionPlan legacy = new SubscriptionPlan();
        legacy.setName("Legacy");
        legacy.setMaxBranches(null);
        legacy.setActive(true);

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(subscription));

        when(plans.findById(growthId))
                .thenReturn(Optional.of(legacy));

        assertDoesNotThrow(
                () -> service.requireCanAddBranch(restaurantId)
        );

        assertEquals(growthId, subscription.getPlanId());
        assertTrue(subscription.isGrandfathered());

        verify(subscriptions).findByRestaurantIdForUpdate(restaurantId);
        verify(plans, never()).findByCodeAndActiveTrue("STARTER");
        verify(subscriptions, never()).save(any());
        verifyNoInteractions(branches);
    }
}
