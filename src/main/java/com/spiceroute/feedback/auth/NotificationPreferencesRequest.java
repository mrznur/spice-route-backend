package com.spiceroute.feedback.auth;

public record NotificationPreferencesRequest(
        boolean emailNotifications,
        boolean pushNotifications,
        boolean weeklyReports,
        boolean marketingEmails
) {}
