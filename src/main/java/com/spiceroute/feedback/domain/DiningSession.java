package com.spiceroute.feedback.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "dining_sessions")
public class DiningSession {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @Column(name = "restaurant_id", nullable = false, updatable = false)
    private UUID restaurantId;

    @Column(name = "branch_id", nullable = false, updatable = false)
    private UUID branchId;

    @Column(name = "table_id", nullable = false, updatable = false)
    private UUID tableId;

    @Column(name = "public_token", nullable = false, unique = true, updatable = false)
    private String publicToken;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private DiningSessionStatus status = DiningSessionStatus.OPEN;

    @Column(name = "opened_at", nullable = false, updatable = false)
    private Instant openedAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    protected DiningSession() {
    }

    public UUID getId() { return id; }
    public UUID getRestaurantId() { return restaurantId; }
    public UUID getBranchId() { return branchId; }
    public UUID getTableId() { return tableId; }
    public String getPublicToken() { return publicToken; }
    public DiningSessionStatus getStatus() { return status; }
    public Instant getOpenedAt() { return openedAt; }
    public Instant getClosedAt() { return closedAt; }

    public void setId(UUID id) { this.id = id; }
    public void setRestaurantId(UUID restaurantId) { this.restaurantId = restaurantId; }
    public void setBranchId(UUID branchId) { this.branchId = branchId; }
    public void setTableId(UUID tableId) { this.tableId = tableId; }
    public void setPublicToken(String publicToken) { this.publicToken = publicToken; }
    public void setStatus(DiningSessionStatus status) { this.status = status; }
    public void setOpenedAt(Instant openedAt) { this.openedAt = openedAt; }
    public void setClosedAt(Instant closedAt) { this.closedAt = closedAt; }
}
