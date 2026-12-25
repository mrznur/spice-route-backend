package com.spiceroute.feedback.menu;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Tag(name = "Branch Menu Overrides", description = "Branch-specific menu prices and availability")
@RestController
@RequestMapping("/api/branches/{branchId}/menu-overrides")
@PreAuthorize("hasAnyRole('OWNER','MANAGER')")
public class BranchMenuOverrideController {
    private final BranchMenuOverrideService service;

    public BranchMenuOverrideController(BranchMenuOverrideService service) {
        this.service = service;
    }

    @GetMapping
    public List<BranchMenuOverrideResponse> list(@PathVariable UUID branchId) {
        return service.list(branchId);
    }

    @PutMapping("/{menuItemId}")
    public BranchMenuOverrideResponse update(
            @PathVariable UUID branchId,
            @PathVariable UUID menuItemId,
            @Valid @RequestBody BranchMenuOverrideRequest request) {
        return service.update(branchId, menuItemId, request);
    }

    @DeleteMapping("/{menuItemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(@PathVariable UUID branchId, @PathVariable UUID menuItemId) {
        service.reset(branchId, menuItemId);
    }
}
