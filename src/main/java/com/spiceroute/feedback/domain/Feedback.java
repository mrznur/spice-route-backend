package com.spiceroute.feedback.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "feedbacks")
public class Feedback {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "restaurant_id", nullable = false, updatable = false)
    private UUID restaurantId;

    @Column(name = "branch_id", nullable = false, updatable = false)
    private UUID branchId;

    @Column(name = "table_id", nullable = false, updatable = false)
    private UUID tableId;

    @Column(nullable = false)
    private short rating;

    @Column(columnDefinition = "TEXT")
    private String comment;

    @Column(name = "food_rating")
    private Short foodRating;

    @Column(name = "food_comment", columnDefinition = "TEXT")
    private String foodComment;

    @Column(name = "service_rating")
    private Short serviceRating;

    @Column(name = "service_comment", columnDefinition = "TEXT")
    private String serviceComment;

    @Column(name = "ambience_rating")
    private Short ambienceRating;

    @Column(name = "ambience_comment", columnDefinition = "TEXT")
    private String ambienceComment;

    @Column(name = "customer_name")
    private String customerName;

    @Column(name = "customer_phone")
    private String customerPhone;

    @Column(name = "is_anonymous", nullable = false)
    private boolean anonymous = false;

    @Column(nullable = false, length = 10)
    private String language = "en";

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    public UUID getId() { return id; }

    public UUID getRestaurantId() { return restaurantId; }
    public void setRestaurantId(UUID restaurantId) { this.restaurantId = restaurantId; }

    public UUID getBranchId() { return branchId; }
    public void setBranchId(UUID branchId) { this.branchId = branchId; }

    public UUID getTableId() { return tableId; }
    public void setTableId(UUID tableId) { this.tableId = tableId; }

    public short getRating() { return rating; }
    public void setRating(short rating) { this.rating = rating; }

    public String getComment() { return comment; }
    public void setComment(String comment) { this.comment = comment; }

    public Short getFoodRating() { return foodRating; }
    public void setFoodRating(Short foodRating) { this.foodRating = foodRating; }

    public String getFoodComment() { return foodComment; }
    public void setFoodComment(String foodComment) { this.foodComment = foodComment; }

    public Short getServiceRating() { return serviceRating; }
    public void setServiceRating(Short serviceRating) { this.serviceRating = serviceRating; }

    public String getServiceComment() { return serviceComment; }
    public void setServiceComment(String serviceComment) { this.serviceComment = serviceComment; }

    public Short getAmbienceRating() { return ambienceRating; }
    public void setAmbienceRating(Short ambienceRating) { this.ambienceRating = ambienceRating; }

    public String getAmbienceComment() { return ambienceComment; }
    public void setAmbienceComment(String ambienceComment) { this.ambienceComment = ambienceComment; }

    public String getCustomerName() { return customerName; }
    public void setCustomerName(String customerName) { this.customerName = customerName; }

    public String getCustomerPhone() { return customerPhone; }
    public void setCustomerPhone(String customerPhone) { this.customerPhone = customerPhone; }

    public boolean isAnonymous() { return anonymous; }
    public void setAnonymous(boolean anonymous) { this.anonymous = anonymous; }

    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = language; }

    public Instant getCreatedAt() { return createdAt; }
}