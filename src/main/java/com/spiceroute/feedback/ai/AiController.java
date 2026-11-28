
package com.spiceroute.feedback.ai;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@Tag(name = "AI Insights", description = "AI-powered feedback analysis and summaries")
@RestController
@RequestMapping("/api/ai")
@PreAuthorize("hasAnyRole('SUPER_ADMIN','OWNER','MANAGER')")
public class AiController {

    private final AiSummaryService service;

    public AiController(AiSummaryService service) {
        this.service = service;
    }

    @PostMapping("/summary")
    public AiSummaryResponse summarise(
            @Valid @RequestBody AiSummaryRequest req
    ) {
        return service.summarise(req);
    }
}
