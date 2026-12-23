package com.spiceroute.feedback.branch;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;

import java.util.UUID;

public record BranchRequest(
        @NotBlank @Size(max = 150) String name,
        @Size(max = 255) String address,
        Boolean active,
        UUID restaurantId,
        Boolean orderTimerEnabled,
        Boolean orderTimerCustomerVisible,
        @Min(1) @Max(240) Integer defaultPreparationMinutes
) {
    public BranchRequest(String name, String address, Boolean active, UUID restaurantId) {
        this(name, address, active, restaurantId, null, null, null);
    }
}