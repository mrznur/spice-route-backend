package com.spiceroute.feedback.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "branch_menu_item_overrides",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_branch_menu_item_overrides_branch_item",
                columnNames = {"branch_id", "menu_item_id"}))
public class BranchMenuItemOverride {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "branch_id", nullable = false, updatable = false)
    private UUID branchId;

    @Column(name = "menu_item_id", nullable = false, updatable = false)
    private UUID menuItemId;

    @Column(precision = 12, scale = 2)
    private BigDecimal price;

    @Column(name = "is_available")
    private Boolean available;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getBranchId() { return branchId; }
    public void setBranchId(UUID value) { branchId = value; }
    public UUID getMenuItemId() { return menuItemId; }
    public void setMenuItemId(UUID value) { menuItemId = value; }
    public BigDecimal getPrice() { return price; }
    public void setPrice(BigDecimal value) { price = value; }
    public Boolean getAvailable() { return available; }
    public void setAvailable(Boolean value) { available = value; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
