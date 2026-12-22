package com.spiceroute.feedback.manager;

import com.spiceroute.feedback.branch.BranchService;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.repository.DiningSessionRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class DiningSessionManagementService {

    private final BranchService branches;
    private final DiningSessionRepository sessions;

    public DiningSessionManagementService(
            BranchService branches,
            DiningSessionRepository sessions
    ) {
        this.branches = branches;
        this.sessions = sessions;
    }

    /**
     * Closes an open session within the caller's accessible branch.
     * Repeated close requests are intentionally idempotent.
     */
    @Transactional
    public void close(UUID branchId, UUID sessionId) {
        Branch branch = branches.requireAccessible(branchId);

        int updated = sessions.closeOpenSession(
                sessionId, branch.getRestaurantId(), branch.getId());

        if (updated == 1) {
            return;
        }

        if (sessions.existsByIdAndRestaurantIdAndBranchId(
                sessionId, branch.getRestaurantId(), branch.getId())) {
            return;
        }

        throw new ApiException(HttpStatus.NOT_FOUND, "Dining session not found");
    }
}
