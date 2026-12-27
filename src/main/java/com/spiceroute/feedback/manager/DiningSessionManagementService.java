package com.spiceroute.feedback.manager;

import com.spiceroute.feedback.branch.BranchService;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.BillStatus;
import com.spiceroute.feedback.domain.DiningBill;
import com.spiceroute.feedback.domain.DiningSession;
import com.spiceroute.feedback.domain.DiningSessionStatus;
import com.spiceroute.feedback.domain.OrderPaymentStatus;
import com.spiceroute.feedback.dining.DiningBillRepository;
import com.spiceroute.feedback.dining.OrderPaymentRepository;
import com.spiceroute.feedback.dining.DiningSessionRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class DiningSessionManagementService {

    private final BranchService branches;
    private final DiningSessionRepository sessions;
    private final DiningBillRepository bills;
    private final OrderPaymentRepository payments;

    public DiningSessionManagementService(
            BranchService branches,
            DiningSessionRepository sessions,
            DiningBillRepository bills,
            OrderPaymentRepository payments
    ) {
        this.branches = branches;
        this.sessions = sessions;
        this.bills = bills;
        this.payments = payments;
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
        if (bill != null && bill.getStatus() == BillStatus.UNPAID
                && payments.existsByBillIdAndStatusIn(
                        bill.getId(),
                        java.util.List.of(OrderPaymentStatus.PENDING, OrderPaymentStatus.REVIEW_REQUIRED))) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "This session has a payment that is still processing or requires review.");
        }

        session.setStatus(DiningSessionStatus.CLOSED);
        session.setClosedAt(java.time.Instant.now());
        sessions.save(session);
    }
}
