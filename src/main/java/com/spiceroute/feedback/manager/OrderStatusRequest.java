package com.spiceroute.feedback.manager;
import com.spiceroute.feedback.domain.OrderStatus;
import jakarta.validation.constraints.NotNull;
public record OrderStatusRequest(@NotNull OrderStatus status) {}
