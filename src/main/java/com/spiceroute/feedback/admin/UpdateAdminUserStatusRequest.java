package com.spiceroute.feedback.admin;

import jakarta.validation.constraints.NotNull;

public record UpdateAdminUserStatusRequest(
        @NotNull Boolean active
) {}
