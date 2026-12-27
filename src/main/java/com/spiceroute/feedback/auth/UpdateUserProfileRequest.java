package com.spiceroute.feedback.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateUserProfileRequest(
        @NotBlank @Size(max = 150) String name,
        @Size(max = 30) String phone
) {}
