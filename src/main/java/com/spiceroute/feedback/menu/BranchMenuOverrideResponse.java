package com.spiceroute.feedback.menu;

import java.math.BigDecimal;
import java.util.UUID;

public record BranchMenuOverrideResponse(
        UUID menuItemId,
        UUID categoryId,
        String itemName,
        BigDecimal catalogPrice,
        boolean catalogAvailable,
        BigDecimal overridePrice,
        Boolean overrideAvailable,
        BigDecimal effectivePrice,
        boolean effectiveAvailable
) {
}
