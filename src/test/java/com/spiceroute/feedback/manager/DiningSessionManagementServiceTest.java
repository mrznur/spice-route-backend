package com.spiceroute.feedback.manager;

import com.spiceroute.feedback.branch.BranchService;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.repository.DiningSessionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DiningSessionManagementServiceTest {

    private final BranchService branches = mock(BranchService.class);
    private final DiningSessionRepository sessions = mock(DiningSessionRepository.class);

    private final UUID restaurantId = UUID.randomUUID();
    private final UUID branchId = UUID.randomUUID();
    private final UUID sessionId = UUID.randomUUID();

    private DiningSessionManagementService service;
    private Branch branch;

    @BeforeEach
    void setUp() {
        service = new DiningSessionManagementService(branches, sessions);
        branch = mock(Branch.class);
        when(branch.getId()).thenReturn(branchId);
        when(branch.getRestaurantId()).thenReturn(restaurantId);
        when(branches.requireAccessible(branchId)).thenReturn(branch);
    }

    @Test
    void closesOpenSessionWithinAccessibleBranch() {
        when(sessions.closeOpenSession(sessionId, restaurantId, branchId)).thenReturn(1);

        assertDoesNotThrow(() -> service.close(branchId, sessionId));

        verify(branches).requireAccessible(branchId);
        verify(sessions).closeOpenSession(sessionId, restaurantId, branchId);
        verify(sessions, never()).existsByIdAndRestaurantIdAndBranchId(
                any(), any(), any());
    }

    @Test
    void repeatedCloseIsIdempotentForAnAlreadyClosedSession() {
        when(sessions.closeOpenSession(sessionId, restaurantId, branchId)).thenReturn(0);
        when(sessions.existsByIdAndRestaurantIdAndBranchId(
                sessionId, restaurantId, branchId)).thenReturn(true);

        assertDoesNotThrow(() -> service.close(branchId, sessionId));
    }

    @Test
    void sessionOutsideAccessibleBranchIsNotFound() {
        when(sessions.closeOpenSession(sessionId, restaurantId, branchId)).thenReturn(0);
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
