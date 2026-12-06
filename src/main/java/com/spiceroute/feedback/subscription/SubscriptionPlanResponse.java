package com.spiceroute.feedback.subscription;

import java.util.UUID;

import com.spiceroute.feedback.domain.SubscriptionPlan;

public record SubscriptionPlanResponse(
        UUID id,
        String code,
        String name,
        String description,
        long monthlyPriceBdt,
        Integer maxBranches,
        Integer maxTables,
        Integer maxManagers,
        int trialDays,
        boolean qrCodes,
        boolean basicAnalytics,
        boolean fullAnalytics,
        boolean managerAccounts,
        boolean aiSummaries,
        boolean pdfExports,
        boolean emailSupport,
        boolean prioritySupport,
        boolean customIntegrations,
        boolean ssoSaml,
        boolean dedicatedOnboarding,
        boolean sla,
        boolean dedicatedSupport
) {
    public static SubscriptionPlanResponse from(SubscriptionPlan plan) {
        return new SubscriptionPlanResponse(
                plan.getId(),
                plan.getCode(),
                plan.getName(),
                plan.getDescription(),
                plan.getMonthlyPriceBdt(),
                plan.getMaxBranches(),
                plan.getMaxTables(),
                plan.getMaxManagers(),
                plan.getTrialDays(),
                plan.isQrCodes(),
                plan.isBasicAnalytics(),
                plan.isFullAnalytics(),
                plan.isManagerAccounts(),
                plan.isAiSummaries(),
                plan.isPdfExports(),
                plan.isEmailSupport(),
                plan.isPrioritySupport(),
                plan.isCustomIntegrations(),
                plan.isSsoSaml(),
                plan.isDedicatedOnboarding(),
                plan.isSla(),
                plan.isDedicatedSupport()
        );
    }
}