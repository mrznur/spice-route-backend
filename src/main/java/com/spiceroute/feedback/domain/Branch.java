package com.spiceroute.feedback.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "branches")
public class Branch {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "restaurant_id", nullable = false, updatable = false)
    private UUID restaurantId;

    @Column(nullable = false)
    private String name;

    private String address;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "order_timer_enabled", nullable = false)
    private boolean orderTimerEnabled = true;

    @Column(name = "order_timer_customer_visible", nullable = false)
    private boolean orderTimerCustomerVisible = true;

    @Column(name = "default_preparation_minutes", nullable = false)
    private int defaultPreparationMinutes = 20;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getRestaurantId() { return restaurantId; }
    public void setRestaurantId(UUID restaurantId) { this.restaurantId = restaurantId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public boolean isOrderTimerEnabled() { return orderTimerEnabled; }
    public void setOrderTimerEnabled(boolean value) { this.orderTimerEnabled = value; }
    public boolean isOrderTimerCustomerVisible() { return orderTimerCustomerVisible; }
    public void setOrderTimerCustomerVisible(boolean value) { this.orderTimerCustomerVisible = value; }
    public int getDefaultPreparationMinutes() { return defaultPreparationMinutes; }
    public void setDefaultPreparationMinutes(int value) { this.defaultPreparationMinutes = value; }
    public Instant getCreatedAt() { return createdAt; }
}
