package com.spiceroute.feedback.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank
        @Size(max = 150)
        String name,

        @NotBlank
        @Email
        @Size(max = 255)
        String email,

        @NotBlank
        @Size(min = 8, max = 72, message = "Password must be 8-72 characters")
        @Pattern(
                regexp = "^[\\x20-\\x7E]+$",
                message = "Password must contain printable ASCII characters only"
        )
        String password,

        @NotBlank
        @Size(max = 150)
        String restaurantName
) {}