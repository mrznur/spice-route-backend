package com.spiceroute.feedback.dining;
import com.spiceroute.feedback.domain.DiningBill;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
public interface DiningBillRepository extends JpaRepository<DiningBill,UUID> {
 Optional<DiningBill> findByOrderId(UUID orderId);
 Optional<DiningBill> findByDiningSessionId(UUID diningSessionId);
 Optional<DiningBill> findById(UUID id);
 @Lock(LockModeType.PESSIMISTIC_WRITE)
 @Query("select b from DiningBill b where b.id = :billId")
 Optional<DiningBill> findByIdForUpdate(@Param("billId") UUID billId);
}
