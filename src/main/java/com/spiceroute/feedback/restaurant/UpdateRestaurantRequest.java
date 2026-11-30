
package com.spiceroute.feedback.restaurant;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateRestaurantRequest(
        @NotBlank
        @Size(min = 2, max = 150)
        String name,

        @Size(max = 500)
        @Pattern(
                regexp = "^$|^https?://.+",
                message = "Logo URL must start with http:// or https://"
        )
        String logoUrl,

        @Pattern(
                regexp = "^$|^#[0-9a-fA-F]{6}$",
                message = "Primary color must be a valid hex color, e.g. #2563EB"
        )
        String primaryColor
) {}
