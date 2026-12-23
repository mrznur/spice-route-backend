package com.spiceroute.feedback.branch;

import com.spiceroute.feedback.domain.Branch;

import java.time.Instant;
import java.util.UUID;

public record BranchResponse(UUID id, String name, String address, boolean active, Instant createdAt, boolean orderTimerEnabled, boolean orderTimerCustomerVisible, int defaultPreparationMinutes) {
    public static BranchResponse from(Branch b) {
        return new BranchResponse(b.getId(), b.getName(), b.getAddress(), b.isActive(), b.getCreatedAt(), b.isOrderTimerEnabled(), b.isOrderTimerCustomerVisible(), b.getDefaultPreparationMinutes());
    }
}
