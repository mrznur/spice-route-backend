package com.spiceroute.feedback.manager;

import com.spiceroute.feedback.branch.BranchService;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.*;
import com.spiceroute.feedback.dining.CashBillSettlementRepository;
import com.spiceroute.feedback.dining.DiningBillRepository;
import com.spiceroute.feedback.dining.OrderPaymentRepository;
import com.spiceroute.feedback.dining.DiningSessionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DiningSessionManagementServiceTest {

    private final BranchService branches = mock(BranchService.class);
    private final DiningSessionRepository sessions = mock(DiningSessionRepository.class);
    private final DiningBillRepository bills = mock(DiningBillRepository.class);
    private final OrderPaymentRepository payments = mock(OrderPaymentRepository.class);
    private final CashBillSettlementRepository cashSettlements = mock(CashBillSettlementRepository.class);

    private final UUID restaurantId = UUID.randomUUID();
    private final UUID branchId = UUID.randomUUID();
    private final UUID sessionId = UUID.randomUUID();
    private final UUID billId = UUID.randomUUID();
    private final UUID managerId = UUID.randomUUID();

    private DiningSessionManagementService service;
    private Branch branch;
    private DiningSession session;
    private DiningBill bill;

    @BeforeEach
    void setUp() {
        service = new DiningSessionManagementService(branches, sessions, bills, payments, cashSettlements);
        branch = mock(Branch.class);
        session = mock(DiningSession.class);
        bill = new DiningBill();
        when(branch.getId()).thenReturn(branchId);
        when(branch.getRestaurantId()).thenReturn(restaurantId);
        when(branches.requireAccessible(branchId)).thenReturn(branch);
        when(sessions.findOpenByIdAndRestaurantIdAndBranchIdForUpdate(
                sessionId, restaurantId, branchId)).thenReturn(Optional.of(session));
        when(bills.findByDiningSessionId(sessionId)).thenReturn(Optional.of(bill));
        bill.setId(billId);
        bill.setStatus(BillStatus.UNPAID);
        bill.setTotalBdt(new BigDecimal("1250.00"));
        bill.setSubtotalBdt(new BigDecimal("1250.00"));
        bill.setBillNumber("BILL-001");
        when(bills.findByIdForUpdate(billId)).thenReturn(Optional.of(bill));
        when(cashSettlements.findByBillId(billId)).thenReturn(Optional.empty());
        when(cashSettlements.saveAndFlush(any(CashBillSettlement.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void recordsFullCashPaymentAndMarksBillPaid() {
        when(payments.existsByBillIdAndStatusIn(eq(billId), anyCollection())).thenReturn(false);

        CashSettlementResponse result = service.recordCashPayment(branchId, sessionId, managerId);

        assertEquals(billId, result.billId());
        assertEquals("BILL-001", result.billNumber());
        assertEquals(new BigDecimal("1250.00"), result.amountBdt());
        assertEquals("BDT", result.currency());
        assertEquals(managerId, result.recordedByUserId());
        assertEquals("PAID", result.billStatus());
        assertNotNull(result.paidAt());
        verify(sessions).findOpenByIdAndRestaurantIdAndBranchIdForUpdate(sessionId, restaurantId, branchId);
        verify(bills).findByIdForUpdate(billId);
        verify(cashSettlements).saveAndFlush(any(CashBillSettlement.class));
        assertEquals(BillStatus.PAID, bill.getStatus());
        assertNotNull(bill.getPaidAt());
        verify(bills).save(bill);
    }

    @Test
    void repeatedCashSubmissionReturnsExistingSettlementWithoutCreatingAnother() {
        CashBillSettlement existing = new CashBillSettlement();
        existing.setId(UUID.randomUUID());
        existing.setBillId(billId);
        existing.setAmountBdt(new BigDecimal("1250.00"));
        existing.setCurrency("BDT");
        existing.setRecordedByUserId(managerId);
        when(cashSettlements.findByBillId(billId)).thenReturn(Optional.of(existing));
        bill.setStatus(BillStatus.PAID);

        CashSettlementResponse result = service.recordCashPayment(branchId, sessionId, managerId);

        assertEquals(existing.getId(), result.settlementId());
        assertEquals("PAID", result.billStatus());
        verify(cashSettlements, never()).saveAndFlush(any());
        verify(payments, never()).existsByBillIdAndStatusIn(any(), anyCollection());
    }

    @Test
    void cashSettlementIsBlockedWhileGatewayPaymentIsPendingOrUnderReviewOrValid() {
        when(payments.existsByBillIdAndStatusIn(eq(billId), anyCollection())).thenReturn(true);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> service.recordCashPayment(branchId, sessionId, managerId));

        assertEquals(409, exception.getStatus().value());
        verify(cashSettlements, never()).saveAndFlush(any());
        verify(bills, never()).save(any());
    }

    @Test
    void cashSettlementCannotPayVoidedOrAlreadyPaidBillWithoutCashRecord() {
        bill.setStatus(BillStatus.VOID);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> service.recordCashPayment(branchId, sessionId, managerId));

        assertEquals(409, exception.getStatus().value());
        verify(cashSettlements, never()).saveAndFlush(any());
    }

    @Test
    void closedSessionCannotReceiveCashPayment() {
        when(sessions.findOpenByIdAndRestaurantIdAndBranchIdForUpdate(
                sessionId, restaurantId, branchId)).thenReturn(Optional.empty());
        when(sessions.existsByIdAndRestaurantIdAndBranchId(sessionId, restaurantId, branchId))
                .thenReturn(true);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> service.recordCashPayment(branchId, sessionId, managerId));

        assertEquals(409, exception.getStatus().value());
        verifyNoInteractions(bills, payments, cashSettlements);
    }

    @Test
    void sessionOutsideAccessibleBranchCannotReceiveCashPayment() {
        when(sessions.findOpenByIdAndRestaurantIdAndBranchIdForUpdate(
                sessionId, restaurantId, branchId)).thenReturn(Optional.empty());
        when(sessions.existsByIdAndRestaurantIdAndBranchId(sessionId, restaurantId, branchId))
                .thenReturn(false);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> service.recordCashPayment(branchId, sessionId, managerId));

        assertEquals(404, exception.getStatus().value());
        verifyNoInteractions(bills, payments, cashSettlements);
    }

    @Test
    void closesOpenSessionAfterLockingItWhenNoPaymentIsInFlight() {
        when(bills.findByDiningSessionId(sessionId)).thenReturn(Optional.empty());

        assertDoesNotThrow(() -> service.close(branchId, sessionId));

        verify(sessions).findOpenByIdAndRestaurantIdAndBranchIdForUpdate(sessionId, restaurantId, branchId);
        verify(session).setStatus(DiningSessionStatus.CLOSED);
        verify(session).setClosedAt(any());
        verify(sessions).save(session);
        verify(payments, never()).existsByBillIdAndStatusIn(any(), anyCollection());
    }

    @Test
    void refusesToCloseSessionWhileBillIsUnpaidEvenWhenNoGatewayPaymentIsInFlight() {
        when(payments.existsByBillIdAndStatusIn(eq(billId), anyCollection())).thenReturn(false);

        ApiException exception = assertThrows(ApiException.class, () -> service.close(branchId, sessionId));

        assertEquals(409, exception.getStatus().value());
        verify(payments).existsByBillIdAndStatusIn(eq(billId), anyCollection());
        verify(session, never()).setStatus(DiningSessionStatus.CLOSED);
        verify(sessions, never()).save(any(DiningSession.class));
    }

    @Test
    void refusesToCloseWhileGatewayPaymentIsPendingOrUnderReview() {
        when(payments.existsByBillIdAndStatusIn(eq(billId), anyCollection())).thenReturn(true);

        ApiException exception = assertThrows(ApiException.class, () -> service.close(branchId, sessionId));

        assertEquals(409, exception.getStatus().value());
        verify(sessions, never()).save(any(DiningSession.class));
    }

    @Test
    void repeatedCloseIsIdempotentForAnAlreadyClosedSession() {
        when(sessions.findOpenByIdAndRestaurantIdAndBranchIdForUpdate(
                sessionId, restaurantId, branchId)).thenReturn(Optional.empty());
        when(sessions.existsByIdAndRestaurantIdAndBranchId(sessionId, restaurantId, branchId))
                .thenReturn(true);

        assertDoesNotThrow(() -> service.close(branchId, sessionId));
        verifyNoInteractions(bills, payments);
    }

    @Test
    void sessionOutsideAccessibleBranchIsNotFoundWhenClosing() {
        when(sessions.findOpenByIdAndRestaurantIdAndBranchIdForUpdate(
                sessionId, restaurantId, branchId)).thenReturn(Optional.empty());
        when(sessions.existsByIdAndRestaurantIdAndBranchId(sessionId, restaurantId, branchId))
                .thenReturn(false);

        ApiException exception = assertThrows(ApiException.class, () -> service.close(branchId, sessionId));

        assertEquals(404, exception.getStatus().value());
    }

    @Test
    void inaccessibleBranchStopsBeforeSessionMutation() {
        when(branches.requireAccessible(branchId))
                .thenThrow(new ApiException(org.springframework.http.HttpStatus.NOT_FOUND, "Branch not found"));

        assertThrows(ApiException.class, () -> service.close(branchId, sessionId));
        verifyNoInteractions(sessions);
    }
}
