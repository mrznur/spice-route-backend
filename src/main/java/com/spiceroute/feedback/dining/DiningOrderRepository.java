package com.spiceroute.feedback.dining;
import com.spiceroute.feedback.domain.DiningOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;
public interface DiningOrderRepository extends JpaRepository<DiningOrder,UUID> {
 java.util.List<DiningOrder> findAllByDiningSessionIdOrderByCreatedAtAsc(UUID diningSessionId);\n Optional<DiningOrder> findFirstByDiningSessionIdOrderByCreatedAtDesc(UUID diningSessionId);
 java.util.List<DiningOrder> findByDiningSessionIdIn(java.util.Collection<UUID> diningSessionIds);
 java.util.List<DiningOrder> findByBranchIdOrderByCreatedAtDesc(UUID branchId);
 Optional<DiningOrder> findByIdAndBranchId(UUID id, UUID branchId);
 Optional<DiningOrder> findByIdAndRestaurantId(UUID id, UUID restaurantId);
}
