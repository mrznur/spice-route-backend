package com.spiceroute.feedback.manager;

import com.spiceroute.feedback.branch.BranchService;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.DiningSession;
import com.spiceroute.feedback.domain.DiningSessionStatus;
import com.spiceroute.feedback.domain.DiningBill;
import com.spiceroute.feedback.domain.BillStatus;
import com.spiceroute.feedback.dining.DiningBillRepository;
import com.spiceroute.feedback.dining.OrderPaymentRepository;
import com.spiceroute.feedback.dining.DiningSessionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DiningSessionManagementServiceTest {

    private final BranchService branches = mock(BranchService.class);
    private final DiningSessionRepository sessions = mock(DiningSessionRepository.class);
    private final DiningBillRepository bills = mock(DiningBillRepository.class);
    private final OrderPaymentRepository payments = mock(OrderPaymentRepository.class);

    private final UUID restaurantId = UUID.randomUUID();
    private final UUID branchId = UUID.randomUUID();
    private final UUID sessionId = UUID.randomUUID();

    private DiningSessionManagementService service;
    private Branch branch;

    @BeforeEach
    void setUp() {
        service = new DiningSessionManagementService(branches, sessions, bills, payments);
        branch = mock(Branch.class);
        when(branch.getId()).thenReturn(branchId);
        when(branch.getRestaurantId()).thenReturn(restaurantId);
        when(branches.requireAccessible(branchId)).thenReturn(branch);
    }

    @Test
    void closesOpenSessionAfterLockingItWhenNoPaymentIsInFlight() {
        DiningSession session = mock(DiningSession.class);
        when(sessions.findOpenByIdAndRestaurantIdAndBranchIdForUpdate(
                sessionId, restaurantId, branchId)).thenReturn(java.util.Optional.of(session));
        when(bills.findByDiningSessionId(sessionId)).thenReturn(java.util.Optional.empty());

        assertDoesNotThrow(() -> service.close(branchId, sessionId));

        verify(sessions).findOpenByIdAndRestaurantIdAndBranchIdForUpdate(
                sessionId, restaurantId, branchId);
        verify(session).setStatus(DiningSessionStatus.CLOSED);
        verify(session).setClosedAt(any());
        verify(sessions).save(session);
        verify(payments, never()).existsByBillIdAndStatusIn(any(), anyCollection());
    }

    @Test
    void refusesToCloseWhileGatewayPaymentIsPendingOrUnderReview() {
        DiningSession session = mock(DiningSession.class);
        DiningBill bill = mock(DiningBill.class);
        UUID billId = UUID.randomUUID();
        when(sessions.findOpenByIdAndRestaurantIdAndBranchIdForUpdate(
                sessionId, restaurantId, branchId)).thenReturn(java.util.Optional.of(session));
        when(bills.findByDiningSessionId(sessionId)).thenReturn(java.util.Optional.of(bill));
        when(bill.getId()).thenReturn(billId);
        when(bill.getStatus()).thenReturn(BillStatus.UNPAID);
        when(payments.existsByBillIdAndStatusIn(eq(billId), anyCollection())).thenReturn(true);

        ApiException exception = assertThrows(
                ApiException.class, () -> service.close(branchId, sessionId));

        assertEquals(409, exception.getStatus().value());
        verify(sessions, never()).save(any(DiningSession.class));
    }

    @Test
    void repeatedCloseIsIdempotentForAnAlreadyClosedSession() {
        when(sessions.findOpenByIdAndRestaurantIdAndBranchIdForUpdate(
                sessionId, restaurantId, branchId)).thenReturn(java.util.Optional.empty());
        when(sessions.existsByIdAndRestaurantIdAndBranchId(
                sessionId, restaurantId, branchId)).thenReturn(true);

        assertDoesNotThrow(() -> service.close(branchId, sessionId));
        verifyNoInteractions(bills, payments);
    }

    @Test
    void sessionOutsideAccessibleBranchIsNotFound() {
        when(sessions.findOpenByIdAndRestaurantIdAndBranchIdForUpdate(
                sessionId, restaurantId, branchId)).thenReturn(java.util.Optional.empty());
        when(sessions.existsByIdAndRestaurantIdAndBranchId(
                sessionId, restaurantId, branchId)).thenReturn(false);

        ApiException exception = assertThrows(
                ApiException.class, () -> service.close(branchId, sessionId));

        assertEquals(404, exception.getStatus().value());
    }

    @Test
    void inaccessibleBranchStopsBeforeSessionMutation() {
        when(branches.requireAccessible(branchId))
                .thenThrow(new ApiException(
                        org.springframework.http.HttpStatus.NOT_FOUND,
                        "Branch not found"));

        assertThrows(ApiException.class, () -> service.close(branchId, sessionId));

        verifyNoInteractions(sessions);
    }
}
