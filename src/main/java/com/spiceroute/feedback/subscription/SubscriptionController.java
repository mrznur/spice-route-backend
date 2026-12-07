package com.spiceroute.feedback.subscription;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import io.swagger.v3.oas.annotations.tags.Tag;

import com.spiceroute.feedback.security.CurrentUser;

@Tag(name = "Subscriptions", description = "Subscription plans and management")
@RestController
@RequestMapping("/api/subscription")
public class SubscriptionController {

    private final SubscriptionService service;

    public SubscriptionController(SubscriptionService service) {
        this.service = service;
    }

    @GetMapping("/plans")
    public List<SubscriptionPlanResponse> getPlans() {
        return service.getPublicPlans();
    }

    @GetMapping("/me")
    @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
    public SubscriptionResponse getCurrentSubscription() {
        return service.getCurrentSubscription(CurrentUser.restaurantId());
    }

    @PostMapping("/trial")
    @PreAuthorize("hasRole('OWNER')")
    @ResponseStatus(HttpStatus.OK)
    public SubscriptionResponse startTrial() {
        return service.startGrowthTrial(CurrentUser.restaurantId());
    }

        @PostMapping("/resume")
    @PreAuthorize("hasRole('OWNER')")
    @ResponseStatus(HttpStatus.OK)
    public SubscriptionResponse resume() {
        return service.resumeSubscription(CurrentUser.restaurantId());
    }
    
    @PostMapping("/cancel")
    @PreAuthorize("hasRole('OWNER')")
    @ResponseStatus(HttpStatus.OK)
    public SubscriptionResponse cancel() {
        return service.cancelSubscription(CurrentUser.restaurantId());
    }
}