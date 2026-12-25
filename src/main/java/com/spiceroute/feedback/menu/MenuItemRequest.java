package com.spiceroute.feedback.menu;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;

public record MenuItemRequest(
        @NotNull UUID categoryId,
        @NotBlank @Size(max = 120) String name,
        @Size(max = 500) String description,
        @NotNull @DecimalMin("0.00") BigDecimal price,
        @DecimalMin("0.00") @DecimalMax("100.00") BigDecimal discountPercent,
        @Size(max = 2048) String imageUrl,
        Boolean active,
        Boolean available,
        Integer sortOrder
) {}