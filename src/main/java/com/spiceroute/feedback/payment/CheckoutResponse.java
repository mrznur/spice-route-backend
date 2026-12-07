package com.spiceroute.feedback.payment;

import java.util.UUID;

public record CheckoutResponse(
        UUID paymentId,
        String transactionId,
        long amountBdt,
        String currency,
        String status,
        String gatewayPageUrl
) {
}
