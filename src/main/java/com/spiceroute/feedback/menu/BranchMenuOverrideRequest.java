package com.spiceroute.feedback.menu;

import jakarta.validation.constraints.DecimalMin;
import java.math.BigDecimal;

public record BranchMenuOverrideRequest(
        @DecimalMin(value = "0.00", message = "Price must be zero or greater")
        BigDecimal price,
        Boolean available
) {
}
