package com.spiceroute.feedback.payment;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Payment;
import com.spiceroute.feedback.domain.PaymentStatus;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;

import java.util.Locale;

/**
 * Package-private gateway boundary. PaymentService retains checkout orchestration;
 * PaymentWorkflowService remains the transactional source of truth.
 */
final class PaymentGatewayOrchestrationService {

    private final PaymentWorkflowService workflow;
    private final SslCommerzClient gateway;
    private final String publicBaseUrl;

    PaymentGatewayOrchestrationService(
            PaymentWorkflowService workflow,
            SslCommerzClient gateway,
            String publicBaseUrl
    ) {
        this.workflow = workflow;
        this.gateway = gateway;
        this.publicBaseUrl = publicBaseUrl;
    }

    CheckoutResponse reconcilePendingPayment(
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

    CheckoutResponse createGatewaySession(Payment payment) {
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

    String verifyCallback(String transactionId, String validationId) {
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
