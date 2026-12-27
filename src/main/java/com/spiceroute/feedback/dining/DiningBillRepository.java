package com.spiceroute.feedback.dining;
import com.spiceroute.feedback.domain.DiningBill;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
public interface DiningBillRepository extends JpaRepository<DiningBill,UUID> {
 @Query(value = "SELECT b.id AS \\"billId\\", b.bill_number AS \\"billNumber\\", t.label AS \\"tableLabel\\", ds.id AS \\"sessionId\\", b.status AS \\"billStatus\\", b.total_bdt AS \\"totalBdt\\", b.currency AS currency, b.generated_at AS \\"generatedAt\\", b.paid_at AS \\"paidAt\\", CASE WHEN c.id IS NOT NULL THEN 'CASH' WHEN op.status = 'VALID' THEN 'ONLINE' ELSE NULL END AS \\"paymentMethod\\", op.status AS \\"gatewayPaymentStatus\\", op.merchant_transaction_id AS \\"transactionId\\", c.recorded_at AS \\"cashRecordedAt\\", c.recorded_by_user_id AS \\"recordedByUserId\\", u.name AS \\"recordedByName\\" FROM bills b JOIN dining_sessions ds ON ds.id = b.dining_session_id JOIN tables t ON t.id = ds.table_id AND t.branch_id = ds.branch_id LEFT JOIN cash_bill_settlements c ON c.bill_id = b.id LEFT JOIN users u ON u.id = c.recorded_by_user_id LEFT JOIN LATERAL (SELECT p.status, p.merchant_transaction_id FROM order_payments p WHERE p.bill_id = b.id ORDER BY p.created_at DESC, p.id DESC LIMIT 1) op ON TRUE WHERE ds.branch_id = :branchId ORDER BY b.generated_at DESC, b.id DESC",
        countQuery = "SELECT COUNT(*) FROM bills b JOIN dining_sessions ds ON ds.id = b.dining_session_id WHERE ds.branch_id = :branchId",
        nativeQuery = true)
 Page<BillHistoryProjection> findBranchBillHistory(@Param("branchId") UUID branchId, Pageable pageable);

 Optional<DiningBill> findByOrderId(UUID orderId);
 Optional<DiningBill> findByDiningSessionId(UUID diningSessionId);
 Optional<DiningBill> findById(UUID id);
 @Lock(LockModeType.PESSIMISTIC_WRITE)
 @Query("select b from DiningBill b where b.id = :billId")
 Optional<DiningBill> findByIdForUpdate(@Param("billId") UUID billId);
}
