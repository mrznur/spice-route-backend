package com.spiceroute.feedback.ai;

import java.time.Instant;
import java.time.LocalDate;

public record AiUsageResponse(
        LocalDate date,
        long usedToday,
        int dailyLimit,
        long remaining,
        Instant resetsAt,
        String timezone
) {}
