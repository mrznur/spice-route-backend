package com.spiceroute.feedback.publicapi;
import java.math.BigDecimal;
public record OrderCheckoutResponse(String transactionId,String status,BigDecimal amount,String currency,String checkoutUrl) {}
