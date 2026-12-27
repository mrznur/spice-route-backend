package com.spiceroute.feedback.manager;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record KitchenTicketResponse(UUID id, String orderNumber, String tableLabel,
        String status, Instant createdAt, List<Item> items) {
    public record Item(UUID id, String name, int quantity, String specialInstructions,
            String preparationStatus) {}
}
