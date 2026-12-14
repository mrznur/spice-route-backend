package com.spiceroute.feedback.ai;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.AiSummary;
import com.spiceroute.feedback.domain.AiUsageLog;
import com.spiceroute.feedback.repository.AiSummaryRepository;
import com.spiceroute.feedback.repository.AiUsageLogRepository;
import com.spiceroute.feedback.repository.BranchRepository;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

@Service
public class AiSummaryTransactionService {

    private final AiSummaryRepository summaries;
    private final AiUsageLogRepository usageLogs;
    private final BranchRepository branches;
    private final AiUsageLogService usageLogService;
    private final int dailyLimit;
    private final ZoneId quotaZone;

    public AiSummaryTransactionService(
            AiSummaryRepository summaries,
            AiUsageLogRepository usageLogs,
            BranchRepository branches,
            AiUsageLogService usageLogService,
            @Value("${app.ai.daily-limit:20}") int dailyLimit,
            @Value("${app.ai.quota-timezone:Asia/Dhaka}") String quotaTimezone
    ) {
        this.summaries = summaries;
        this.usageLogs = usageLogs;
        this.branches = branches;
        this.usageLogService = usageLogService;

        if (dailyLimit < 1) {
            throw new IllegalArgumentException(
                    "AI daily limit must be at least 1"
            );
        }

        this.dailyLimit = dailyLimit;
        this.quotaZone = ZoneId.of(quotaTimezone);
    }

    /**
     * Backward-compatible reservation method.
     */
    @Transactional
    public ReservationResult reserveQuota(
            UUID restaurantId,
            UUID branchId,
            LocalDate dateFrom,
            LocalDate dateTo,
            String inputHash
    ) {
        return reserveQuota(
                restaurantId,
                branchId,
                dateFrom,
                dateTo,
                inputHash,
                false
        );
    }

    /**
     * Reserves quota and optionally bypasses the cached summary.
     * The transaction commits before this method returns.
     */
    @Transactional
    public ReservationResult reserveQuota(
            UUID restaurantId,
            UUID branchId,
            LocalDate dateFrom,
            LocalDate dateTo,
            String inputHash,
            boolean forceRegenerate
    ) {
        usageLogService.lockRestaurant(restaurantId);

        if (!forceRegenerate) {
            Optional<AiSummary> cached = summaries
                    .findByRestaurantIdAndBranchIdAndDateFromAndDateToAndInputHash(
                            restaurantId,
                            branchId,
                            dateFrom,
                            dateTo,
                            inputHash
                    );

            if (cached.isPresent()) {
                return new ReservationResult(cached.get(), null);
            }
        }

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

        if (usedToday >= dailyLimit) {
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "This restaurant has reached its daily AI summary limit. "
                            + "Please try again tomorrow."
            );
        }

        AiUsageLog reservation = new AiUsageLog();
        reservation.setRestaurantId(restaurantId);
        reservation.setStatus("PENDING");

        usageLogs.saveAndFlush(reservation);

        return new ReservationResult(null, reservation.getId());
    }

    /**
     * Saves the summary and completes its quota reservation
     * in the same database transaction.
     */
    @Transactional
    public AiSummary completeReservation(
            UUID reservationId,
            AiSummary summary,
            int inputTokens,
            int outputTokens
    ) {
        if (reservationId == null || summary == null
                || summary.getRestaurantId() == null
                || summary.getBranchId() == null) {
            throw new IllegalArgumentException(
                    "Reservation and summary tenant details are required"
            );
        }

        UUID restaurantId = summary.getRestaurantId();

        AiUsageLog reservation = usageLogs
                .findByIdAndRestaurantId(reservationId, restaurantId)
                .orElseThrow(() -> new IllegalStateException(
                        "AI usage reservation not found for this restaurant"
                ));

        if (!"PENDING".equals(reservation.getStatus())) {
            throw new IllegalStateException(
                    "AI usage reservation is not pending"
            );
        }

        boolean branchBelongsToRestaurant = branches
                .findByIdAndRestaurantId(
                        summary.getBranchId(),
                        restaurantId
                )
                .isPresent();

        if (!branchBelongsToRestaurant) {
            throw new IllegalStateException(
                    "AI summary branch does not belong to its restaurant"
            );
        }

        AiSummary savedSummary = summaries
        .findByRestaurantIdAndBranchIdAndDateFromAndDateToAndInputHash(
                restaurantId,
                summary.getBranchId(),
                summary.getDateFrom(),
                summary.getDateTo(),
                summary.getInputHash()
        )
        .map(existing -> {
            existing.setCommentCount(summary.getCommentCount());
            existing.setResult(summary.getResult());
            existing.setStatus(summary.getStatus());
            return summaries.saveAndFlush(existing);
        })
        .orElseGet(() -> summaries.saveAndFlush(summary));

        reservation.setSummaryId(savedSummary.getId());
        reservation.setInputTokens(inputTokens);
        reservation.setOutputTokens(outputTokens);
        reservation.setStatus("COMPLETED");

        usageLogs.save(reservation);

        return savedSummary;
    }

    /**
     * Marks a reservation as failed only when it belongs
     * to the supplied restaurant.
     */
    @Transactional
    public void failReservation(
            UUID reservationId,
            UUID restaurantId
    ) {
        if (reservationId == null || restaurantId == null) {
            throw new IllegalArgumentException(
                    "Reservation and restaurant IDs are required"
            );
        }

        usageLogs.findByIdAndRestaurantId(
                reservationId,
                restaurantId
        ).ifPresent(reservation -> {
            if ("PENDING".equals(reservation.getStatus())) {
                reservation.setStatus("FAILED");
                usageLogs.save(reservation);
            }
        });
    }

    public record ReservationResult(
            AiSummary cachedSummary,
            UUID reservationId
    ) {
        public boolean isCached() {
            return cachedSummary != null;
        }
    }
}
