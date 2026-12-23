package com.spiceroute.feedback.publicapi;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;
public record PlaceOrderRequest(@NotEmpty @Size(max=40) List<@Valid Item> items,
 @Size(max=500) String customerNote) {
 public record Item(@NotNull UUID menuItemId,@Min(1) @Max(50) int quantity,@Size(max=300) String specialInstructions) {}
}
