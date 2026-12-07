package com.spiceroute.feedback.subscription;

import java.time.Instant;
import java.util.UUID;

import com.spiceroute.feedback.domain.Subscription;
import com.spiceroute.feedback.domain.SubscriptionStatus;

public record SubscriptionResponse(
        UUID id,
        SubscriptionStatus status,
        boolean grandfathered,
        Instant startedAt,
        Instant trialStartedAt,
        Instant trialEndsAt,
        Instant currentPeriodStart,
        Instant currentPeriodEnd,
        boolean cancelAtPeriodEnd,
        Instant cancelledAt,
        SubscriptionPlanResponse plan,
        SubscriptionUsageResponse usage
) {
    public static SubscriptionResponse from(
            Subscription subscription,
            SubscriptionPlanResponse plan,
            SubscriptionUsageResponse usage
    ) {
        return new SubscriptionResponse(
                subscription.getId(),
                subscription.getStatus(),
                subscription.isGrandfathered(),
                subscription.getStartedAt(),
                subscription.getTrialStartedAt(),
                subscription.getTrialEndsAt(),
                subscription.getCurrentPeriodStart(),
                subscription.getCurrentPeriodEnd(),
                subscription.isCancelAtPeriodEnd(),
                subscription.getCancelledAt(),
                plan,
                usage
        );
    }
}
