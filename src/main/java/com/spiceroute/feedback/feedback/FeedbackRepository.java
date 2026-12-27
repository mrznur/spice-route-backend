package com.spiceroute.feedback.feedback;

import com.spiceroute.feedback.domain.Feedback;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.UUID;

public interface FeedbackRepository
        extends JpaRepository<Feedback, UUID>, JpaSpecificationExecutor<Feedback> {

    @Query("""
            SELECT AVG(f.rating)
            FROM Feedback f
            WHERE f.restaurantId = :restaurantId
              AND (:branchId IS NULL OR f.branchId = :branchId)
            """)
    Double avgRating(@Param("restaurantId") UUID restaurantId, @Param("branchId") UUID branchId);

    @Query(value = """
            WITH bucketed AS (
                SELECT f.id, f.created_at,
                       NTILE(:sampleSize) OVER (ORDER BY f.created_at, f.id) AS bucket
                FROM feedbacks f
                WHERE f.restaurant_id = :restaurantId
                  AND f.branch_id = :branchId
                  AND f.created_at >= :fromTime
                  AND f.created_at < :toTime
            ),
            representatives AS (
                SELECT id, created_at,
                       ROW_NUMBER() OVER (PARTITION BY bucket ORDER BY created_at, id) AS position
                FROM bucketed
            )
            SELECT f.*
            FROM feedbacks f
            JOIN representatives r ON r.id = f.id
            WHERE r.position = 1
            ORDER BY r.created_at, r.id
            """, nativeQuery = true)
    java.util.List<Feedback> findAiSummarySample(
            @Param("restaurantId") UUID restaurantId,
            @Param("branchId") UUID branchId,
            @Param("fromTime") Instant fromTime,
            @Param("toTime") Instant toTime,
            @Param("sampleSize") int sampleSize
    );

    @Query("""
            SELECT COUNT(f)
            FROM Feedback f
            WHERE f.restaurantId = :restaurantId
              AND f.branchId = :branchId
              AND f.createdAt >= :fromTime
              AND f.createdAt < :toTime
            """)
    long countForAiSummary(
            @Param("restaurantId") UUID restaurantId,
            @Param("branchId") UUID branchId,
            @Param("fromTime") Instant fromTime,
            @Param("toTime") Instant toTime
    );


    @Query("""
            SELECT COUNT(f), AVG(f.rating),
                   COALESCE(SUM(CASE WHEN f.rating = 5 THEN 1 ELSE 0 END), 0),
                   COALESCE(SUM(CASE WHEN f.rating = 4 THEN 1 ELSE 0 END), 0),
                   COALESCE(SUM(CASE WHEN f.rating = 3 THEN 1 ELSE 0 END), 0),
                   COALESCE(SUM(CASE WHEN f.rating = 2 THEN 1 ELSE 0 END), 0),
                   COALESCE(SUM(CASE WHEN f.rating = 1 THEN 1 ELSE 0 END), 0)
            FROM Feedback f
            WHERE (:platformWide = true OR f.restaurantId = :restaurantId)
              AND (:branchId IS NULL OR f.branchId = :branchId)
            """)
    Object[] aggregateRatingStats(
            @Param("restaurantId") UUID restaurantId,
            @Param("branchId") UUID branchId,
            @Param("platformWide") boolean platformWide
    );

    @Query("""
            SELECT COUNT(f), AVG(f.rating),
                   COALESCE(SUM(CASE WHEN f.rating = 5 THEN 1 ELSE 0 END), 0),
                   COALESCE(SUM(CASE WHEN f.rating = 4 THEN 1 ELSE 0 END), 0),
                   COALESCE(SUM(CASE WHEN f.rating = 3 THEN 1 ELSE 0 END), 0),
                   COALESCE(SUM(CASE WHEN f.rating = 2 THEN 1 ELSE 0 END), 0),
                   COALESCE(SUM(CASE WHEN f.rating = 1 THEN 1 ELSE 0 END), 0)
            FROM Feedback f
            WHERE f.restaurantId = :restaurantId
              AND (:branchId IS NULL OR f.branchId = :branchId)
              AND f.branchId IN :allowedBranchIds
            """)
    Object[] aggregateRatingStatsForBranches(
            @Param("restaurantId") UUID restaurantId,
            @Param("branchId") UUID branchId,
            @Param("allowedBranchIds") java.util.Set<UUID> allowedBranchIds
    );

    boolean existsByDiningSessionId(UUID diningSessionId);

    long countByRestaurantId(UUID restaurantId);

    long countByRestaurantIdAndBranchId(UUID restaurantId, UUID branchId);
}
