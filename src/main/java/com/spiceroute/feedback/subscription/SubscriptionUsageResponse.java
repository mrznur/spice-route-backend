package com.spiceroute.feedback.subscription;

public record SubscriptionUsageResponse(
        long activeBranches,
        long activeTables,
        long activeManagers
) {
}
