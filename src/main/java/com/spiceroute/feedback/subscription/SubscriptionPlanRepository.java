package com.spiceroute.feedback.subscription;

import com.spiceroute.feedback.domain.SubscriptionPlan;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SubscriptionPlanRepository
        extends JpaRepository<SubscriptionPlan, UUID> {

    Optional<SubscriptionPlan> findByCode(String code);

    List<SubscriptionPlan> findByPublicPlanTrueAndActiveTrueOrderByMonthlyPriceBdtAsc();

    Optional<SubscriptionPlan> findByCodeAndActiveTrue(String code);
}
