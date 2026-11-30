package com.spiceroute.feedback.branch;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record BranchRequest(
        @NotBlank @Size(max = 150) String name,
        @Size(max = 255) String address,
        Boolean active,
        UUID restaurantId
) {}