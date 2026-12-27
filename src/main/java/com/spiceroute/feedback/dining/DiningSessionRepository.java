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


    /**
     * Locks a session row during payment settlement. Closed sessions remain
     * lockable so a delayed, gateway-verified payment can still be recorded.
     */
    @Query(value = "SELECT * FROM dining_sessions WHERE id = :sessionId FOR UPDATE", nativeQuery = true)
    Optional<DiningSession> findByIdForUpdate(@Param("sessionId") UUID sessionId);

    Optional<DiningSession> findByPublicToken(String publicToken);

    @Query(value = "SELECT * FROM dining_sessions WHERE public_token = :publicToken FOR UPDATE", nativeQuery = true)
    Optional<DiningSession> findByPublicTokenForUpdate(@Param("publicToken") String publicToken);

    /**
     * Locks an open session before a manager mutates one of its orders.
     * The restaurant and branch predicates preserve tenant boundaries.
     */
    @Query(value = """
            SELECT ds.* FROM dining_sessions ds
            WHERE ds.id = :sessionId
              AND ds.restaurant_id = :restaurantId
              AND ds.branch_id = :branchId
              AND ds.status = 'OPEN'
            FOR UPDATE
            """, nativeQuery = true)
    Optional<DiningSession> findOpenByIdAndRestaurantIdAndBranchIdForUpdate(
            @Param("sessionId") UUID sessionId,
            @Param("restaurantId") UUID restaurantId,
            @Param("branchId") UUID branchId);
    @Query(value = """
            SELECT ds.* FROM dining_sessions ds
            JOIN tables t ON t.id = ds.table_id AND t.restaurant_id = ds.restaurant_id AND t.branch_id = ds.branch_id
            JOIN branches b ON b.id = ds.branch_id AND b.restaurant_id = ds.restaurant_id
            JOIN restaurants r ON r.id = ds.restaurant_id
            WHERE ds.public_token = :publicToken AND ds.status = :status
              AND t.is_active = TRUE AND b.is_active = TRUE AND r.status = 'ACTIVE'
            """, nativeQuery = true)
    Optional<DiningSession> findByPublicTokenAndStatus(
            @Param("publicToken") String publicToken, @Param("status") String status);

    /**
     * Serializes public mutations for one open dining session. Order placement,
     * checkout, and manager closure all coordinate through this session row.
     */
    @Query(value = """
            SELECT ds.* FROM dining_sessions ds
            JOIN tables t ON t.id = ds.table_id
                AND t.restaurant_id = ds.restaurant_id
                AND t.branch_id = ds.branch_id
            JOIN branches b ON b.id = ds.branch_id
                AND b.restaurant_id = ds.restaurant_id
            JOIN restaurants r ON r.id = ds.restaurant_id
            WHERE ds.public_token = :publicToken
              AND ds.status = :status
              AND t.is_active = TRUE
              AND b.is_active = TRUE
              AND r.status = 'ACTIVE'
            FOR UPDATE OF ds
            """, nativeQuery = true)
    Optional<DiningSession> findOpenByPublicTokenForUpdate(
            @Param("publicToken") String publicToken, @Param("status") String status);
    @Query(value = "SELECT qr_token FROM tables WHERE id = :tableId", nativeQuery = true)
    Optional<String> findTableQrToken(@Param("tableId") UUID tableId);

    java.util.List<DiningSession> findByBranchIdAndStatus(UUID branchId, DiningSessionStatus status);

    boolean existsByIdAndRestaurantIdAndBranchId(
            UUID id, UUID restaurantId, UUID branchId
    );
}
