package com.spiceroute.feedback.auth;

import com.spiceroute.feedback.domain.Role;

import java.time.Instant;
import java.util.UUID;

public record UserProfileResponse(
        UUID id,
        String name,
        String email,
        Role role,
        UUID restaurantId,
        boolean active,
        Instant createdAt,
        String phone,
        boolean hasAvatar,
        String restaurantName,
        boolean emailNotifications,
        boolean pushNotifications,
        boolean weeklyReports,
        boolean marketingEmails
) {}
