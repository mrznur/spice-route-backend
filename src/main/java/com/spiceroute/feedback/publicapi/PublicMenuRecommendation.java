package com.spiceroute.feedback.publicapi;

import java.util.UUID;

public record PublicMenuRecommendation(
        UUID id,
        String name,
        String label,
        String reason
) {
}
