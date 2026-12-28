package com.spiceroute.feedback.dining;

import com.spiceroute.feedback.domain.DiningOrderItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface DiningOrderItemRepository extends JpaRepository<DiningOrderItem, UUID> {
    List<DiningOrderItem> findByOrderId(UUID orderId);

    @Query(value = """
            SELECT oi.menu_item_id, SUM(oi.quantity)
            FROM order_items oi
            JOIN orders o ON o.id = oi.order_id
            JOIN bills b ON b.dining_session_id = o.dining_session_id
            WHERE b.status = 'PAID'
              AND o.restaurant_id = :restaurantId
              AND o.branch_id = :branchId
              AND o.status <> 'CANCELLED'
              AND o.created_at >= :since
              AND oi.menu_item_id IS NOT NULL
            GROUP BY oi.menu_item_id
            HAVING COUNT(DISTINCT o.dining_session_id) >= 3
            """, nativeQuery = true)
    List<Object[]> findBranchItemSales(
            @Param("restaurantId") UUID restaurantId,
            @Param("branchId") UUID branchId,
            @Param("since") Instant since);

    @Query(value = """
            SELECT oi.menu_item_id, SUM(oi.quantity)
            FROM order_items oi
            JOIN orders o ON o.id = oi.order_id
            JOIN bills b ON b.dining_session_id = o.dining_session_id
            WHERE b.status = 'PAID'
              AND o.restaurant_id = :restaurantId
              AND o.status <> 'CANCELLED'
              AND o.created_at >= :since
              AND oi.menu_item_id IS NOT NULL
            GROUP BY oi.menu_item_id
            HAVING COUNT(DISTINCT o.dining_session_id) >= 5
            """, nativeQuery = true)
    List<Object[]> findRestaurantItemSales(
            @Param("restaurantId") UUID restaurantId,
            @Param("since") Instant since);
}
