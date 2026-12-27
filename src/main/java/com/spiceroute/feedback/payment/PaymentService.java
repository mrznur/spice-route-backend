
package com.spiceroute.feedback.payment;

import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Payment;
import com.spiceroute.feedback.domain.PaymentStatus;
import com.spiceroute.feedback.security.AuthPrincipal;
import com.spiceroute.feedback.security.CurrentUser;

@Service
public class PaymentService {

    private final PaymentWorkflowService workflow;
    private final PaymentGatewayOrchestrationService gatewayOrchestration;

    public PaymentService(
            PaymentWorkflowService workflow,
            SslCommerzClient gateway,
            @Value("${app.public-base-url}") String publicBaseUrl
    ) {
        this.workflow = workflow;
        String normalizedPublicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
        this.gatewayOrchestration = new PaymentGatewayOrchestrationService(
                workflow, gateway, normalizedPublicBaseUrl
        );
    }

    public PaymentHistoryPageResponse getMyPaymentHistory(
            UUID restaurantId,
            int page,
            int size
    ) {
        workflow.assertOwner(CurrentUser.get(), restaurantId);

        int safePage = Math.max(page, 0);
        int safeSize = Math.max(1, Math.min(size, 50));

        Page<Payment> result = workflow.findPayments(
                restaurantId,
                PageRequest.of(
                        safePage,
                        safeSize,
                        Sort.by(
                                Sort.Order.desc("createdAt"),
                                Sort.Order.desc("id")
                        )
                )
        );

        java.util.Map<UUID, String> planCodes =
                workflow.findPlanCodesForPayments(result.getContent());

        return new PaymentHistoryPageResponse(
                result.getContent().stream()
                        .map(payment -> PaymentHistoryItemResponse.from(
                                payment,
                                planCodes.get(payment.getPlanId())
                        ))
                        .toList(),
                result.getTotalElements(),
                result.getTotalPages(),
                safePage,
                safeSize
        );
    }

    public CheckoutResponse startGrowthCheckout(
            CheckoutRequest request,
            String idempotencyKey
    ) {
        AuthPrincipal principal = CurrentUser.get();
        UUID restaurantId = CurrentUser.restaurantId();

        // Authorize before looking up any payment by idempotency key.
        workflow.assertOwner(principal, restaurantId);

        if (!StringUtils.hasText(idempotencyKey)
                || idempotencyKey.length() > 100) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "A valid Idempotency-Key header is required."
            );
        }

        Payment existing = workflow.findIdempotentPayment(
                restaurantId,
                idempotencyKey
        );

        if (existing != null) {
            // Repeated requests with the same idempotency key must
            // receive the original FAILED result.
            if (existing.getStatus() == PaymentStatus.FAILED) {
                return toResponse(existing);
            }

            if (existing.getStatus() == PaymentStatus.VALID
                    || existing.getStatus() == PaymentStatus.REVIEW_REQUIRED) {
                return toResponse(existing);
            }

            if (existing.getStatus() != PaymentStatus.PENDING) {
                throw new ApiException(
                        HttpStatus.CONFLICT,
                        "This checkout has already been processed. Refresh the subscription page."
                );
            }

            return gatewayOrchestration.reconcilePendingPayment(existing, true);
        }

        Payment pending = workflow.findPendingPayment(restaurantId);

        if (pending != null) {
            boolean sameIdempotencyKey =
                    idempotencyKey.equals(pending.getIdempotencyKey());

            CheckoutResponse reconciliation =
                    gatewayOrchestration.reconcilePendingPayment(pending, sameIdempotencyKey);

            if (sameIdempotencyKey) {
                return reconciliation;
            }

            // Re-read after reconciliation; the old pending payment may
            // have become FAILED, VALID or REVIEW_REQUIRED.
            Payment refreshed = workflow.findPaymentByTransactionId(
                    pending.getMerchantTransactionId()
            );

            if (refreshed != null
                    && refreshed.getStatus() == PaymentStatus.FAILED) {
                // A failed transaction no longer blocks a new checkout.
            } else {
                throw new ApiException(
                        HttpStatus.CONFLICT,
                        "An earlier payment is still being processed. Refresh the subscription page before trying again."
                );
            }
        }

        Payment payment = workflow.prepareGrowthCheckout(
                request,
                idempotencyKey,
                principal,
                restaurantId
        );

        if (StringUtils.hasText(payment.getGatewayPageUrl())) {
            return toResponse(payment);
        }

        return gatewayOrchestration.createGatewaySession(payment);
    }

    public CheckoutResponse recoverPayment(UUID paymentId) {
        AuthPrincipal principal = CurrentUser.get();
        UUID restaurantId = CurrentUser.restaurantId();

        // Verify ownership before looking up the requested payment ID.
        workflow.assertOwner(principal, restaurantId);

        Payment payment = workflow.findPaymentForRecovery(
                paymentId,
                restaurantId
        );

        if (payment.getStatus() != PaymentStatus.PENDING) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Only pending payments can be recovered."
            );
        }

        // Reuse the existing gateway reconciliation and validation path.
        // Never create a second payment or a new gateway session here.
        return gatewayOrchestration.reconcilePendingPayment(payment, true);
    }

    private CheckoutResponse toResponse(Payment payment) {
        return new CheckoutResponse(
                payment.getId(),
                payment.getMerchantTransactionId(),
                payment.getAmountBdt(),
                payment.getCurrency(),
                payment.getStatus().name(),
                payment.getGatewayPageUrl()
        );
    }

    /** Gateway validation and callback handling are delegated to the gateway boundary. */
    public String verifyCallback(String transactionId, String validationId) {
        return gatewayOrchestration.verifyCallback(transactionId, validationId);
    }
}
