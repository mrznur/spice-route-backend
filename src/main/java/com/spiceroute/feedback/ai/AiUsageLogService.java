
package com.spiceroute.feedback.ai;

import com.spiceroute.feedback.domain.AiUsageLog;
import com.spiceroute.feedback.repository.AiUsageLogRepository;

import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.util.UUID;

@Service
public class AiUsageLogService {

    private final AiUsageLogRepository usageLogs;
    private final JdbcTemplate jdbc;

    public AiUsageLogService(
            AiUsageLogRepository usageLogs,
            JdbcTemplate jdbc
    ) {
        this.usageLogs = usageLogs;
        this.jdbc = jdbc;
    }

    /**
     * Acquire a transaction-level PostgreSQL advisory lock
     * for one restaurant.
     *
     * Must be called inside an active database transaction.
     */
    public void lockRestaurant(UUID restaurantId) {
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT pg_advisory_xact_lock(hashtextextended(?, 0))"
            )) {
                statement.setString(1, restaurantId.toString());
                statement.execute();
            }

            return null;
        });
    }

    /**
     * Persist a failed AI usage record independently of the
     * transaction that was generating the summary.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(UUID restaurantId) {
        AiUsageLog usageLog = new AiUsageLog();
        usageLog.setRestaurantId(restaurantId);
        usageLog.setStatus("FAILED");

        usageLogs.save(usageLog);
    }
}
