package com.spiceroute.feedback.dining;

import com.spiceroute.feedback.domain.DiningSession;
import com.spiceroute.feedback.domain.DiningSessionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface DiningSessionRepository extends JpaRepository<DiningSession, UUID> {

    @Modifying
    @Query(value = """
            INSERT INTO dining_sessions (
                id, restaurant_id, branch_id, table_id, public_token, status, opened_at
            )
            VALUES (
                :id, :restaurantId, :branchId, :tableId, :publicToken, 'OPEN', now()
            )
            ON CONFLICT (table_id) WHERE status = 'OPEN' DO NOTHING
            """, nativeQuery = true)
    int insertOpenIfAbsent(
            @Param("id") UUID id,
            @Param("restaurantId") UUID restaurantId,
            @Param("branchId") UUID branchId,
            @Param("tableId") UUID tableId,
            @Param("publicToken") String publicToken
    );

    Optional<DiningSession> findFirstByTableIdAndStatusOrderByOpenedAtDesc(
            UUID tableId, DiningSessionStatus status
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE dining_sessions
            SET status = 'CLOSED', closed_at = now()
            WHERE id = :sessionId
              AND restaurant_id = :restaurantId
              AND branch_id = :branchId
              AND status = 'OPEN'
            """, nativeQuery = true)
    int closeOpenSession(
            @Param("sessionId") UUID sessionId,
            @Param("restaurantId") UUID restaurantId,
            @Param("branchId") UUID branchId
    );

    Optional<DiningSession> findByPublicToken(String publicToken);
    Optional<DiningSession> findByPublicTokenAndStatus(String publicToken, DiningSessionStatus status);
    @Query(value = "SELECT qr_token FROM tables WHERE id = :tableId", nativeQuery = true)
    Optional<String> findTableQrToken(@Param("tableId") UUID tableId);

    boolean existsByIdAndRestaurantIdAndBranchId(
            UUID id, UUID restaurantId, UUID branchId
    );
}
