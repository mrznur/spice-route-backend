
package com.spiceroute.feedback.subscription;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Role;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SubscriptionLimitServiceTest {

    @Mock
    private SubscriptionRepository subscriptions;

    @Mock
    private SubscriptionPlanRepository plans;

    @Mock
    private BranchRepository branches;

    @Mock
    private DiningTableRepository tables;

    @Mock
    private UserRepository users;

    private SubscriptionLimitService service;

    private final UUID restaurantId = UUID.randomUUID();
    private final UUID planId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new SubscriptionLimitService(
                subscriptions, plans, branches, tables, users
        );
    }

    private SubscriptionPlan configurePlan(
            String name,
            Integer maxBranches,
            Integer maxTables,
            SubscriptionStatus status
    ) {
        Subscription subscription = new Subscription();
        subscription.setRestaurantId(restaurantId);
        subscription.setPlanId(planId);
        subscription.setStatus(status);

        SubscriptionPlan plan = new SubscriptionPlan();
        plan.setName(name);
        plan.setMaxBranches(maxBranches);
        plan.setMaxTables(maxTables);
        plan.setActive(true);

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(subscription));
        when(plans.findById(planId))
                .thenReturn(Optional.of(plan));

        return plan;
    }

    @Test
    void starterAllowsBranchWhenBelowLimit() {
        configurePlan("Starter", 1, 10, SubscriptionStatus.ACTIVE);
        when(branches.countByRestaurantIdAndActiveTrue(restaurantId))
                .thenReturn(0L);

        assertDoesNotThrow(() -> service.requireCanAddBranch(restaurantId));
    }

    @Test
    void starterBlocksSecondBranch() {
        configurePlan("Starter", 1, 10, SubscriptionStatus.ACTIVE);
        when(branches.countByRestaurantIdAndActiveTrue(restaurantId))
                .thenReturn(1L);

        assertThrows(
                ApiException.class,
                () -> service.requireCanAddBranch(restaurantId)
        );
    }

    @Test
    void starterAllowsTablesWithinLimit() {
        configurePlan("Starter", 1, 10, SubscriptionStatus.ACTIVE);
        when(tables.countByRestaurantIdAndActiveTrue(restaurantId))
                .thenReturn(8L);

        assertDoesNotThrow(
                () -> service.requireCanAddTables(restaurantId, 2)
        );
    }

    @Test
    void starterBlocksEleventhTable() {
        configurePlan("Starter", 1, 10, SubscriptionStatus.ACTIVE);
        when(tables.countByRestaurantIdAndActiveTrue(restaurantId))
                .thenReturn(10L);

        assertThrows(
                ApiException.class,
                () -> service.requireCanAddTables(restaurantId, 1)
        );
    }

    @Test
    void growthAllowsUnlimitedTables() {
        configurePlan("Growth", 5, null, SubscriptionStatus.ACTIVE);

        assertDoesNotThrow(
                () -> service.requireCanAddTables(restaurantId, 100)
        );

        verifyNoInteractions(tables);
    }

    @Test
    void legacyAllowsUnlimitedBranches() {
        configurePlan("Legacy", null, null, SubscriptionStatus.ACTIVE);

        assertDoesNotThrow(
                () -> service.requireCanAddBranch(restaurantId)
        );

        verifyNoInteractions(branches);
    }

    @Test
    void trialingSubscriptionCanAddResources() {
        configurePlan("Growth", 5, null, SubscriptionStatus.TRIALING);

        assertDoesNotThrow(
                () -> service.requireCanAddTables(restaurantId, 1)
        );
    }

    @Test
    void inactiveSubscriptionCannotAddResources() {
        Subscription subscription = new Subscription();
        subscription.setRestaurantId(restaurantId);
        subscription.setPlanId(planId);
        subscription.setStatus(SubscriptionStatus.SUSPENDED);

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(subscription));

        assertThrows(
                ApiException.class,
                () -> service.requireCanAddBranch(restaurantId)
        );

        verifyNoInteractions(plans, branches);
    }

    @Test
    void zeroOrNegativeAdditionalTablesDoNotRequireSubscription() {
        assertDoesNotThrow(
                () -> service.requireCanAddTables(restaurantId, 0)
        );

        assertDoesNotThrow(
                () -> service.requireCanAddTables(restaurantId, -1)
        );

        verifyNoInteractions(subscriptions, plans, tables);
    }

    @Test
    void starterCannotAddManagers() {
        SubscriptionPlan plan = configurePlan(
                "Starter", 1, 10, SubscriptionStatus.ACTIVE
        );
        plan.setManagerAccounts(false);

        assertThrows(
                ApiException.class,
                () -> service.requireCanAddManager(restaurantId)
        );

        verifyNoInteractions(users);
    }

    @Test
    void growthAllowsUnlimitedManagers() {
        SubscriptionPlan plan = configurePlan(
                "Growth", 5, null, SubscriptionStatus.ACTIVE
        );
        plan.setManagerAccounts(true);
        plan.setMaxManagers(null);

        assertDoesNotThrow(
                () -> service.requireCanAddManager(restaurantId)
        );

        verifyNoInteractions(users);
    }

    @Test
    void managerLimitBlocksAdditionalManager() {
        SubscriptionPlan plan = configurePlan(
                "Custom", 5, null, SubscriptionStatus.ACTIVE
        );
        plan.setManagerAccounts(true);
        plan.setMaxManagers(2);

        when(users.countByRestaurantIdAndRoleAndActiveTrue(
                restaurantId, Role.MANAGER
        )).thenReturn(2L);

        assertThrows(
                ApiException.class,
                () -> service.requireCanAddManager(restaurantId)
        );
    }

    @Test
    void inactiveManagersAreNotCountedTowardLimit() {
        SubscriptionPlan plan = configurePlan(
                "Custom", 5, null, SubscriptionStatus.ACTIVE
        );
        plan.setManagerAccounts(true);
        plan.setMaxManagers(2);

        when(users.countByRestaurantIdAndRoleAndActiveTrue(
                restaurantId, Role.MANAGER
        )).thenReturn(1L);

        assertDoesNotThrow(
                () -> service.requireCanAddManager(restaurantId)
        );
    }

    @Test
    void inactivePlanCannotAddResources() {
        SubscriptionPlan plan = configurePlan(
                "Growth", 5, null, SubscriptionStatus.ACTIVE
        );
        plan.setActive(false);

        assertThrows(
                ApiException.class,
                () -> service.requireCanAddBranch(restaurantId)
        );

        verifyNoInteractions(branches);
    }

    @Test
    void starterCannotAccessAiSummaries() {
        SubscriptionPlan plan = configurePlan(
                "Starter", 1, 10, SubscriptionStatus.ACTIVE
        );
        plan.setAiSummaries(false);

        assertThrows(
                ApiException.class,
                () -> service.requireAiSummaries(restaurantId)
        );
    }

    @Test
    void growthCanAccessAiSummaries() {
        SubscriptionPlan plan = configurePlan(
                "Growth", 5, null, SubscriptionStatus.ACTIVE
        );
        plan.setAiSummaries(true);

        assertDoesNotThrow(
                () -> service.requireAiSummaries(restaurantId)
        );
    }

    @Test
    void legacyCanAccessAiSummaries() {
        SubscriptionPlan plan = configurePlan(
                "Legacy", null, null, SubscriptionStatus.ACTIVE
        );
        plan.setAiSummaries(true);

        assertDoesNotThrow(
                () -> service.requireAiSummaries(restaurantId)
        );
    }

    @Test
    void inactiveSubscriptionCannotAccessAiSummaries() {
        Subscription subscription = new Subscription();
        subscription.setRestaurantId(restaurantId);
        subscription.setPlanId(planId);
        subscription.setStatus(SubscriptionStatus.SUSPENDED);

        when(subscriptions.findByRestaurantIdForUpdate(restaurantId))
                .thenReturn(Optional.of(subscription));

        assertThrows(
                ApiException.class,
                () -> service.requireAiSummaries(restaurantId)
        );

        verifyNoInteractions(plans);
    }
}
