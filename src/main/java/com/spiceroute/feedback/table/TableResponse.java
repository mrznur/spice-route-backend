package com.spiceroute.feedback.table;

import com.spiceroute.feedback.domain.DiningTable;
import java.time.Instant;
import java.util.UUID;

public record TableResponse(
        UUID id,
        UUID branchId,
        String label,
        String qrToken,
        boolean active,
        Instant createdAt,
        UUID activeSessionId,
        Instant sessionOpenedAt,
        String orderStatus,
        String orderNumber
) {
    public TableResponse(UUID id, UUID branchId, String label, String qrToken, boolean active, Instant createdAt) {
        this(id, branchId, label, qrToken, active, createdAt, null, null, null, null);
    }

    public static TableResponse from(DiningTable table) {
        return new TableResponse(table.getId(), table.getBranchId(), table.getLabel(), table.getQrToken(),
                table.isActive(), table.getCreatedAt());
    }
}
