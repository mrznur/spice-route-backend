package com.spiceroute.feedback.dining;

import com.spiceroute.feedback.domain.CashBillSettlement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface CashBillSettlementRepository extends JpaRepository<CashBillSettlement, UUID> {
    Optional<CashBillSettlement> findByBillId(UUID billId);
}
