package com.spiceroute.feedback.payment;

import com.spiceroute.feedback.domain.Payment;

import java.time.Instant;
import java.util.UUID;

public record PaymentHistoryItemResponse(
        UUID paymentId,
        String transactionId,
        String planCode,
        String checkoutPlanCode,
        long amountBdt,
        String currency,
        String status,
        Instant initiatedAt,
        Instant verifiedAt,
        Instant activatedAt,
        Instant billingPeriodStart,
        Instant billingPeriodEnd
) {
    public static PaymentHistoryItemResponse from(Payment payment, String planCode) {
        return new PaymentHistoryItemResponse(
                payment.getId(),
                payment.getMerchantTransactionId(),
                planCode,
                payment.getCheckoutPlanCode(),
                payment.getAmountBdt(),
                payment.getCurrency(),
                payment.getStatus().name(),
                payment.getInitiatedAt(),
                payment.getVerifiedAt(),
                payment.getActivatedAt(),
                payment.getBillingPeriodStart(),
                payment.getBillingPeriodEnd()
        );
    }
}
