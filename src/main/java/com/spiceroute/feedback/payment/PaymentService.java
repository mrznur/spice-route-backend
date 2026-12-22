
package com.spiceroute.feedback.payment;

import java.util.Locale;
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
    private final SslCommerzClient gateway;
    private final String publicBaseUrl;

    public PaymentService(
            PaymentWorkflowService workflow,
            SslCommerzClient gateway,
            @Value("${app.public-base-url}") String publicBaseUrl
    ) {
        this.workflow = workflow;
        this.gateway = gateway;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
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

        return new PaymentHistoryPageResponse(
                result.getContent().stream()
                        .map(PaymentHistoryItemResponse::from)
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

            return reconcilePendingPayment(existing, true);
        }

        Payment pending = workflow.findPendingPayment(restaurantId);

        if (pending != null) {
            boolean sameIdempotencyKey =
                    idempotencyKey.equals(pending.getIdempotencyKey());

            CheckoutResponse reconciliation =
                    reconcilePendingPayment(pending, sameIdempotencyKey);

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

        return createGatewaySession(payment);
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
        return reconcilePendingPayment(payment, true);
    }

    private CheckoutResponse reconcilePendingPayment(
            Payment payment,
            boolean sameIdempotencyKey
    ) {
        SslCommerzTransactionQueryResponse query =
                gateway.queryTransaction(payment.getMerchantTransactionId());

        if (query == null) {
            if (sameIdempotencyKey
                    && StringUtils.hasText(payment.getGatewayPageUrl())) {
                return toResponse(payment);
            }

            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "SSLCommerz could not confirm the pending transaction status. Please try again later."
            );
        }

        if (!"DONE".equalsIgnoreCase(query.apiConnect())) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "SSLCommerz could not confirm the pending transaction status. Please try again later."
            );
        }

        SslCommerzTransactionRecord record = query.element() == null
                ? null
                : query.element().stream()
                    .filter(item -> item != null
                            && payment.getMerchantTransactionId()
                                    .equals(item.transactionId()))
                    .findFirst()
                    .orElse(null);

        if (record == null) {
    if (sameIdempotencyKey
            && StringUtils.hasText(payment.getGatewayPageUrl())) {
        return toResponse(payment);
    }

    throw new ApiException(
            HttpStatus.CONFLICT,
            "The previous checkout is awaiting gateway confirmation. "
                    + "Please try again later or contact support if the issue persists."
    );
}
        String gatewayStatus = record.status() == null
                ? ""
                : record.status().trim().toUpperCase(Locale.ROOT);

        if ("FAILED".equals(gatewayStatus)) {
            workflow.markGatewayFailed(
                    payment.getMerchantTransactionId(),
                    record.status()
            );

            return toResponse(workflow.findPaymentByTransactionId(
                    payment.getMerchantTransactionId()
            ));
        }

        if ("VALID".equals(gatewayStatus)
                || "VALIDATED".equals(gatewayStatus)) {

            if (!StringUtils.hasText(record.validationId())) {
                throw new ApiException(
                        HttpStatus.BAD_GATEWAY,
                        "SSLCommerz reported a completed transaction without a validation ID."
                );
            }

            SslCommerzValidationResponse validation =
                    gateway.validateTransaction(record.validationId());

            String result = workflow.finalizeValidation(
                    payment.getMerchantTransactionId(),
                    record.validationId(),
                    validation
            );

            Payment updated = workflow.findPaymentByTransactionId(
                    payment.getMerchantTransactionId()
            );

            if (sameIdempotencyKey && updated != null
                    && (updated.getStatus() == PaymentStatus.VALID
                    || updated.getStatus() == PaymentStatus.REVIEW_REQUIRED)) {
                return toResponse(updated);
            }

            if ("success".equals(result) || "review".equals(result)) {
                throw new ApiException(
                        HttpStatus.CONFLICT,
                        "The previous payment has been processed. Refresh the subscription page."
                );
            }

            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "The previous transaction could not yet be verified. Please retry shortly."
            );
        }

        // PENDING and unknown gateway states must never be treated as failure.
        if (sameIdempotencyKey
                && StringUtils.hasText(payment.getGatewayPageUrl())) {
            return toResponse(payment);
        }

        throw new ApiException(
                HttpStatus.CONFLICT,
                "The previous payment is still pending at SSLCommerz."
        );
    }

    private CheckoutResponse createGatewaySession(Payment payment) {
        // No database transaction or row lock is held during this HTTP call.
        SslCommerzSessionResponse session = gateway.createSession(
                payment,
                publicBaseUrl + "/api/payments/success",
                publicBaseUrl + "/api/payments/fail",
                publicBaseUrl + "/api/payments/cancel",
                publicBaseUrl + "/api/payments/ipn"
        );

        Payment updated = workflow.saveGatewayPageUrl(
                payment.getMerchantTransactionId(),
                session.gatewayPageUrl()
        );

        return toResponse(updated);
    }

    /**
     * Gateway validation happens outside a database transaction.
     * Subscription changes are rechecked under database locks afterwards.
     */
    public String verifyCallback(String transactionId, String validationId) {
        if (!StringUtils.hasText(transactionId)
                || !StringUtils.hasText(validationId)) {
            return "pending";
        }

        SslCommerzValidationResponse validation =
                gateway.validateTransaction(validationId);

        return workflow.finalizeValidation(
                transactionId,
                validationId,
                validation
        );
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
}
