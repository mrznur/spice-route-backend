package com.spiceroute.feedback.admin;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Payment;
import com.spiceroute.feedback.domain.PaymentStatus;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.payment.PaymentWorkflowService;
import com.spiceroute.feedback.repository.PaymentRepository;
import com.spiceroute.feedback.repository.RestaurantRepository;
import com.spiceroute.feedback.security.CurrentUser;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class AdminPaymentReviewService {

    private final PaymentRepository payments;
    private final RestaurantRepository restaurants;
    private final PaymentWorkflowService workflow;

    public AdminPaymentReviewService(
            PaymentRepository payments,
            RestaurantRepository restaurants,
            PaymentWorkflowService workflow
    ) {
        this.payments = payments;
        this.restaurants = restaurants;
        this.workflow = workflow;
    }

    @Transactional(readOnly = true)
    public AdminPaymentReviewPageResponse listReviewQueue(int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 50));

        Page<Payment> result = payments.findByStatusOrderByCreatedAtDesc(
                PaymentStatus.REVIEW_REQUIRED,
                PageRequest.of(
                        safePage,
                        safeSize,
                        Sort.by(
                                Sort.Order.desc("createdAt"),
                                Sort.Order.desc("id")
                        )
                )
        );

        return new AdminPaymentReviewPageResponse(
                result.getContent().stream()
                        .map(this::toResponse)
                        .toList(),
                result.getTotalElements(),
                result.getTotalPages(),
                safePage,
                safeSize
        );
    }


    @Transactional(readOnly = true)
    public AdminPaymentReviewPageResponse listAllPayments(
            int page,
            int size,
            PaymentStatus status,
            UUID restaurantId,
            String transactionId
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 50));
        String safeTransactionId = transactionId == null || transactionId.isBlank()
                ? null
                : transactionId.trim();

        Page<Payment> result = payments.findAllForAdmin(
                status,
                restaurantId,
                safeTransactionId,
                PageRequest.of(
                        safePage,
                        safeSize,
                        Sort.by(
                                Sort.Order.desc("createdAt"),
                                Sort.Order.desc("id")
                        )
                )
        );

        return new AdminPaymentReviewPageResponse(
                result.getContent().stream()
                        .map(this::toResponse)
                        .toList(),
                result.getTotalElements(),
                result.getTotalPages(),
                safePage,
                safeSize
        );
    }

    @Transactional(readOnly = true)
    public AdminPaymentReviewResponse getPayment(UUID paymentId) {
        Payment payment = payments.findById(paymentId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "Payment not found."
                ));

        return toResponse(payment);
    }

    @Transactional
    public AdminPaymentReviewResponse approve(
            UUID paymentId,
            AdminPaymentReviewDecisionRequest request
    ) {
        Payment payment = workflow.decideAdminReview(
                paymentId,
                true,
                request.reason(),
                CurrentUser.get().userId()
        );
        return toResponse(payment);
    }

    @Transactional
    public AdminPaymentReviewResponse reject(
            UUID paymentId,
            AdminPaymentReviewDecisionRequest request
    ) {
        Payment payment = workflow.decideAdminReview(
                paymentId,
                false,
                request.reason(),
                CurrentUser.get().userId()
        );
        return toResponse(payment);
    }

    private AdminPaymentReviewResponse toResponse(Payment payment) {
        Restaurant restaurant = restaurants.findById(payment.getRestaurantId())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "The payment restaurant could not be found."
                ));

        return AdminPaymentReviewResponse.from(payment, restaurant.getName());
    }
}
