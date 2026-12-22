package com.spiceroute.feedback.publicapi;

import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Public", description = "No-auth endpoints for customer QR scanning and feedback")
@RestController
@RequestMapping("/api/public/tables")
public class PublicMenuController {
    private final PublicMenuService service;

    public PublicMenuController(PublicMenuService service) {
        this.service = service;
    }

    @GetMapping("/{qrToken}/menu")
    public PublicMenuResponse getMenu(@PathVariable String qrToken) {
        return service.getMenu(qrToken);
    }
}
