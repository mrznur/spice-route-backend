package com.spiceroute.feedback.subscription;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Subscription;
import com.spiceroute.feedback.domain.SubscriptionPlan;
import com.spiceroute.feedback.domain.SubscriptionStatus;
import com.spiceroute.feedback.repository.SubscriptionPlanRepository;
import com.spiceroute.feedback.repository.SubscriptionRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SubscriptionServiceTest {

    private SubscriptionPlanRepository plans;
    private SubscriptionRepository subscriptions;
    private SubscriptionService service;

    @BeforeEach
    void setUp() {
        plans = mock(SubscriptionPlanRepository.class);
        subscriptions = mock(SubscriptionRepository.class);
        service = new SubscriptionService(plans, subscriptions);
    }

    @Test
    void createsActiveNonGrandfatheredStarterSubscription() {
        UUID restaurantId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();

        SubscriptionPlan starter = mock(SubscriptionPlan.class);
        when(starter.getId()).thenReturn(planId);
        when(subscriptions.existsByRestaurantId(restaurantId))
                .thenReturn(false);
        when(plans.findByCodeAndActiveTrue("STARTER"))
                .thenReturn(Optional.of(starter));
        when(subscriptions.save(any(Subscription.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Subscription result =
                service.createStarterSubscription(restaurantId);

        assertEquals(restaurantId, result.getRestaurantId());
        assertEquals(planId, result.getPlanId());
        assertEquals(SubscriptionStatus.ACTIVE, result.getStatus());
        assertFalse(result.isGrandfathered());

        verify(subscriptions).save(any(Subscription.class));
    }

    @Test
    void returnsExistingSubscriptionInsteadOfCreatingDuplicate() {
        UUID restaurantId = UUID.randomUUID();

        Subscription existing = new Subscription();
        existing.setRestaurantId(restaurantId);
        existing.setStatus(SubscriptionStatus.ACTIVE);

        when(subscriptions.existsByRestaurantId(restaurantId))
                .thenReturn(true);
        when(subscriptions.findByRestaurantId(restaurantId))
                .thenReturn(Optional.of(existing));

        Subscription result =
                service.createStarterSubscription(restaurantId);

        assertSame(existing, result);
        verify(subscriptions, never()).save(any());
        verifyNoInteractions(plans);
    }

    @Test
    void failsClearlyWhenStarterPlanIsMissing() {
        UUID restaurantId = UUID.randomUUID();

        when(subscriptions.existsByRestaurantId(restaurantId))
                .thenReturn(false);
        when(plans.findByCodeAndActiveTrue("STARTER"))
                .thenReturn(Optional.empty());

        assertThrows(
                ApiException.class,
                () -> service.createStarterSubscription(restaurantId)
        );

        verify(subscriptions, never()).save(any());
    }
}
