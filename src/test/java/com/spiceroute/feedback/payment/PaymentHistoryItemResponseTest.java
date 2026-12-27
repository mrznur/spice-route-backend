package com.spiceroute.feedback.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.spiceroute.feedback.domain.Payment;

class PaymentHistoryItemResponseTest {

    @Test
    void reportsPurchasedPlanSeparatelyFromPlanAtCheckout() {
        Payment payment = new Payment();
        payment.setPlanId(UUID.randomUUID());
        payment.setCheckoutPlanCode("STARTER");

        PaymentHistoryItemResponse response =
                PaymentHistoryItemResponse.from(payment, "GROWTH");

        assertEquals("GROWTH", response.planCode());
        assertEquals("STARTER", response.checkoutPlanCode());
    }
}
