package com.spiceroute.feedback.admin;

import com.spiceroute.feedback.domain.Payment;

import java.time.Instant;
import java.util.UUID;

public record AdminPaymentReviewResponse(
        UUID paymentId,
        UUID restaurantId,
        String restaurantName,
        String transactionId,
        String planCode,
        long amountBdt,
        String currency,
        String status,
        String customerName,
        String customerEmail,
        String customerPhone,
        String gatewayStatus,
        String validationId,
        String gatewayTransactionId,
        String bankTransactionId,
        String riskLevel,
        String riskTitle,
        String cardType,
        String cardBrand,
        String cardIssuer,
        Instant initiatedAt,
        Instant verifiedAt,
        Instant reviewedAt,
        UUID reviewedByUserId,
        String reviewReason
) {
    public static AdminPaymentReviewResponse from(
            Payment payment,
            String restaurantName,
            String planCode
    ) {
        return new AdminPaymentReviewResponse(
                payment.getId(),
                payment.getRestaurantId(),
                restaurantName,
                payment.getMerchantTransactionId(),
                planCode,
                payment.getAmountBdt(),
                payment.getCurrency(),
                payment.getStatus().name(),
                payment.getCustomerName(),
                payment.getCustomerEmail(),
                payment.getCustomerPhone(),
                payment.getSslcommerzGatewayStatus(),
                payment.getSslcommerzValidationId(),
                payment.getSslcommerzTransactionId(),
                payment.getSslcommerzBankTransactionId(),
                payment.getSslcommerzRiskLevel(),
                payment.getSslcommerzRiskTitle(),
                payment.getSslcommerzCardType(),
                payment.getSslcommerzCardBrand(),
                payment.getSslcommerzCardIssuer(),
                payment.getInitiatedAt(),
                payment.getVerifiedAt(),
                payment.getReviewedAt(),
                payment.getReviewedByUserId(),
                payment.getReviewReason()
        );
    }
}
