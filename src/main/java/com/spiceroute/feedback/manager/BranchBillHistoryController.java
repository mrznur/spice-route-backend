package com.spiceroute.feedback.manager;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
@Tag(name="Bills",description="Branch bill and payment history")
@RestController
@RequestMapping("/api/branches/{branchId}/bills")
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'OWNER', 'MANAGER')")
public class BranchBillHistoryController {
 private final BranchBillHistoryService service;
 public BranchBillHistoryController(BranchBillHistoryService service){this.service=service;}
 @GetMapping
 public BranchBillHistoryPageResponse list(@PathVariable UUID branchId,
  @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){
  return service.list(branchId,page,size);
 }
}
