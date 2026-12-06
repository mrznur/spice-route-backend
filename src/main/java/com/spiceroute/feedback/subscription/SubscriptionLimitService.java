
package com.spiceroute.feedback.subscription;

import java.time.Instant;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

@Service
public class SubscriptionLimitService {

    private static final String STARTER_PLAN_CODE = "STARTER";

    private final SubscriptionRepository subscriptions;
    private final SubscriptionPlanRepository plans;
    private final BranchRepository branches;
    private final DiningTableRepository tables;
    private final UserRepository users;

    public SubscriptionLimitService(
            SubscriptionRepository subscriptions,
            SubscriptionPlanRepository plans,
            BranchRepository branches,
            DiningTableRepository tables,
            UserRepository users
    ) {
        this.subscriptions = subscriptions;
        this.plans = plans;
        this.branches = branches;
        this.tables = tables;
        this.users = users;
    }

    @Transactional
    public void requireCanAddBranch(UUID restaurantId) {
        SubscriptionPlan plan = requireActivePlan(restaurantId);
        Integer limit = plan.getMaxBranches();

        if (limit == null) {
            return;
        }

        long current = branches.countByRestaurantIdAndActiveTrue(restaurantId);

        if (current + 1 > limit) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Your " + plan.getName() + " plan allows a maximum of "
                            + limit + " active branch(es). Upgrade your plan to add more."
            );
        }
    }

    @Transactional
    public void requireCanAddTables(UUID restaurantId, long additionalTables) {
        if (additionalTables <= 0) {
            return;
        }

        SubscriptionPlan plan = requireActivePlan(restaurantId);
        Integer limit = plan.getMaxTables();

        if (limit == null) {
            return;
        }

        long current = tables.countByRestaurantIdAndActiveTrue(restaurantId);

        if (current + additionalTables > limit) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Your " + plan.getName() + " plan allows a maximum of "
                            + limit + " active table(s). You currently have "
                            + current + ". Upgrade your plan to add more."
            );
        }
    }

    @Transactional
    public void requireCanAddManager(UUID restaurantId) {
        SubscriptionPlan plan = requireActivePlan(restaurantId);

        if (!plan.isManagerAccounts()) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Manager accounts are not included in your "
                            + plan.getName() + " plan. Upgrade your plan to add managers."
            );
        }

        Integer limit = plan.getMaxManagers();

        if (limit == null) {
            return;
        }

        long current = users.countByRestaurantIdAndRoleAndActiveTrue(
                restaurantId, Role.MANAGER);

        if (current + 1 > limit) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Your " + plan.getName() + " plan allows a maximum of "
                            + limit + " active manager(s). You currently have "
                            + current + ". Upgrade your plan to add more."
            );
        }
    }

    @Transactional
    public void requireAiSummaries(UUID restaurantId) {
        SubscriptionPlan plan = requireActivePlan(restaurantId);

        if (!plan.isAiSummaries()) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "AI summaries are not included in your "
                            + plan.getName() + " plan. Upgrade your plan to access AI summaries."
            );
        }
    }

    @Transactional
    public void requirePdfExports(UUID restaurantId) {
        SubscriptionPlan plan = requireActivePlan(restaurantId);

        if (!plan.isPdfExports()) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "PDF exports are not included in your "
                            + plan.getName() + " plan. Upgrade your plan to access PDF exports."
            );
        }
    }

    private SubscriptionPlan requireActivePlan(UUID restaurantId) {
        Subscription subscription = subscriptions.findByRestaurantIdForUpdate(restaurantId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "No subscription is configured for this restaurant"
                ));

        reconcileLifecycle(subscription);

        if (subscription.getStatus() != SubscriptionStatus.ACTIVE
                && subscription.getStatus() != SubscriptionStatus.TRIALING) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Your subscription is not active. Please resolve your subscription status before adding resources."
            );
        }

        SubscriptionPlan plan = plans.findById(subscription.getPlanId())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "The subscription plan could not be found"
                ));

        if (!plan.isActive()) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Your subscription plan is no longer active. Please contact support."
            );
        }

        return plan;
    }

    private void reconcileLifecycle(Subscription subscription) {
        if (subscription.isGrandfathered()) {
            return;
        }

        Instant now = Instant.now();

        boolean trialExpired =
                subscription.getStatus() == SubscriptionStatus.TRIALING
                && subscription.getTrialEndsAt() != null
                && !subscription.getTrialEndsAt().isAfter(now);

        boolean paidCancellationDue =
                subscription.getStatus() == SubscriptionStatus.ACTIVE
                && subscription.isCancelAtPeriodEnd()
                && subscription.getCurrentPeriodEnd() != null
                && !subscription.getCurrentPeriodEnd().isAfter(now);

        if (!trialExpired && !paidCancellationDue) {
            return;
        }

        SubscriptionPlan starterPlan = plans.findByCodeAndActiveTrue(
                        STARTER_PLAN_CODE)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "The Starter subscription plan is not configured"
                ));

        subscription.setPlanId(starterPlan.getId());
        subscription.setStatus(SubscriptionStatus.ACTIVE);
        subscription.setCancelAtPeriodEnd(false);
        subscription.setCancelledAt(now);
        subscription.setCurrentPeriodStart(null);
        subscription.setCurrentPeriodEnd(null);

        // Preserve trialStartedAt so the restaurant cannot reuse its trial.
        subscriptions.save(subscription);
    }
}
