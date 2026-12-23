package com.spiceroute.feedback.manager;
import com.spiceroute.feedback.domain.OrderStatus;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;
@Tag(name="Orders",description="Branch order preparation and status management")
@RestController
@RequestMapping("/api/branches/{branchId}/orders")
@PreAuthorize("hasAnyRole('OWNER','MANAGER')")
public class OrderManagementController {
 private final OrderManagementService service;
 public OrderManagementController(OrderManagementService service){this.service=service;}
 @GetMapping public List<ManagedOrderResponse> list(@PathVariable UUID branchId){return service.list(branchId);}
 @PatchMapping("/{orderId}/status") public ManagedOrderResponse update(@PathVariable UUID branchId,@PathVariable UUID orderId,@Valid @RequestBody OrderStatusRequest request){return service.updateStatus(branchId,orderId,request.status());}
}
