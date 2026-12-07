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
    private final AiUsageService usageService;

    public AiController(
            AiSummaryService service,
            AiUsageService usageService
    ) {
        this.service = service;
        this.usageService = usageService;
    }

    @PostMapping("/summary")
    public AiSummaryResponse summarise(
            @Valid @RequestBody AiSummaryRequest req
    ) {
        return service.summarise(req);
    }

    @GetMapping("/usage")
    public AiUsageResponse getUsage() {
        return usageService.getCurrentUsage();
    }
}
