package com.spiceroute.feedback.menu;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Tag(name = "Menu", description = "Restaurant menu categories and items")
@RestController
@RequestMapping("/api/menu")
@PreAuthorize("hasAnyRole('OWNER','MANAGER')")
public class MenuController {
    private final MenuService service;

    public MenuController(MenuService service) { this.service = service; }

    @GetMapping("/categories")
    public List<MenuCategoryResponse> listCategories() { return service.listCategories(); }

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    public MenuCategoryResponse createCategory(@Valid @RequestBody MenuCategoryRequest request) {
        return service.createCategory(request);
    }

    @PutMapping("/categories/{id}")
    public MenuCategoryResponse updateCategory(
            @PathVariable UUID id, @Valid @RequestBody MenuCategoryRequest request) {
        return service.updateCategory(id, request);
    }

    @GetMapping("/items")
    public List<MenuItemResponse> listItems(@RequestParam(required = false) UUID categoryId) {
        return service.listItems(categoryId);
    }

    @PostMapping("/items")
    @ResponseStatus(HttpStatus.CREATED)
    public MenuItemResponse createItem(@Valid @RequestBody MenuItemRequest request) {
        return service.createItem(request);
    }

    @PutMapping("/items/{id}")
    public MenuItemResponse updateItem(
            @PathVariable UUID id, @Valid @RequestBody MenuItemRequest request) {
        return service.updateItem(id, request);
    }
}