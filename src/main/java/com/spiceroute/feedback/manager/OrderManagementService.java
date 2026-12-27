package com.spiceroute.feedback.manager;
import com.spiceroute.feedback.branch.BranchService;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.dining.*;
import com.spiceroute.feedback.domain.*;
import com.spiceroute.feedback.table.DiningTableRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class OrderManagementService {
 private final BranchService branches; private final DiningOrderRepository orders;
 private final DiningOrderItemRepository items; private final DiningBillRepository bills;
 private final DiningTableRepository tables; private final DiningSessionRepository sessions; private final OrderPaymentRepository payments;
 public OrderManagementService(BranchService branches,DiningOrderRepository orders,DiningOrderItemRepository items,
   DiningBillRepository bills,DiningTableRepository tables,DiningSessionRepository sessions,OrderPaymentRepository payments){
  this.branches=branches;this.orders=orders;this.items=items;this.bills=bills;this.tables=tables;this.sessions=sessions;this.payments=payments;
 }
 @Transactional(readOnly=true)
 public List<ManagedOrderResponse> list(UUID branchId){
  branches.requireAccessible(branchId);
  return orders.findByBranchIdOrderByCreatedAtDesc(branchId).stream().map(this::toResponse).toList();
 }
 @Transactional
 public ManagedOrderResponse updateStatus(UUID branchId,UUID orderId,OrderStatus next){
  Branch accessibleBranch=branches.requireAccessible(branchId);
  DiningOrder order=orders.findByIdAndBranchId(orderId,branchId).orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"Order not found."));
  if(next==OrderStatus.CANCELLED){
   sessions.findOpenByIdAndRestaurantIdAndBranchIdForUpdate(
     order.getDiningSessionId(),accessibleBranch.getRestaurantId(),branchId)
     .orElseThrow(()->new ApiException(HttpStatus.CONFLICT,"Only orders in an open dining session can be cancelled."));
   order=orders.findByIdAndBranchId(orderId,branchId)
     .orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"Order not found."));
  }
  OrderStatus current=order.getStatus();
  boolean allowed=switch(current){
   case RECEIVED -> next==OrderStatus.PREPARING||next==OrderStatus.CANCELLED;
   case PREPARING -> next==OrderStatus.READY||next==OrderStatus.CANCELLED;
   case READY -> next==OrderStatus.COMPLETED;
   case COMPLETED,CANCELLED -> false;
  };
  if(!allowed)throw new ApiException(HttpStatus.CONFLICT,"This order status transition is not allowed.");
  if(next==OrderStatus.CANCELLED){
   DiningBill bill=bills.findByDiningSessionId(order.getDiningSessionId()).orElseThrow();
   if(bill.getStatus()!=BillStatus.UNPAID
      ||payments.findFirstByBillIdAndStatusOrderByCreatedAtDesc(bill.getId(),OrderPaymentStatus.PENDING).isPresent()
      ||payments.findFirstByBillIdAndStatusOrderByCreatedAtDesc(bill.getId(),OrderPaymentStatus.REVIEW_REQUIRED).isPresent()
      ||payments.findFirstByBillIdAndStatusOrderByCreatedAtDesc(bill.getId(),OrderPaymentStatus.VALID).isPresent()){
    throw new ApiException(HttpStatus.CONFLICT,"This order cannot be cancelled after payment has started.");
   }
   bill.setSubtotalBdt(bill.getSubtotalBdt().subtract(order.getSubtotalBdt()).max(java.math.BigDecimal.ZERO));
   bill.setTotalBdt(bill.getTotalBdt().subtract(order.getTotalBdt()).max(java.math.BigDecimal.ZERO));
   bills.save(bill);
  }
  if(next==OrderStatus.PREPARING&&order.isPreparationTimerEnabled())order.setPreparationStartedAt(java.time.Instant.now());
  if(next==OrderStatus.PREPARING||next==OrderStatus.READY){
   List<DiningOrderItem> orderItems=items.findByOrderId(order.getId());
   orderItems.forEach(item->item.setPreparationStatus(next==OrderStatus.READY?"READY":"PREPARING"));
   items.saveAll(orderItems);
  }
  order.setStatus(next);orders.save(order);return toResponse(order);
 }
 private ManagedOrderResponse toResponse(DiningOrder order){
  var rows=items.findByOrderId(order.getId()).stream().map(i->new ManagedOrderResponse.Item(i.getItemName(),i.getQuantity(),i.getUnitPriceBdt(),i.getLineTotalBdt(),i.getSpecialInstructions())).toList();
  DiningBill bill=bills.findByDiningSessionId(order.getDiningSessionId()).orElseThrow();
  String table=tables.findByIdAndRestaurantId(order.getTableId(),order.getRestaurantId()).map(DiningTable::getLabel).orElse("Table");
  boolean sessionOpen=sessions.findById(order.getDiningSessionId()).map(s->s.getStatus()==DiningSessionStatus.OPEN).orElse(false);
  Instant preparationStartedAt = order.getPreparationStartedAt();
  Instant estimatedReadyAt = order.isPreparationTimerEnabled() && preparationStartedAt != null
          ? preparationStartedAt.plusSeconds(order.getPreparationMinutes() * 60L)
          : null;
  return new ManagedOrderResponse(order.getId(),order.getOrderNumber(),order.getStatus().name(),table,
          order.getCreatedAt(),order.getCustomerNote(),rows,bill.getBillNumber(),bill.getStatus().name(),bill.getTotalBdt(),
          order.getDiningSessionId(),sessionOpen,order.isPreparationTimerEnabled(),
          order.getPreparationMinutes(),preparationStartedAt,estimatedReadyAt);
 }
}
