package com.spiceroute.feedback.manager;

import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.User;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record StaffResponse(
        UUID id, String name, String email, String role, boolean active,
        Instant createdAt, List<ManagerResponse.BranchInfo> branches
) {
    public static StaffResponse from(User user, List<Branch> branches) {
        return new StaffResponse(user.getId(), user.getName(), user.getEmail(),
                user.getRole().name(), user.isActive(), user.getCreatedAt(),
                branches.stream().map(ManagerResponse.BranchInfo::from).toList());
    }
}
