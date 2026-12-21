
package com.spiceroute.feedback.admin;

import com.spiceroute.feedback.domain.PaymentStatus;
import com.spiceroute.feedback.branch.BranchRequest;
import com.spiceroute.feedback.branch.BranchResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Tag(name = "Admin", description = "Platform super-admin operations")
@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class AdminController {

    private final AdminService service;
    private final AdminPaymentReviewService paymentReviews;

    public AdminController(
            AdminService service,
            AdminPaymentReviewService paymentReviews
    ) {
        this.service = service;
        this.paymentReviews = paymentReviews;
    }


    /** Paginated queue of payments awaiting super-admin review. */

    @GetMapping("/payments")
    public AdminPaymentReviewPageResponse allPayments(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) PaymentStatus status,
            @RequestParam(required = false) UUID restaurantId,
            @RequestParam(required = false) String transactionId
    ) {
        return paymentReviews.listAllPayments(
                page,
                size,
                status,
                restaurantId,
                transactionId
        );
    }

    @GetMapping("/payments/review")
    public AdminPaymentReviewPageResponse paymentReviewQueue(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size
    ) {
        return paymentReviews.listReviewQueue(page, size);
    }

    /** View gateway evidence and audit details for a payment. */
    @GetMapping("/payments/{paymentId}")
    public AdminPaymentReviewResponse paymentDetails(
            @PathVariable UUID paymentId
    ) {
        return paymentReviews.getPayment(paymentId);
    }

    /** Approve a verified payment and activate Growth when still eligible. */
    @PostMapping("/payments/{paymentId}/approve")
    public AdminPaymentReviewResponse approvePayment(
            @PathVariable UUID paymentId,
            @Valid @RequestBody AdminPaymentReviewDecisionRequest request
    ) {
        return paymentReviews.approve(paymentId, request);
    }

    /** Reject a payment held for manual review. No refund is initiated. */
    @PostMapping("/payments/{paymentId}/reject")
    public AdminPaymentReviewResponse rejectPayment(
            @PathVariable UUID paymentId,
            @Valid @RequestBody AdminPaymentReviewDecisionRequest request
    ) {
        return paymentReviews.reject(paymentId, request);
    }

    /** List all registered restaurants. */
    @GetMapping("/restaurants")
    public List<AdminRestaurantResponse> listRestaurants() {
        return service.listRestaurants();
    }

    /** Platform-wide totals. */
    @GetMapping("/stats")
    public AdminStatsResponse stats() {
        return service.platformStats();
    }

    /** Suspend or reactivate a restaurant. */
    @PatchMapping("/restaurants/{id}/status")
    public AdminRestaurantResponse updateStatus(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateRestaurantStatusRequest req) {
        return service.updateStatus(id, req.status());
    }

    /** List all platform users. */
    @GetMapping("/users")
    public List<AdminUserResponse> listUsers() {
        return service.listUsers();
    }

    /** Activate or deactivate a platform user. */
    @PatchMapping("/users/{id}/status")
    public void updateUserStatus(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateAdminUserStatusRequest req) {
        service.updateUserStatus(id, req.active());
    }

    /** Permanently delete a platform user when no protected records reference them. */
    @DeleteMapping("/users/{id}")
    public void deleteUser(@PathVariable UUID id) {
        service.deleteUser(id);
    }

    /** List branches for a selected restaurant. */
    @GetMapping("/restaurants/{restaurantId}/branches")
    public List<BranchResponse> listBranches(
            @PathVariable UUID restaurantId) {
        return service.listBranches(restaurantId);
    }

    /** Create a branch for a selected restaurant. */
    @PostMapping("/restaurants/{restaurantId}/branches")
    public BranchResponse createBranch(
            @PathVariable UUID restaurantId,
            @Valid @RequestBody BranchRequest req) {
        return service.createBranch(restaurantId, req);
    }

    /** Deactivate a branch. */
    @DeleteMapping("/restaurants/{restaurantId}/branches/{branchId}")
    public void deactivateBranch(
            @PathVariable UUID restaurantId,
            @PathVariable UUID branchId) {
        service.deactivateBranch(restaurantId, branchId);
    }
}
