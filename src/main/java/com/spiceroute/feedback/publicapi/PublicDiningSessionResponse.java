package com.spiceroute.feedback.publicapi;

import com.spiceroute.feedback.domain.DiningSession;

import java.time.Instant;

public record PublicDiningSessionResponse(
        String sessionToken,
        String status,
        Instant openedAt,
        String restaurantName,
        String branchName,
        String tableLabel
) {
    public static PublicDiningSessionResponse from(
            DiningSession session,
            String restaurantName,
            String branchName,
            String tableLabel
    ) {
        return new PublicDiningSessionResponse(
                session.getPublicToken(),
                session.getStatus().name(),
                session.getOpenedAt(),
                restaurantName,
                branchName,
                tableLabel
        );
    }
}
