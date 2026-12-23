package com.spiceroute.feedback.dining;
import com.spiceroute.feedback.domain.DiningOrderItem;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;
public interface DiningOrderItemRepository extends JpaRepository<DiningOrderItem,UUID> {
 List<DiningOrderItem> findByOrderId(UUID orderId);
}
