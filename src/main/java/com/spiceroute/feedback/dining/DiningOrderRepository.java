package com.spiceroute.feedback.dining;
import com.spiceroute.feedback.domain.DiningOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;
import java.util.UUID;
public interface DiningOrderRepository extends JpaRepository<DiningOrder,UUID> {
 java.util.List<DiningOrder> findAllByDiningSessionIdOrderByCreatedAtAsc(UUID diningSessionId);
 Optional<DiningOrder> findFirstByDiningSessionIdOrderByCreatedAtDesc(UUID diningSessionId);
 java.util.List<DiningOrder> findByDiningSessionIdIn(java.util.Collection<UUID> diningSessionIds);
 java.util.List<DiningOrder> findByBranchIdOrderByCreatedAtDesc(UUID branchId);
 Optional<DiningOrder> findByIdAndBranchId(UUID id, UUID branchId);
 @Lock(LockModeType.PESSIMISTIC_WRITE)
 @Query("select o from DiningOrder o where o.id = :id and o.branchId = :branchId")
 Optional<DiningOrder> findByIdAndBranchIdForUpdate(@Param("id") UUID id, @Param("branchId") UUID branchId);
 Optional<DiningOrder> findByIdAndRestaurantId(UUID id, UUID restaurantId);
}
