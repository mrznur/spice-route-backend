
package com.spiceroute.feedback.repository;

import com.spiceroute.feedback.domain.AiUsageLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.UUID;

public interface AiUsageLogRepository extends JpaRepository<AiUsageLog, UUID> {

    long countByRestaurantIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
            UUID restaurantId,
            Instant start,
            Instant end
    );
}
