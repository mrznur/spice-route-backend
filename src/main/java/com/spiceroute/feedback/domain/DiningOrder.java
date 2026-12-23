package com.spiceroute.feedback.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "orders")
public class DiningOrder {
    @Id private UUID id;
    @Column(name="restaurant_id", nullable=false, updatable=false) private UUID restaurantId;
    @Column(name="branch_id", nullable=false, updatable=false) private UUID branchId;
    @Column(name="table_id", nullable=false, updatable=false) private UUID tableId;
    @Column(name="dining_session_id", nullable=false, updatable=false, unique=true) private UUID diningSessionId;
    @Column(name="order_number", nullable=false, unique=true, length=32) private String orderNumber;
    @Enumerated(EnumType.STRING) @Column(nullable=false, length=20) private OrderStatus status;
    @Column(name="customer_note", length=500) private String customerNote;
    @Column(name="preparation_timer_enabled", nullable=false) private boolean preparationTimerEnabled = true;
    @Column(name="customer_timer_visible", nullable=false) private boolean customerTimerVisible = true;
    @Column(name="preparation_minutes", nullable=false) private int preparationMinutes = 20;
    @Column(name="preparation_started_at") private Instant preparationStartedAt;
    @Column(name="subtotal_bdt", nullable=false, precision=12, scale=2) private BigDecimal subtotalBdt;
    @Column(name="total_bdt", nullable=false, precision=12, scale=2) private BigDecimal totalBdt;
    @Column(name="created_at", nullable=false, updatable=false) private Instant createdAt;
    @Column(name="updated_at", nullable=false) private Instant updatedAt;
    @PrePersist void create(){ Instant n=Instant.now(); if(createdAt==null)createdAt=n; updatedAt=n; }
    @PreUpdate void update(){ updatedAt=Instant.now(); }
    public UUID getId(){return id;} public void setId(UUID v){id=v;}
    public UUID getRestaurantId(){return restaurantId;} public void setRestaurantId(UUID v){restaurantId=v;}
    public UUID getBranchId(){return branchId;} public void setBranchId(UUID v){branchId=v;}
    public UUID getTableId(){return tableId;} public void setTableId(UUID v){tableId=v;}
    public UUID getDiningSessionId(){return diningSessionId;} public void setDiningSessionId(UUID v){diningSessionId=v;}
    public String getOrderNumber(){return orderNumber;} public void setOrderNumber(String v){orderNumber=v;}
    public OrderStatus getStatus(){return status;} public void setStatus(OrderStatus v){status=v;}
    public String getCustomerNote(){return customerNote;} public void setCustomerNote(String v){customerNote=v;}
    public boolean isPreparationTimerEnabled(){return preparationTimerEnabled;} public void setPreparationTimerEnabled(boolean v){preparationTimerEnabled=v;}
    public boolean isCustomerTimerVisible(){return customerTimerVisible;} public void setCustomerTimerVisible(boolean v){customerTimerVisible=v;}
    public int getPreparationMinutes(){return preparationMinutes;} public void setPreparationMinutes(int v){preparationMinutes=v;}
    public Instant getPreparationStartedAt(){return preparationStartedAt;} public void setPreparationStartedAt(Instant v){preparationStartedAt=v;}
    public BigDecimal getSubtotalBdt(){return subtotalBdt;} public void setSubtotalBdt(BigDecimal v){subtotalBdt=v;}
    public BigDecimal getTotalBdt(){return totalBdt;} public void setTotalBdt(BigDecimal v){totalBdt=v;}
    public Instant getCreatedAt(){return createdAt;}
}
