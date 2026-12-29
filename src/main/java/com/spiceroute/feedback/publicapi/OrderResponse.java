package com.spiceroute.feedback.publicapi;
import com.spiceroute.feedback.domain.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
public record OrderResponse(String orderNumber,String status,Instant createdAt,List<Item> items,
 boolean timerVisible,Integer preparationMinutes,Instant estimatedReadyAt,Bill bill,List<OrderTicket> orders) {
 public record Item(UUID menuItemId,String name,BigDecimal unitPrice,int quantity,BigDecimal lineTotal,String specialInstructions) {}
 public record OrderTicket(String orderNumber,String status,Instant createdAt,List<Item> items,
  boolean timerVisible,Integer preparationMinutes,Instant estimatedReadyAt) {}
 public record Bill(UUID id,String billNumber,String status,String currency,BigDecimal subtotal,BigDecimal total,Instant generatedAt,String paymentStatus,String checkoutUrl) {}
}
