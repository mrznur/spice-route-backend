package com.spiceroute.feedback.dining;
import com.spiceroute.feedback.domain.OrderPayment;
import com.spiceroute.feedback.domain.OrderPaymentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.Collection;
import java.util.UUID;
public interface OrderPaymentRepository extends JpaRepository<OrderPayment,UUID> {
 Optional<OrderPayment> findByMerchantTransactionId(String transactionId);
 @Lock(LockModeType.PESSIMISTIC_WRITE)
 @Query("select p from OrderPayment p where p.merchantTransactionId = :transactionId")
 Optional<OrderPayment> findByMerchantTransactionIdForUpdate(@Param("transactionId") String transactionId);
 Optional<OrderPayment> findByBillIdAndIdempotencyKey(UUID billId,String key);
 Optional<OrderPayment> findFirstByBillIdAndStatusOrderByCreatedAtDesc(UUID billId, OrderPaymentStatus status);
 Optional<OrderPayment> findFirstByBillIdOrderByCreatedAtDesc(UUID billId);
 boolean existsByBillIdAndStatusIn(UUID billId, Collection<OrderPaymentStatus> statuses);
}
