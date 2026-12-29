package com.spiceroute.feedback.feedback;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.common.SlidingWindowRateLimiter;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.DiningTable;
import com.spiceroute.feedback.domain.ManagerBranch;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.branch.BranchRepository;
import com.spiceroute.feedback.table.DiningTableRepository;
import com.spiceroute.feedback.feedback.FeedbackRepository;
import com.spiceroute.feedback.manager.ManagerBranchRepository;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import com.spiceroute.feedback.security.AuthPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FeedbackServiceAuthorizationTest {

    @Mock
    private FeedbackRepository feedbacks;

    @Mock
    private FeedbackStatsRepository feedbackStats;

    @Mock
    private DiningTableRepository tables;

    @Mock
    private BranchRepository branches;

    @Mock
    private ManagerBranchRepository managerBranches;

    private FeedbackService service;

    private UUID restaurantA;
    private UUID restaurantB;
    private UUID userId;
    private UUID branchA;
    private UUID branchB;
    private UUID tableA;
    private UUID tableB;

    @BeforeEach
    void setUp() {
        service = new FeedbackService(
                feedbacks,
                feedbackStats,
                tables,
                branches,
                managerBranches
        );

        restaurantA = UUID.randomUUID();
        restaurantB = UUID.randomUUID();
        userId = UUID.randomUUID();
        branchA = UUID.randomUUID();
        branchB = UUID.randomUUID();
        tableA = UUID.randomUUID();
        tableB = UUID.randomUUID();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void authenticate(Role role, UUID restaurantId) {
        AuthPrincipal principal = new AuthPrincipal(
                userId,
                "feedback-test@example.com",
                role,
                restaurantId
        );

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        principal,
                        null,
                        List.of()
                )
        );
    }

    private Branch branch(UUID id, UUID restaurantId) {
        Branch branch = new Branch();
        branch.setRestaurantId(restaurantId);
        org.springframework.test.util.ReflectionTestUtils
                .setField(branch, "id", id);
        return branch;
    }

    private DiningTable table(UUID id, UUID restaurantId, UUID branchId) {
        DiningTable table = new DiningTable();
        org.springframework.test.util.ReflectionTestUtils
                .setField(table, "id", id);
        table.setRestaurantId(restaurantId);
        table.setBranchId(branchId);
        table.setLabel("Table");
        return table;
    }

    private void stubEmptyFeedbackPage() {
        when(feedbacks.findAll(
                org.mockito.ArgumentMatchers
                        .<Specification<com.spiceroute.feedback.domain.Feedback>>any(),
                any(Pageable.class)
        )).thenReturn(Page.empty());

        when(tables.findAllById(any()))
                .thenReturn(List.of());
    }

    @Test
    void ownerCanListFeedbackWithoutBranchFilter() {
        authenticate(Role.OWNER, restaurantA);
        stubEmptyFeedbackPage();

        FeedbackPageResponse response = service.list(
                null, null, null, null, null, null, null, 0, 20
        );

        assertNotNull(response);
        assertEquals(0, response.totalElements());

        verify(feedbacks).findAll(
                org.mockito.ArgumentMatchers
                        .<Specification<com.spiceroute.feedback.domain.Feedback>>any(),
                any(Pageable.class)
        );
        verify(managerBranches, never()).findByUserId(any());
    }

    @Test
    void managerCanListFeedbackWhenBranchIsAssigned() {
        authenticate(Role.MANAGER, restaurantA);

        when(managerBranches.findByUserId(userId))
                .thenReturn(List.of(new ManagerBranch(userId, branchA)));

        when(branches.findById(branchA))
                .thenReturn(Optional.of(branch(branchA, restaurantA)));

        stubEmptyFeedbackPage();

        FeedbackPageResponse response = service.list(
                branchA, null, null, null, null, null, null, 0, 20
        );

        assertNotNull(response);
        verify(branches).findById(branchA);
        verify(feedbacks).findAll(
                org.mockito.ArgumentMatchers
                        .<Specification<com.spiceroute.feedback.domain.Feedback>>any(),
                any(Pageable.class)
        );
    }

    @Test
    void managerCannotListFeedbackForUnassignedBranch() {
        authenticate(Role.MANAGER, restaurantA);

        when(managerBranches.findByUserId(userId))
                .thenReturn(List.of(new ManagerBranch(userId, branchA)));

        when(branches.findById(branchB))
                .thenReturn(Optional.of(branch(branchB, restaurantA)));

        assertThrows(
                ApiException.class,
                () -> service.list(
                        branchB, null, null, null, null, null, null, 0, 20
                )
        );

        verify(feedbacks, never()).findAll(
                org.mockito.ArgumentMatchers
                        .<Specification<com.spiceroute.feedback.domain.Feedback>>any(),
                any(Pageable.class)
        );
    }

    @Test
    void managerWithNoAssignedBranchesCanOnlyQueryAnEmptyScope() {
        authenticate(Role.MANAGER, restaurantA);

        when(managerBranches.findByUserId(userId))
                .thenReturn(List.of());

        stubEmptyFeedbackPage();

        FeedbackPageResponse response = service.list(
                null, null, null, null, null, null, null, 0, 20
        );

        assertNotNull(response);

        verify(feedbacks).findAll(
                org.mockito.ArgumentMatchers
                        .<Specification<com.spiceroute.feedback.domain.Feedback>>any(),
                any(Pageable.class)
        );
    }

    @Test
    void ownerCannotListFeedbackForAnotherRestaurantsBranch() {
        authenticate(Role.OWNER, restaurantA);

        when(branches.findById(branchB))
                .thenReturn(Optional.of(branch(branchB, restaurantB)));

        assertThrows(
                ApiException.class,
                () -> service.list(
                        branchB, null, null, null, null, null, null, 0, 20
                )
        );

        verify(feedbacks, never()).findAll(
                org.mockito.ArgumentMatchers
                        .<Specification<com.spiceroute.feedback.domain.Feedback>>any(),
                any(Pageable.class)
        );
    }

    @Test
    void ownerCannotListFeedbackUsingAnotherRestaurantsTable() {
        authenticate(Role.OWNER, restaurantA);

        when(tables.findById(tableB))
                .thenReturn(Optional.of(table(tableB, restaurantB, branchB)));

        assertThrows(
                ApiException.class,
                () -> service.list(
                        null, tableB, null, null, null, null, null, 0, 20
                )
        );

        verify(feedbacks, never()).findAll(
                org.mockito.ArgumentMatchers
                        .<Specification<com.spiceroute.feedback.domain.Feedback>>any(),
                any(Pageable.class)
        );
    }

    @Test
    void managerCannotListFeedbackUsingTableFromUnassignedBranch() {
        authenticate(Role.MANAGER, restaurantA);

        when(managerBranches.findByUserId(userId))
                .thenReturn(List.of(new ManagerBranch(userId, branchA)));

        when(tables.findById(tableB))
                .thenReturn(Optional.of(table(tableB, restaurantA, branchB)));

        assertThrows(
                ApiException.class,
                () -> service.list(
                        null, tableB, null, null, null, null, null, 0, 20
                )
        );

        verify(feedbacks, never()).findAll(
                org.mockito.ArgumentMatchers
                        .<Specification<com.spiceroute.feedback.domain.Feedback>>any(),
                any(Pageable.class)
        );
    }

    @Test
    void managerStatsRejectUnassignedBranchBeforeCounting() {
        authenticate(Role.MANAGER, restaurantA);

        when(managerBranches.findByUserId(userId))
                .thenReturn(List.of(new ManagerBranch(userId, branchA)));

        when(branches.findById(branchB))
                .thenReturn(Optional.of(branch(branchB, restaurantA)));

        assertThrows(
                ApiException.class,
                () -> service.stats(branchB)
        );

        verify(feedbackStats, never()).aggregate(any(), anyBoolean(), any(), anySet());
        verify(feedbackStats, never()).aggregate(any(), anyBoolean(), any(), anySet());
    }

    @Test
    void ownerStatsRejectForeignBranchBeforeCounting() {
        authenticate(Role.OWNER, restaurantA);

        when(branches.findById(branchB))
                .thenReturn(Optional.of(branch(branchB, restaurantB)));

        assertThrows(
                ApiException.class,
                () -> service.stats(branchB)
        );

        verify(feedbackStats, never()).aggregate(any(), anyBoolean(), any(), anySet());
        verify(feedbackStats, never()).aggregate(any(), anyBoolean(), any(), anySet());
    }

    @Test
    void ownerStatsUsesOnlyOwnRestaurant() {
        authenticate(Role.OWNER, restaurantA);
        FeedbackStatsResponse expected = new FeedbackStatsResponse(2, 4.5, 1, 1, 0, 0, 0);
        when(feedbackStats.aggregate(restaurantA, false, null, null)).thenReturn(expected);

        FeedbackStatsResponse response = service.stats(null);

        assertEquals(expected, response);
        verify(feedbackStats).aggregate(restaurantA, false, null, null);
    }

    @Test
    void managerStatsUsesOnlyAssignedBranches() {
        authenticate(Role.MANAGER, restaurantA);
        when(managerBranches.findByUserId(userId))
                .thenReturn(List.of(new ManagerBranch(userId, branchA), new ManagerBranch(userId, branchB)));
        FeedbackStatsResponse expected = new FeedbackStatsResponse(1, 5.0, 1, 0, 0, 0, 0);
        when(feedbackStats.aggregate(restaurantA, false, null, Set.of(branchA, branchB)))
                .thenReturn(expected);

        FeedbackStatsResponse response = service.stats(null);

        assertEquals(expected, response);
        verify(feedbackStats).aggregate(restaurantA, false, null, Set.of(branchA, branchB));
    }

    @Test
    void managerStatsWithNoAssignmentsUsesEmptyScope() {
        authenticate(Role.MANAGER, restaurantA);

        when(managerBranches.findByUserId(userId))
                .thenReturn(List.of());

        FeedbackStatsResponse response = service.stats(null);

        assertEquals(0, response.totalFeedback());
        assertNull(response.averageRating());
        verify(feedbackStats, never()).aggregate(any(), anyBoolean(), any(), anySet());
        verify(feedbackStats, never()).aggregate(any(), anyBoolean(), any(), anySet());
    }

    @Test
    void superAdminCanListFeedbackAcrossRestaurants() {
        authenticate(Role.SUPER_ADMIN, null);

        stubEmptyFeedbackPage();

        FeedbackPageResponse response = service.list(
                branchB, null, null, null, null, null, null, 0, 20
        );

        assertNotNull(response);
        assertEquals(0, response.totalElements());

        verify(feedbacks).findAll(
                org.mockito.ArgumentMatchers
                        .<Specification<com.spiceroute.feedback.domain.Feedback>>any(),
                any(Pageable.class)
        );
        verify(managerBranches, never()).findByUserId(any());
        verify(branches, never()).findById(any());
    }

    @Test
    void superAdminCanListFeedbackUsingAnotherRestaurantsTable() {
        authenticate(Role.SUPER_ADMIN, null);

        when(tables.findById(tableB))
                .thenReturn(Optional.of(table(tableB, restaurantB, branchB)));

        stubEmptyFeedbackPage();

        FeedbackPageResponse response = service.list(
                null, tableB, null, null, null, null, null, 0, 20
        );

        assertNotNull(response);
        assertEquals(0, response.totalElements());

        verify(feedbacks).findAll(
                org.mockito.ArgumentMatchers
                        .<Specification<com.spiceroute.feedback.domain.Feedback>>any(),
                any(Pageable.class)
        );
        verify(tables).findById(tableB);
        verify(managerBranches, never()).findByUserId(any());
    }

    @Test
    void superAdminStatsAccessesCrossRestaurantBranch() {
        authenticate(Role.SUPER_ADMIN, null);

        // SUPER_ADMIN skips branch validation entirely, so no branch lookup occurs
        when(feedbackStats.aggregate(null, true, branchB, null))
                .thenReturn(new FeedbackStatsResponse(0, null, 0, 0, 0, 0, 0));

        FeedbackStatsResponse response = service.stats(branchB);

        assertNotNull(response);
        assertEquals(0, response.totalFeedback());

        verify(feedbackStats).aggregate(null, true, branchB, null);
        verify(feedbackStats, never()).aggregate(any(), anyBoolean(), any(), anySet());
        verify(branches, never()).findById(any());
        verify(managerBranches, never()).findByUserId(any());
    }
}
