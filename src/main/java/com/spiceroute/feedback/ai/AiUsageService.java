package com.spiceroute.feedback.ai;

import com.spiceroute.feedback.repository.AiUsageLogRepository;
import com.spiceroute.feedback.security.CurrentUser;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

@Service
public class AiUsageService {

    private final AiUsageLogRepository usageLogs;
    private final int dailyLimit;
    private final ZoneId quotaZone;

    public AiUsageService(
            AiUsageLogRepository usageLogs,
            @Value("${app.ai.daily-limit:20}") int dailyLimit,
            @Value("${app.ai.quota-timezone:Asia/Dhaka}") String quotaTimezone
    ) {
        if (dailyLimit < 1) {
            throw new IllegalArgumentException(
                    "AI daily limit must be at least 1"
            );
        }

        this.usageLogs = usageLogs;
        this.dailyLimit = dailyLimit;
        this.quotaZone = ZoneId.of(quotaTimezone);
    }

    @Transactional(readOnly = true)
    public AiUsageResponse getCurrentUsage() {
        UUID restaurantId = CurrentUser.restaurantId();

        LocalDate today = LocalDate.now(quotaZone);

        Instant dayStart = today
                .atStartOfDay(quotaZone)
                .toInstant();

        Instant nextDayStart = today
                .plusDays(1)
                .atStartOfDay(quotaZone)
                .toInstant();

        long usedToday = usageLogs
                .countByRestaurantIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                        restaurantId,
                        dayStart,
                        nextDayStart
                );

        return new AiUsageResponse(
                today,
                usedToday,
                dailyLimit,
                Math.max(0, dailyLimit - usedToday),
                nextDayStart,
                quotaZone.getId()
        );
    }
}
