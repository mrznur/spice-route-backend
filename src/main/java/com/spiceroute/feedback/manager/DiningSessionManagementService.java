package com.spiceroute.feedback.manager;

import com.spiceroute.feedback.branch.BranchService;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.*;
import com.spiceroute.feedback.dining.CashBillSettlementRepository;
import com.spiceroute.feedback.dining.DiningBillRepository;
import com.spiceroute.feedback.dining.OrderPaymentRepository;
import com.spiceroute.feedback.dining.DiningSessionRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class DiningSessionManagementService {

    private final BranchService branches;
    private final DiningSessionRepository sessions;
    private final DiningBillRepository bills;
    private final OrderPaymentRepository payments;
    private final CashBillSettlementRepository cashSettlements;

    public DiningSessionManagementService(
            BranchService branches,
            DiningSessionRepository sessions,
            DiningBillRepository bills,
            OrderPaymentRepository payments,
            CashBillSettlementRepository cashSettlements
    ) {
        this.branches = branches;
        this.sessions = sessions;
        this.bills = bills;
        this.payments = payments;
        this.cashSettlements = cashSettlements;
    }

    /**
     * Records a full cash settlement for an open session. The session lock
     * serializes this operation with checkout, gateway callbacks and closure.
     */
    @Transactional
    public CashSettlementResponse recordCashPayment(
            UUID branchId,
            UUID sessionId,
            UUID recordedByUserId
    ) {
        Branch branch = branches.requireAccessible(branchId);
        DiningSession session = sessions.findOpenByIdAndRestaurantIdAndBranchIdForUpdate(
                sessionId, branch.getRestaurantId(), branch.getId()).orElse(null);

        if (session == null) {
            if (!sessions.existsByIdAndRestaurantIdAndBranchId(
                    sessionId, branch.getRestaurantId(), branch.getId())) {
                throw new ApiException(HttpStatus.NOT_FOUND, "Dining session not found");
            }
            throw new ApiException(HttpStatus.CONFLICT, "Cash payment can only be recorded for an open dining session.");
        }

        DiningBill candidate = bills.findByDiningSessionId(session.getId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Bill not found."));

        DiningBill bill = bills.findByIdForUpdate(candidate.getId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Bill not found."));

        CashBillSettlement previous = cashSettlements.findByBillId(bill.getId()).orElse(null);
        if (previous != null) {
            return toCashResponse(previous, bill);
        }

        if (bill.getStatus() != BillStatus.UNPAID) {
            throw new ApiException(HttpStatus.CONFLICT, "This bill is not available for cash settlement.");
        }

        if (payments.existsByBillIdAndStatusIn(
                bill.getId(),
                List.of(OrderPaymentStatus.PENDING, OrderPaymentStatus.REVIEW_REQUIRED, OrderPaymentStatus.VALID))) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "A gateway payment is pending, requires review, or has already been verified. Reconcile it before recording cash.");
        }

        BigDecimal amount = bill.getTotalBdt();
        if (amount == null || amount.signum() <= 0) {
            throw new ApiException(HttpStatus.CONFLICT, "A bill must have a positive total before it can be settled.");
        }

        Instant paidAt = Instant.now();
        CashBillSettlement settlement = new CashBillSettlement();
        settlement.setId(UUID.randomUUID());
        settlement.setBillId(bill.getId());
        settlement.setAmountBdt(amount);
        settlement.setCurrency(bill.getCurrency());
        settlement.setRecordedByUserId(recordedByUserId);
        settlement = cashSettlements.saveAndFlush(settlement);

        bill.setStatus(BillStatus.PAID);
        bill.setPaidAt(paidAt);
        bills.save(bill);

        return toCashResponse(settlement, bill);
    }

    /**
     * Closes an open session within the caller's accessible branch.
     * Repeated close requests are intentionally idempotent.
     */
    @Transactional
    public void close(UUID branchId, UUID sessionId) {
        Branch branch = branches.requireAccessible(branchId);

        DiningSession session = sessions.findOpenByIdAndRestaurantIdAndBranchIdForUpdate(
                sessionId, branch.getRestaurantId(), branch.getId()).orElse(null);

        if (session == null) {
            if (sessions.existsByIdAndRestaurantIdAndBranchId(
                    sessionId, branch.getRestaurantId(), branch.getId())) {
                return;
            }
            throw new ApiException(HttpStatus.NOT_FOUND, "Dining session not found");
        }

        DiningBill bill = bills.findByDiningSessionId(session.getId()).orElse(null);
        if (bill != null && bill.getStatus() == BillStatus.UNPAID) {
            if (payments.existsByBillIdAndStatusIn(
                    bill.getId(),
                    List.of(OrderPaymentStatus.PENDING, OrderPaymentStatus.REVIEW_REQUIRED))) {
                throw new ApiException(
                        HttpStatus.CONFLICT,
                        "This session has a payment that is still processing or requires review.");
            }
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "The full session bill must be settled before this dining session can be closed.");
        }

        session.setStatus(DiningSessionStatus.CLOSED);
        session.setClosedAt(Instant.now());
        sessions.save(session);
    }

    private CashSettlementResponse toCashResponse(CashBillSettlement settlement, DiningBill bill) {
        return new CashSettlementResponse(
                settlement.getId(),
                bill.getId(),
                bill.getBillNumber(),
                settlement.getAmountBdt(),
                settlement.getCurrency(),
                settlement.getRecordedByUserId(),
                settlement.getRecordedAt(),
                bill.getStatus().name(),
                bill.getPaidAt()
        );
    }
}
