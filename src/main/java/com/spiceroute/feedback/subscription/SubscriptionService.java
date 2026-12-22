
package com.spiceroute.feedback.subscription;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Subscription;
import com.spiceroute.feedback.domain.SubscriptionPlan;
import com.spiceroute.feedback.domain.SubscriptionStatus;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.repository.BranchRepository;
import com.spiceroute.feedback.repository.DiningTableRepository;
import com.spiceroute.feedback.repository.UserRepository;
import com.spiceroute.feedback.repository.SubscriptionPlanRepository;
import com.spiceroute.feedback.repository.SubscriptionRepository;

@Service
public class SubscriptionService {

    private static final String STARTER_PLAN_CODE = "STARTER";
    private static final String GROWTH_PLAN_CODE = "GROWTH";

    private final SubscriptionPlanRepository plans;
    private final SubscriptionRepository subscriptions;
    private final BranchRepository branches;
    private final DiningTableRepository tables;
    private final UserRepository users;

    public SubscriptionService(
            SubscriptionPlanRepository plans,
            SubscriptionRepository subscriptions,
            BranchRepository branches,
            DiningTableRepository tables,
            UserRepository users
    ) {
        this.plans = plans;
        this.subscriptions = subscriptions;
        this.branches = branches;
        this.tables = tables;
        this.users = users;
    }

    @Transactional
    public Subscription createStarterSubscription(UUID restaurantId) {
        if (subscriptions.existsByRestaurantId(restaurantId)) {
            return subscriptions.findByRestaurantId(restaurantId)
                    .orElseThrow(() -> new ApiException(
                            HttpStatus.CONFLICT,
                            "A subscription already exists for this restaurant"
                    ));
        }

        SubscriptionPlan starterPlan = getActivePlan(STARTER_PLAN_CODE);

        Subscription subscription = new Subscription();
        subscription.setRestaurantId(restaurantId);
        subscription.setPlanId(starterPlan.getId());
        subscription.setStatus(SubscriptionStatus.ACTIVE);
        subscription.setGrandfathered(false);

        return subscriptions.save(subscription);
    }

    @Transactional(readOnly = true)
    public List<SubscriptionPlanResponse> getPublicPlans() {
        return plans.findByPublicPlanTrueAndActiveTrueOrderByMonthlyPriceBdtAsc()
                .stream()
                .map(SubscriptionPlanResponse::from)
                .toList();
    }

    @Transactional
    public SubscriptionResponse getCurrentSubscription(UUID restaurantId) {
        Subscription subscription = getSubscription(restaurantId);
        SubscriptionPlan plan = getPlan(subscription);

        return toResponse(
                subscription,
                SubscriptionPlanResponse.from(plan)
        );
    }

    @Transactional
    public SubscriptionResponse startGrowthTrial(UUID restaurantId) {
        Subscription subscription = getSubscription(restaurantId);

        if (subscription.isGrandfathered()) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Your restaurant already has a grandfathered subscription"
            );
        }

        if (subscription.getStatus() != SubscriptionStatus.ACTIVE) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "An active Starter subscription is required to start a trial"
            );
        }

        SubscriptionPlan currentPlan = getPlan(subscription);

        if (!STARTER_PLAN_CODE.equals(currentPlan.getCode())) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "A Growth trial can only be started from the Starter plan"
            );
        }

        if (subscription.getTrialStartedAt() != null) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Your restaurant has already used its Growth trial"
            );
        }

        SubscriptionPlan growthPlan = getActivePlan(GROWTH_PLAN_CODE);

        if (growthPlan.getTrialDays() <= 0) {
            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "The Growth trial is not configured"
            );
        }

        Instant now = Instant.now();

        subscription.setPlanId(growthPlan.getId());
        subscription.setStatus(SubscriptionStatus.TRIALING);
        subscription.setTrialStartedAt(now);
        subscription.setTrialEndsAt(
                now.plus(growthPlan.getTrialDays(), ChronoUnit.DAYS)
        );
        subscription.setCurrentPeriodStart(null);
        subscription.setCurrentPeriodEnd(null);
        subscription.setCancelAtPeriodEnd(false);
        subscription.setCancelledAt(null);

        Subscription saved = subscriptions.save(subscription);

        return toResponse(
                saved,
                SubscriptionPlanResponse.from(growthPlan)
        );
    }

        @Transactional
    public SubscriptionResponse resumeSubscription(UUID restaurantId) {
        Subscription subscription = getSubscription(restaurantId);

        if (subscription.isGrandfathered()) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Grandfathered subscriptions cannot be resumed through this endpoint"
            );
        }

        if (subscription.getStatus() != SubscriptionStatus.ACTIVE) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Only active paid subscriptions can be resumed"
            );
        }

        SubscriptionPlan currentPlan = getPlan(subscription);

        if (STARTER_PLAN_CODE.equals(currentPlan.getCode())) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "The Starter plan does not have a scheduled cancellation"
            );
        }

        if (!subscription.isCancelAtPeriodEnd()) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "This subscription does not have a scheduled cancellation"
            );
        }

        Instant periodEnd = subscription.getCurrentPeriodEnd();

        if (periodEnd == null || !periodEnd.isAfter(Instant.now())) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "The subscription billing period has already ended"
            );
        }

        subscription.setCancelAtPeriodEnd(false);
        subscription.setCancelledAt(null);

        Subscription saved = subscriptions.save(subscription);

        return toResponse(
                saved,
                SubscriptionPlanResponse.from(currentPlan)
        );
    }

    @Transactional
    public SubscriptionResponse cancelSubscription(UUID restaurantId) {
        Subscription subscription = getSubscription(restaurantId);

        if (subscription.isGrandfathered()) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Grandfathered subscriptions cannot be cancelled through this endpoint"
            );
        }

        SubscriptionPlan currentPlan = getPlan(subscription);

        if (subscription.getStatus() == SubscriptionStatus.CANCELLED
                || subscription.getStatus() == SubscriptionStatus.EXPIRED) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "This subscription is already cancelled or expired"
            );
        }

        if (subscription.getStatus() == SubscriptionStatus.TRIALING) {
            SubscriptionPlan starterPlan = getActivePlan(STARTER_PLAN_CODE);

            subscription.setPlanId(starterPlan.getId());
            subscription.setStatus(SubscriptionStatus.ACTIVE);
            subscription.setCancelledAt(Instant.now());
            subscription.setCancelAtPeriodEnd(false);
            subscription.setCurrentPeriodStart(null);
            subscription.setCurrentPeriodEnd(null);

            Subscription saved = subscriptions.save(subscription);

            return toResponse(
                    saved,
                    SubscriptionPlanResponse.from(starterPlan)
            );
        }

        if (STARTER_PLAN_CODE.equals(currentPlan.getCode())) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "The free Starter plan does not require cancellation"
            );
        }

        if (subscription.getStatus() != SubscriptionStatus.ACTIVE) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Only active subscriptions can be cancelled"
            );
        }

        if (subscription.isCancelAtPeriodEnd()) {
            return toResponse(
                    subscription,
                    SubscriptionPlanResponse.from(currentPlan)
            );
        }

        Instant periodEnd = subscription.getCurrentPeriodEnd();

        if (periodEnd == null) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "This subscription has no billing period configured"
            );
        }

        if (!periodEnd.isAfter(Instant.now())) {
            moveToStarter(subscription);

            SubscriptionPlan starterPlan = getActivePlan(STARTER_PLAN_CODE);
            subscription.setPlanId(starterPlan.getId());

            Subscription saved = subscriptions.save(subscription);

            return toResponse(
                    saved,
                    SubscriptionPlanResponse.from(starterPlan)
            );
        }

        // Access continues until the end of the paid billing period.
        subscription.setCancelAtPeriodEnd(true);

        Subscription saved = subscriptions.save(subscription);

        return toResponse(
                saved,
                SubscriptionPlanResponse.from(currentPlan)
        );
    }

    private SubscriptionResponse toResponse(
            Subscription subscription,
            SubscriptionPlanResponse plan
    ) {
        UUID restaurantId = subscription.getRestaurantId();

        SubscriptionUsageResponse usage = new SubscriptionUsageResponse(
                branches.countByRestaurantIdAndActiveTrue(restaurantId),
                tables.countByRestaurantIdAndActiveTrue(restaurantId),
                users.countByRestaurantIdAndRoleAndActiveTrue(
                        restaurantId,
                        Role.MANAGER
                )
        );

        return SubscriptionResponse.from(subscription, plan, usage);
    }

    /**
     * Loads a restaurant subscription and reconciles lifecycle transitions.
     *
     * Expired trials and paid Growth subscriptions are moved back to Starter
     * when their respective end dates are reached, whether or not cancellation
     * was explicitly scheduled.
     */
    private Subscription getSubscription(UUID restaurantId) {
        Subscription subscription = subscriptions.findByRestaurantIdForUpdate(restaurantId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "No subscription was found for this restaurant"
                ));

        reconcileLifecycle(subscription);

        return subscription;
    }

    /**
     * Reconciles a subscription already locked by the caller before checkout.
     * This keeps checkout eligibility consistent with the subscription view.
     */
    @Transactional
    public void reconcileForCheckout(Subscription subscription) {
        reconcileLifecycle(subscription);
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

        boolean paidSubscriptionExpired =
                subscription.getStatus() == SubscriptionStatus.ACTIVE
                && GROWTH_PLAN_CODE.equals(getPlan(subscription).getCode())
                && subscription.getCurrentPeriodEnd() != null
                && !subscription.getCurrentPeriodEnd().isAfter(now);

        if (!trialExpired && !paidSubscriptionExpired) {
            return;
        }

        moveToStarter(subscription);
        subscriptions.save(subscription);
    }

    /**
     * Changes the subscription back to Starter without resetting trial
     * eligibility. trialStartedAt is deliberately preserved.
     */
    private void moveToStarter(Subscription subscription) {
        SubscriptionPlan starterPlan = getActivePlan(STARTER_PLAN_CODE);

        subscription.setPlanId(starterPlan.getId());
        subscription.setStatus(SubscriptionStatus.ACTIVE);
        subscription.setCancelAtPeriodEnd(false);
        subscription.setCancelledAt(Instant.now());
        subscription.setCurrentPeriodStart(null);
        subscription.setCurrentPeriodEnd(null);
    }

    private SubscriptionPlan getPlan(Subscription subscription) {
        return plans.findById(subscription.getPlanId())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "The subscription plan could not be found"
                ));
    }

    private SubscriptionPlan getActivePlan(String code) {
        return plans.findByCodeAndActiveTrue(code)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "The " + code + " subscription plan is not configured"
                ));
    }
}
