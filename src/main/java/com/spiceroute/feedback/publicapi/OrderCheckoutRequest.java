package com.spiceroute.feedback.publicapi;
import jakarta.validation.constraints.*;
public record OrderCheckoutRequest(
 @NotBlank @Size(max=150) String customerName,
 @NotBlank @Email @Size(max=254) String customerEmail,
 @NotBlank @Size(max=30) String customerPhone,
 @NotBlank @Size(max=255) String customerAddress,
 @NotBlank @Size(max=100) String customerCity,
 @NotBlank @Size(max=20) String customerPostalCode
) {}
