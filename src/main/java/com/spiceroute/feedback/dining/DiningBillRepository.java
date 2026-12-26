package com.spiceroute.feedback.dining;
import com.spiceroute.feedback.domain.DiningBill;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;
public interface DiningBillRepository extends JpaRepository<DiningBill,UUID> {
 Optional<DiningBill> findByOrderId(UUID orderId);\n Optional<DiningBill> findByDiningSessionId(UUID diningSessionId);
 Optional<DiningBill> findById(UUID id);
}
