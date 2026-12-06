package com.spiceroute.feedback.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "subscription_plans")
public class SubscriptionPlan {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true, length = 30)
    private String code;

    @Column(nullable = false, length = 80)
    private String name;

    private String description;

    @Column(name = "monthly_price_bdt", nullable = false)
    private long monthlyPriceBdt;

    @Column(name = "max_branches")
    private Integer maxBranches;

    @Column(name = "max_tables")
    private Integer maxTables;

    @Column(name = "max_managers")
    private Integer maxManagers;

    @Column(name = "qr_codes", nullable = false)
    private boolean qrCodes;

    @Column(name = "basic_analytics", nullable = false)
    private boolean basicAnalytics;

    @Column(name = "full_analytics", nullable = false)
    private boolean fullAnalytics;

    @Column(name = "manager_accounts", nullable = false)
    private boolean managerAccounts;

    @Column(name = "ai_summaries", nullable = false)
    private boolean aiSummaries;

    @Column(name = "pdf_exports", nullable = false)
    private boolean pdfExports;

    @Column(name = "email_support", nullable = false)
    private boolean emailSupport;

    @Column(name = "priority_support", nullable = false)
    private boolean prioritySupport;

    @Column(name = "custom_integrations", nullable = false)
    private boolean customIntegrations;

    @Column(name = "sso_saml", nullable = false)
    private boolean ssoSaml;

    @Column(name = "dedicated_onboarding", nullable = false)
    private boolean dedicatedOnboarding;

    @Column(nullable = false)
    private boolean sla;

    @Column(name = "dedicated_support", nullable = false)
    private boolean dedicatedSupport;

    @Column(name = "trial_days", nullable = false)
    private int trialDays;

    @Column(name = "is_public", nullable = false)
    private boolean publicPlan = true;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getCode() { return code; }
    public void setCode(String v) { code = v; }
    public String getName() { return name; }
    public void setName(String v) { name = v; }
    public String getDescription() { return description; }
    public void setDescription(String v) { description = v; }
    public long getMonthlyPriceBdt() { return monthlyPriceBdt; }
    public void setMonthlyPriceBdt(long v) { monthlyPriceBdt = v; }
    public Integer getMaxBranches() { return maxBranches; }
    public void setMaxBranches(Integer v) { maxBranches = v; }
    public Integer getMaxTables() { return maxTables; }
    public void setMaxTables(Integer v) { maxTables = v; }
    public Integer getMaxManagers() { return maxManagers; }
    public void setMaxManagers(Integer v) { maxManagers = v; }
    public boolean isQrCodes() { return qrCodes; }
    public void setQrCodes(boolean v) { qrCodes = v; }
    public boolean isBasicAnalytics() { return basicAnalytics; }
    public void setBasicAnalytics(boolean v) { basicAnalytics = v; }
    public boolean isFullAnalytics() { return fullAnalytics; }
    public void setFullAnalytics(boolean v) { fullAnalytics = v; }
    public boolean isManagerAccounts() { return managerAccounts; }
    public void setManagerAccounts(boolean v) { managerAccounts = v; }
    public boolean isAiSummaries() { return aiSummaries; }
    public void setAiSummaries(boolean v) { aiSummaries = v; }
    public boolean isPdfExports() { return pdfExports; }
    public void setPdfExports(boolean v) { pdfExports = v; }
    public boolean isEmailSupport() { return emailSupport; }
    public void setEmailSupport(boolean v) { emailSupport = v; }
    public boolean isPrioritySupport() { return prioritySupport; }
    public void setPrioritySupport(boolean v) { prioritySupport = v; }
    public boolean isCustomIntegrations() { return customIntegrations; }
    public void setCustomIntegrations(boolean v) { customIntegrations = v; }
    public boolean isSsoSaml() { return ssoSaml; }
    public void setSsoSaml(boolean v) { ssoSaml = v; }
    public boolean isDedicatedOnboarding() { return dedicatedOnboarding; }
    public void setDedicatedOnboarding(boolean v) { dedicatedOnboarding = v; }
    public boolean isSla() { return sla; }
    public void setSla(boolean v) { sla = v; }
    public boolean isDedicatedSupport() { return dedicatedSupport; }
    public void setDedicatedSupport(boolean v) { dedicatedSupport = v; }
    public int getTrialDays() { return trialDays; }
    public void setTrialDays(int v) { trialDays = v; }
    public boolean isPublicPlan() { return publicPlan; }
    public void setPublicPlan(boolean v) { publicPlan = v; }
    public boolean isActive() { return active; }
    public void setActive(boolean v) { active = v; }
    public Instant getCreatedAt() { return createdAt; }
}
