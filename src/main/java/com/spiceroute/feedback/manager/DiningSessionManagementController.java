package com.spiceroute.feedback.manager;

import com.spiceroute.feedback.security.CurrentUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@Tag(name = "Dining Sessions", description = "Restaurant dining-session operations")
@RestController
@RequestMapping("/api/branches/{branchId}/dining-sessions")
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'OWNER', 'MANAGER')")
public class DiningSessionManagementController {

    private final DiningSessionManagementService service;

    public DiningSessionManagementController(DiningSessionManagementService service) {
        this.service = service;
    }

    @PostMapping("/{sessionId}/cash-payment")
    public CashSettlementResponse recordCashPayment(
            @PathVariable UUID branchId,
            @PathVariable UUID sessionId
    ) {
        return service.recordCashPayment(branchId, sessionId, CurrentUser.get().userId());
    }

    @PostMapping("/{sessionId}/close")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void close(
            @PathVariable UUID branchId,
            @PathVariable UUID sessionId
    ) {
        service.close(branchId, sessionId);
    }
}
