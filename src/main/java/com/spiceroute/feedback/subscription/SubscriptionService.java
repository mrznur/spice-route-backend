package com.spiceroute.feedback.subscription;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Subscription;
import com.spiceroute.feedback.domain.SubscriptionStatus;
import com.spiceroute.feedback.repository.SubscriptionPlanRepository;
import com.spiceroute.feedback.repository.SubscriptionRepository;

@Service
public class SubscriptionService {

    private static final String STARTER_PLAN_CODE = "STARTER";

    private final SubscriptionPlanRepository plans;
    private final SubscriptionRepository subscriptions;

    public SubscriptionService(
            SubscriptionPlanRepository plans,
            SubscriptionRepository subscriptions
    ) {
        this.plans = plans;
        this.subscriptions = subscriptions;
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

        var starterPlan = plans.findByCodeAndActiveTrue(STARTER_PLAN_CODE)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "The Starter subscription plan is not configured"
                ));

        Subscription subscription = new Subscription();
        subscription.setRestaurantId(restaurantId);
        subscription.setPlanId(starterPlan.getId());
        subscription.setStatus(SubscriptionStatus.ACTIVE);
        subscription.setGrandfathered(false);

        return subscriptions.save(subscription);
    }
}
