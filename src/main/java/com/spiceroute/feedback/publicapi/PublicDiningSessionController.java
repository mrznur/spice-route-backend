package com.spiceroute.feedback.publicapi;

import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Public", description = "No-auth endpoints for customer QR scanning and dining sessions")
@RestController
@RequestMapping("/api/public/tables")
public class PublicDiningSessionController {

    private final PublicDiningSessionService service;

    public PublicDiningSessionController(PublicDiningSessionService service) {
        this.service = service;
    }

    @PostMapping("/{qrToken}/sessions")
    public PublicDiningSessionResponse openOrReuse(@PathVariable String qrToken) {
        return service.openOrReuse(qrToken);
    }
}
