
package com.spiceroute.feedback.subscription;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Subscription;
import com.spiceroute.feedback.domain.SubscriptionPlan;
import com.spiceroute.feedback.domain.SubscriptionStatus;
import com.spiceroute.feedback.repository.SubscriptionPlanRepository;
import com.spiceroute.feedback.repository.SubscriptionRepository;
import com.spiceroute.feedback.repository.BranchRepository;
import com.spiceroute.feedback.repository.DiningTableRepository;
import com.spiceroute.feedback.repository.UserRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SubscriptionServiceTest {

    private SubscriptionPlanRepository plans;
    private SubscriptionRepository subscriptions;
    private BranchRepository branches;
    private DiningTableRepository tables;
    private UserRepository users;
    private SubscriptionService service;

    @BeforeEach
    void setUp() {
        plans = mock(SubscriptionPlanRepository.class);
        subscriptions = mock(SubscriptionRepository.class);
        branches = mock(BranchRepository.class);
        tables = mock(DiningTableRepository.class);
        users = mock(UserRepository.class);
        service = new SubscriptionService(
                plans, subscriptions, branches, tables, users
        );
    }

    private SubscriptionPlan mockPlan(
            UUID id,
            String code,
            int trialDays
    ) {
        SubscriptionPlan plan = mock(SubscriptionPlan.class);

        when(plan.getId()).thenReturn(id);
        when(plan.getCode()).thenReturn(code);
        when(plan.getName()).thenReturn(code);
        when(plan.getTrialDays()).thenReturn(trialDays);
        when(plan.isActive()).thenReturn(true);

        return plan;
    }

    private Subscription subscription(
            UUID restaurantId,
            UUID planId,
            SubscriptionStatus status
    ) {
        Subscription subscription = new Subscription();
        subscription.setRestaurantId(restaurantId);
        subscription.setPlanId(planId);
        subscription.setStatus(status);
        subscription.setGrandfathered(false);
        return subscription;
    }

    @Test
    void createsActiveNonGrandfatheredStarterSubscription() {
        UUID restaurantId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();

        SubscriptionPlan starter = mockPlan(planId, "STARTER", 0);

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

        Subscription existing = subscription(
                restaurantId,
                UUID.randomUUID(),
                SubscriptionStatus.ACTIVE
        );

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

    @Test
    void returnsOnlyPublicActivePlans() {
        SubscriptionPlan starter =
                mockPlan(UUID.randomUUID(), "STARTER", 0);
        SubscriptionPlan growth =
                mockPlan(UUID.randomUUID(), "GROWTH", 14);

        when(plans.findByPublicPlanTrueAndActiveTrueOrderByMonthlyPriceBdtAsc())
                .thenReturn(List.of(starter, growth));

        List<SubscriptionPlanResponse> result = service.getPublicPlans();

        assertEquals(2, result.size());
        assertEquals("STARTER", result.get(0).code());
        assertEquals("GROWTH", result.get(1).code());
    }

    @Test
    void startsGrowthTrialForEligibleStarterSubscription() {
        UUID restaurantId = UUID.randomUUID();
        UUID starterId = UUID.randomUUID();
        UUID growthId = UUID.randomUUID();

        Subscription existing = subscription(
                restaurantId,
                starterId,
                SubscriptionStatus.ACTIVE
        );

        SubscriptionPlan starter =
                mockPlan(starterId, "STARTER", 0);
        SubscriptionPlan growth =
                mockPlan(growthId, "GROWTH", 14);

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(existing));
        when(plans.findById(starterId))
                .thenReturn(Optional.of(starter));
        when(plans.findByCodeAndActiveTrue("GROWTH"))
                .thenReturn(Optional.of(growth));
        when(subscriptions.save(any(Subscription.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SubscriptionResponse result =
                service.startGrowthTrial(restaurantId);

        assertEquals(SubscriptionStatus.TRIALING, result.status());
        assertEquals(growthId, existing.getPlanId());
        assertNotNull(result.trialStartedAt());
        assertNotNull(result.trialEndsAt());
        assertTrue(result.trialEndsAt().isAfter(result.trialStartedAt()));
        assertEquals("GROWTH", result.plan().code());

        verify(subscriptions).save(existing);
    }

    @Test
    void preventsStartingGrowthTrialMoreThanOnce() {
        UUID restaurantId = UUID.randomUUID();
        UUID starterId = UUID.randomUUID();

        Subscription existing = subscription(
                restaurantId,
                starterId,
                SubscriptionStatus.ACTIVE
        );
        existing.setTrialStartedAt(Instant.now().minusSeconds(86400));

        SubscriptionPlan starter =
                mockPlan(starterId, "STARTER", 0);

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(existing));
        when(plans.findById(starterId))
                .thenReturn(Optional.of(starter));

        assertThrows(
                ApiException.class,
                () -> service.startGrowthTrial(restaurantId)
        );

        verify(subscriptions, never()).save(any());
    }

    @Test
    void grandfatheredSubscriptionCannotStartGrowthTrial() {
        UUID restaurantId = UUID.randomUUID();

        Subscription existing = subscription(
                restaurantId,
                UUID.randomUUID(),
                SubscriptionStatus.ACTIVE
        );
        existing.setGrandfathered(true);

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(existing));

        assertThrows(
                ApiException.class,
                () -> service.startGrowthTrial(restaurantId)
        );

        verifyNoInteractions(plans);
        verify(subscriptions, never()).save(any());
    }

    @Test
    void expiredTrialAutomaticallyReturnsToStarter() {
        UUID restaurantId = UUID.randomUUID();
        UUID growthId = UUID.randomUUID();
        UUID starterId = UUID.randomUUID();

        Subscription existing = subscription(
                restaurantId,
                growthId,
                SubscriptionStatus.TRIALING
        );
        Instant trialStarted = Instant.now().minusSeconds(20L * 86400);
        existing.setTrialStartedAt(trialStarted);
        existing.setTrialEndsAt(Instant.now().minusSeconds(60));

        SubscriptionPlan starter =
                mockPlan(starterId, "STARTER", 0);
        SubscriptionPlan growth =
                mockPlan(growthId, "GROWTH", 14);

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(existing));
        when(plans.findByCodeAndActiveTrue("STARTER"))
                .thenReturn(Optional.of(starter));
        when(plans.findById(growthId))
                .thenReturn(Optional.of(growth));
        when(plans.findById(starterId))
                .thenReturn(Optional.of(starter));
        when(subscriptions.save(any(Subscription.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SubscriptionResponse result =
                service.getCurrentSubscription(restaurantId);

        assertEquals(SubscriptionStatus.ACTIVE, result.status());
        assertEquals(starterId, existing.getPlanId());
        assertEquals("STARTER", result.plan().code());
        assertEquals(trialStarted, result.trialStartedAt());
        assertFalse(result.cancelAtPeriodEnd());

        verify(subscriptions).save(existing);
    }

    @Test
    void cancellingGrowthTrialImmediatelyReturnsToStarter() {
        UUID restaurantId = UUID.randomUUID();
        UUID growthId = UUID.randomUUID();
        UUID starterId = UUID.randomUUID();

        Subscription existing = subscription(
                restaurantId,
                growthId,
                SubscriptionStatus.TRIALING
        );
        existing.setTrialStartedAt(Instant.now());
        existing.setTrialEndsAt(Instant.now().plusSeconds(86400));

        SubscriptionPlan growth =
                mockPlan(growthId, "GROWTH", 14);
        SubscriptionPlan starter =
                mockPlan(starterId, "STARTER", 0);

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(existing));
        when(plans.findById(growthId))
                .thenReturn(Optional.of(growth));
        when(plans.findByCodeAndActiveTrue("STARTER"))
                .thenReturn(Optional.of(starter));
        when(subscriptions.save(any(Subscription.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SubscriptionResponse result =
                service.cancelSubscription(restaurantId);

        assertEquals(SubscriptionStatus.ACTIVE, result.status());
        assertEquals(starterId, existing.getPlanId());
        assertEquals("STARTER", result.plan().code());
        assertNotNull(result.cancelledAt());
        assertFalse(result.cancelAtPeriodEnd());
        assertNotNull(result.trialStartedAt());
    }

    @Test
    void paidCancellationIsScheduledAtBillingPeriodEnd() {
        UUID restaurantId = UUID.randomUUID();
        UUID growthId = UUID.randomUUID();

        Subscription existing = subscription(
                restaurantId,
                growthId,
                SubscriptionStatus.ACTIVE
        );
        Instant periodEnd = Instant.now().plusSeconds(86400);
        existing.setCurrentPeriodEnd(periodEnd);

        SubscriptionPlan growth =
                mockPlan(growthId, "GROWTH", 14);

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(existing));
        when(plans.findById(growthId))
                .thenReturn(Optional.of(growth));
        when(subscriptions.save(any(Subscription.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SubscriptionResponse result =
                service.cancelSubscription(restaurantId);

        assertEquals(SubscriptionStatus.ACTIVE, result.status());
        assertTrue(result.cancelAtPeriodEnd());
        assertEquals(periodEnd, result.currentPeriodEnd());
        assertEquals(growthId, existing.getPlanId());

        verify(subscriptions).save(existing);
    }

    @Test
    void paidCancellationDueAtPeriodEndReturnsToStarter() {
        UUID restaurantId = UUID.randomUUID();
        UUID growthId = UUID.randomUUID();
        UUID starterId = UUID.randomUUID();

        Subscription existing = subscription(
                restaurantId,
                growthId,
                SubscriptionStatus.ACTIVE
        );
        existing.setCurrentPeriodEnd(Instant.now().minusSeconds(60));
        existing.setCancelAtPeriodEnd(true);

        SubscriptionPlan starter =
                mockPlan(starterId, "STARTER", 0);
        SubscriptionPlan growth =
                mockPlan(growthId, "GROWTH", 14);

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(existing));
        when(plans.findById(growthId))
                .thenReturn(Optional.of(growth));
        when(plans.findByCodeAndActiveTrue("STARTER"))
                .thenReturn(Optional.of(starter));
        when(plans.findById(starterId))
                .thenReturn(Optional.of(starter));
        when(subscriptions.save(any(Subscription.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SubscriptionResponse result =
                service.getCurrentSubscription(restaurantId);

        assertEquals(SubscriptionStatus.ACTIVE, result.status());
        assertEquals(starterId, existing.getPlanId());
        assertEquals("STARTER", result.plan().code());
        assertFalse(result.cancelAtPeriodEnd());
        assertNull(result.currentPeriodEnd());

        verify(subscriptions).save(existing);
    }


    @Test
    void expiredPaidGrowthSubscriptionReturnsToStarterWithoutScheduledCancellation() {
        UUID restaurantId = UUID.randomUUID();
        UUID growthId = UUID.randomUUID();
        UUID starterId = UUID.randomUUID();

        Subscription existing = subscription(
                restaurantId,
                growthId,
                SubscriptionStatus.ACTIVE
        );
        existing.setCurrentPeriodEnd(Instant.now().minusSeconds(60));
        existing.setCancelAtPeriodEnd(false);

        SubscriptionPlan starter =
                mockPlan(starterId, "STARTER", 0);
        SubscriptionPlan growth =
                mockPlan(growthId, "GROWTH", 14);

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(existing));
        when(plans.findByCodeAndActiveTrue("STARTER"))
                .thenReturn(Optional.of(starter));
        when(plans.findById(starterId))
                .thenReturn(Optional.of(starter));
        when(plans.findById(growthId))
                .thenReturn(Optional.of(growth));
        when(subscriptions.save(any(Subscription.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SubscriptionResponse result =
                service.getCurrentSubscription(restaurantId);

        assertEquals(SubscriptionStatus.ACTIVE, result.status());
        assertEquals(starterId, existing.getPlanId());
        assertEquals("STARTER", result.plan().code());
        assertFalse(result.cancelAtPeriodEnd());
        assertNull(result.currentPeriodStart());
        assertNull(result.currentPeriodEnd());
        assertNotNull(result.cancelledAt());

        verify(subscriptions).save(existing);
    }

    @Test
    void grandfatheredSubscriptionCannotBeCancelled() {
        UUID restaurantId = UUID.randomUUID();

        Subscription existing = subscription(
                restaurantId,
                UUID.randomUUID(),
                SubscriptionStatus.ACTIVE
        );
        existing.setGrandfathered(true);

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(existing));

        assertThrows(
                ApiException.class,
                () -> service.cancelSubscription(restaurantId)
        );

        verifyNoInteractions(plans);
        verify(subscriptions, never()).save(any());
    }

        @Test
    void resumesPaidSubscriptionWithScheduledCancellation() {
        UUID restaurantId = UUID.randomUUID();
        UUID growthId = UUID.randomUUID();

        Subscription existing = subscription(
                restaurantId,
                growthId,
                SubscriptionStatus.ACTIVE
        );

        Instant periodStart = Instant.now().minusSeconds(86400);
        Instant periodEnd = Instant.now().plusSeconds(86400);

        existing.setCurrentPeriodStart(periodStart);
        existing.setCurrentPeriodEnd(periodEnd);
        existing.setCancelAtPeriodEnd(true);

        SubscriptionPlan growth =
                mockPlan(growthId, "GROWTH", 14);

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(existing));
        when(plans.findById(growthId))
                .thenReturn(Optional.of(growth));
        when(subscriptions.save(any(Subscription.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SubscriptionResponse result =
                service.resumeSubscription(restaurantId);

        assertEquals(SubscriptionStatus.ACTIVE, result.status());
        assertEquals("GROWTH", result.plan().code());
        assertFalse(result.cancelAtPeriodEnd());
        assertEquals(periodStart, result.currentPeriodStart());
        assertEquals(periodEnd, result.currentPeriodEnd());
        assertNull(result.cancelledAt());

        verify(subscriptions).save(existing);
    }

    @Test
    void cannotResumeSubscriptionWithoutScheduledCancellation() {
        UUID restaurantId = UUID.randomUUID();
        UUID growthId = UUID.randomUUID();

        Subscription existing = subscription(
                restaurantId,
                growthId,
                SubscriptionStatus.ACTIVE
        );
        existing.setCurrentPeriodEnd(Instant.now().plusSeconds(86400));

        SubscriptionPlan growth =
                mockPlan(growthId, "GROWTH", 14);

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(existing));
        when(plans.findById(growthId))
                .thenReturn(Optional.of(growth));

        assertThrows(
                ApiException.class,
                () -> service.resumeSubscription(restaurantId)
        );

        verify(subscriptions, never()).save(any());
    }

    @Test
    void cannotResumeGrandfatheredSubscription() {
        UUID restaurantId = UUID.randomUUID();

        Subscription existing = subscription(
                restaurantId,
                UUID.randomUUID(),
                SubscriptionStatus.ACTIVE
        );
        existing.setGrandfathered(true);
        existing.setCancelAtPeriodEnd(true);

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(existing));

        assertThrows(
                ApiException.class,
                () -> service.resumeSubscription(restaurantId)
        );

        verifyNoInteractions(plans);
        verify(subscriptions, never()).save(any());
    }

    @Test
    void cannotResumeAfterScheduledCancellationHasExpired() {
        UUID restaurantId = UUID.randomUUID();
        UUID growthId = UUID.randomUUID();
        UUID starterId = UUID.randomUUID();

        Subscription existing = subscription(
                restaurantId,
                growthId,
                SubscriptionStatus.ACTIVE
        );
        existing.setCancelAtPeriodEnd(true);
        existing.setCurrentPeriodEnd(Instant.now().minusSeconds(60));

        SubscriptionPlan starter =
                mockPlan(starterId, "STARTER", 0);
        SubscriptionPlan growth =
                mockPlan(growthId, "GROWTH", 14);

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(existing));
        when(plans.findByCodeAndActiveTrue("STARTER"))
                .thenReturn(Optional.of(starter));
        when(plans.findById(growthId))
                .thenReturn(Optional.of(growth));
        when(plans.findById(starterId))
                .thenReturn(Optional.of(starter));
        when(subscriptions.save(any(Subscription.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        assertThrows(
                ApiException.class,
                () -> service.resumeSubscription(restaurantId)
        );

        assertEquals(starterId, existing.getPlanId());
        assertFalse(existing.isCancelAtPeriodEnd());
        verify(subscriptions).save(existing);
    }
}
