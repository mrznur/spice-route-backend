package com.spiceroute.feedback.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "menu_items")
public class MenuItem {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(name = "restaurant_id", nullable = false, updatable = false)
    private UUID restaurantId;
    @Column(name = "category_id", nullable = false)
    private UUID categoryId;
    @Column(nullable = false, length = 120)
    private String name;
    @Column(length = 500)
    private String description;
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal price;
    @Column(name = "discount_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal discountPercent = BigDecimal.ZERO;
    @Column(name = "image_url", length = 2048)
    private String imageUrl;
    @Column(name = "image_data", columnDefinition = "BYTEA")
    private byte[] imageData;
    @Column(name = "image_mime_type", length = 100)
    private String imageMimeType;
    @Column(name = "image_filename", length = 255)
    private String imageFilename;
    @Column(name = "image_size")
    private Long imageSize;
    @Column(name = "is_active", nullable = false)
    private boolean active = true;
    @Column(name = "is_available", nullable = false)
    private boolean available = true;
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        if (discountPercent == null) discountPercent = BigDecimal.ZERO;
        updatedAt = now;
    }
    @PreUpdate void onUpdate() { updatedAt = Instant.now(); }

    public UUID getId() { return id; }
    public UUID getRestaurantId() { return restaurantId; }
    public void setRestaurantId(UUID v) { restaurantId = v; }
    public UUID getCategoryId() { return categoryId; }
    public void setCategoryId(UUID v) { categoryId = v; }
    public String getName() { return name; }
    public void setName(String v) { name = v; }
    public String getDescription() { return description; }
    public void setDescription(String v) { description = v; }
    public BigDecimal getPrice() { return price; }
    public void setPrice(BigDecimal v) { price = v; }
    public BigDecimal getDiscountPercent() { return discountPercent == null ? BigDecimal.ZERO : discountPercent; }
    public void setDiscountPercent(BigDecimal v) { discountPercent = v == null ? BigDecimal.ZERO : v; }
    public BigDecimal getDiscountedPrice() {
        return price.multiply(BigDecimal.ONE.subtract(getDiscountPercent()
                .divide(new BigDecimal("100"), 4, java.math.RoundingMode.HALF_UP)))
                .setScale(2, java.math.RoundingMode.HALF_UP);
    }
    public String getImageUrl() { return imageUrl; }
    public void setImageUrl(String v) { imageUrl = v; }
    public byte[] getImageData() { return imageData; }
    public void setImageData(byte[] v) { imageData = v; }
    public String getImageMimeType() { return imageMimeType; }
    public void setImageMimeType(String v) { imageMimeType = v; }
    public String getImageFilename() { return imageFilename; }
    public void setImageFilename(String v) { imageFilename = v; }
    public Long getImageSize() { return imageSize; }
    public void setImageSize(Long v) { imageSize = v; }
    public boolean hasImage() { return imageData != null && imageData.length > 0; }
    public boolean isActive() { return active; }
    public void setActive(boolean v) { active = v; }
    public boolean isAvailable() { return available; }
    public void setAvailable(boolean v) { available = v; }
    public int getSortOrder() { return sortOrder; }
    public void setSortOrder(int v) { sortOrder = v; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}