package com.spiceroute.feedback.subscription;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Subscription;
import com.spiceroute.feedback.domain.SubscriptionPlan;
import com.spiceroute.feedback.domain.SubscriptionStatus;
import com.spiceroute.feedback.repository.BranchRepository;
import com.spiceroute.feedback.repository.DiningTableRepository;
import com.spiceroute.feedback.repository.SubscriptionPlanRepository;
import com.spiceroute.feedback.repository.SubscriptionRepository;

@Service
public class SubscriptionLimitService {

    private final SubscriptionRepository subscriptions;
    private final SubscriptionPlanRepository plans;
    private final BranchRepository branches;
    private final DiningTableRepository tables;

    public SubscriptionLimitService(
            SubscriptionRepository subscriptions,
            SubscriptionPlanRepository plans,
            BranchRepository branches,
            DiningTableRepository tables
    ) {
        this.subscriptions = subscriptions;
        this.plans = plans;
        this.branches = branches;
        this.tables = tables;
    }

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

    private SubscriptionPlan requireActivePlan(UUID restaurantId) {
        Subscription subscription = subscriptions.findByRestaurantId(restaurantId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "No subscription is configured for this restaurant"
                ));

        if (subscription.getStatus() != SubscriptionStatus.ACTIVE
                && subscription.getStatus() != SubscriptionStatus.TRIALING) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Your subscription is not active. Please resolve your subscription status before adding resources."
            );
        }

        return plans.findById(subscription.getPlanId())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "The subscription plan could not be found"
                ));
    }
}
