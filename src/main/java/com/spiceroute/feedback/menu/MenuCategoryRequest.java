package com.spiceroute.feedback.menu;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
public record MenuCategoryRequest(@NotBlank @Size(max=80) String name, Integer sortOrder, Boolean active) {}