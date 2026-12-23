package com.spiceroute.feedback.dining;
import com.spiceroute.feedback.domain.OrderPayment;
import com.spiceroute.feedback.domain.OrderPaymentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;
public interface OrderPaymentRepository extends JpaRepository<OrderPayment,UUID> {
 Optional<OrderPayment> findByMerchantTransactionId(String transactionId);
 Optional<OrderPayment> findByBillIdAndIdempotencyKey(UUID billId,String key);
 Optional<OrderPayment> findFirstByBillIdAndStatusOrderByCreatedAtDesc(UUID billId, OrderPaymentStatus status);
 Optional<OrderPayment> findFirstByBillIdOrderByCreatedAtDesc(UUID billId);
}
