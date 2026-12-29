package com.spiceroute.feedback.publicapi;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.dining.*;
import com.spiceroute.feedback.domain.*;
import com.spiceroute.feedback.menu.MenuItemRepository;
import com.spiceroute.feedback.menu.MenuCategoryRepository;
import com.spiceroute.feedback.menu.BranchMenuItemOverrideRepository;
import com.spiceroute.feedback.branch.BranchRepository;
import com.spiceroute.feedback.publicapi.*;
import com.spiceroute.feedback.payment.SslCommerzClient;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class PublicOrderService {
 private static final SecureRandom RANDOM=new SecureRandom();
 private final DiningSessionRepository sessions;
 private final DiningOrderRepository orders;
 private final DiningOrderItemRepository orderItems;
 private final DiningBillRepository bills;
 private final OrderPaymentRepository payments;
 private final MenuItemRepository menuItems;
 private final MenuCategoryRepository menuCategories;
 private final BranchMenuItemOverrideRepository menuOverrides;
 private final BranchRepository branches;
 private final SslCommerzClient gateway;
 private final String publicBaseUrl;
 private final String frontendBaseUrl;
 public PublicOrderService(DiningSessionRepository sessions,DiningOrderRepository orders,DiningOrderItemRepository orderItems,
   DiningBillRepository bills,OrderPaymentRepository payments,MenuItemRepository menuItems,
   MenuCategoryRepository menuCategories,BranchMenuItemOverrideRepository menuOverrides,
   BranchRepository branches,SslCommerzClient gateway,
   @org.springframework.beans.factory.annotation.Value("${app.public-base-url}") String publicBaseUrl,
   @org.springframework.beans.factory.annotation.Value("${app.frontend-base-url:http://localhost:3000}") String frontendBaseUrl){
  this.sessions=sessions;this.orders=orders;this.orderItems=orderItems;this.bills=bills;this.payments=payments;
  this.menuItems=menuItems;this.menuCategories=menuCategories;this.menuOverrides=menuOverrides;
  this.branches=branches;this.gateway=gateway;
  this.publicBaseUrl=publicBaseUrl.replaceAll("/+$","");this.frontendBaseUrl=frontendBaseUrl.replaceAll("/+$","");
 }

 @Transactional
 public OrderResponse placeOrder(String token,PlaceOrderRequest request){
  DiningSession session=requireOpenSession(token);
  Branch branch=branches.findById(session.getBranchId()).filter(Branch::isActive).filter(value->value.getRestaurantId().equals(session.getRestaurantId())).orElseThrow(()->new ApiException(HttpStatus.GONE,"This branch is no longer active."));
  DiningOrder order=new DiningOrder();order.setId(UUID.randomUUID());order.setRestaurantId(session.getRestaurantId());order.setBranchId(session.getBranchId());
  order.setTableId(session.getTableId());order.setDiningSessionId(session.getId());order.setOrderNumber("SR-"+UUID.randomUUID().toString().substring(0,8).toUpperCase(Locale.ROOT));
  order.setStatus(OrderStatus.RECEIVED);order.setCustomerNote(blank(request.customerNote()));
  order.setPreparationTimerEnabled(branch.isOrderTimerEnabled());order.setCustomerTimerVisible(branch.isOrderTimerEnabled()&&branch.isOrderTimerCustomerVisible());order.setPreparationMinutes(branch.getDefaultPreparationMinutes());
  List<UUID> requestedItemIds=request.items().stream().map(PlaceOrderRequest.Item::menuItemId).distinct().toList();
  Map<UUID,BranchMenuItemOverride> branchOverrides=menuOverrides
    .findByBranchIdAndMenuItemIdIn(branch.getId(),requestedItemIds).stream()
    .collect(Collectors.toMap(BranchMenuItemOverride::getMenuItemId,java.util.function.Function.identity()));
  BigDecimal subtotal=BigDecimal.ZERO;List<DiningOrderItem> savedItems=new ArrayList<>();
  for(PlaceOrderRequest.Item requested:request.items()){
   MenuItem item=menuItems.findByIdAndRestaurantId(requested.menuItemId(),session.getRestaurantId())
     .filter(MenuItem::isActive)
     .orElseThrow(()->new ApiException(HttpStatus.CONFLICT,"One or more menu items are no longer available."));
   menuCategories.findByIdAndRestaurantId(item.getCategoryId(),session.getRestaurantId())
     .filter(MenuCategory::isActive)
     .orElseThrow(()->new ApiException(HttpStatus.CONFLICT,"One or more menu items are no longer available."));
   BranchMenuItemOverride override=branchOverrides.get(item.getId());
   boolean available=override==null||override.getAvailable()==null?item.isAvailable():override.getAvailable();
   if(!available)throw new ApiException(HttpStatus.CONFLICT,"One or more menu items are no longer available at this branch.");
   BigDecimal branchPrice=override!=null&&override.getPrice()!=null?override.getPrice():item.getPrice();
   BigDecimal unitPrice=branchPrice.multiply(BigDecimal.ONE.subtract(
     item.getDiscountPercent().divide(new BigDecimal("100"),4,java.math.RoundingMode.HALF_UP)))
     .setScale(2,java.math.RoundingMode.HALF_UP);
   BigDecimal line=unitPrice.multiply(BigDecimal.valueOf(requested.quantity())).setScale(2,java.math.RoundingMode.HALF_UP);
   subtotal=subtotal.add(line);
   DiningOrderItem row=new DiningOrderItem();row.setId(UUID.randomUUID());row.setOrderId(order.getId());row.setMenuItemId(item.getId());
   row.setItemName(item.getName());row.setUnitPriceBdt(unitPrice);row.setQuantity(requested.quantity());row.setLineTotalBdt(line);
   row.setSpecialInstructions(blank(requested.specialInstructions()));savedItems.add(row);
  }
  order.setSubtotalBdt(subtotal);order.setTotalBdt(subtotal);orders.save(order);orderItems.saveAll(savedItems);
  DiningBill bill=bills.findByDiningSessionId(session.getId()).orElse(null);
  if(bill==null){
   bill=new DiningBill();bill.setId(UUID.randomUUID());bill.setOrderId(order.getId());bill.setDiningSessionId(session.getId());
   bill.setBillNumber("BILL-"+UUID.randomUUID().toString().substring(0,12).toUpperCase(Locale.ROOT));
   bill.setSubtotalBdt(subtotal);bill.setTotalBdt(subtotal);bill.setStatus(BillStatus.UNPAID);
  }else{
   if(bill.getStatus()!=BillStatus.UNPAID
      ||payments.findFirstByBillIdAndStatusOrderByCreatedAtDesc(bill.getId(),OrderPaymentStatus.PENDING).isPresent()
      ||payments.findFirstByBillIdAndStatusOrderByCreatedAtDesc(bill.getId(),OrderPaymentStatus.REVIEW_REQUIRED).isPresent()
      ||payments.findFirstByBillIdAndStatusOrderByCreatedAtDesc(bill.getId(),OrderPaymentStatus.VALID).isPresent()){
    throw new ApiException(HttpStatus.CONFLICT,"This session bill is already being paid or has been paid. No more items can be added.");
   }
   bill.setSubtotalBdt(bill.getSubtotalBdt().add(subtotal));
   bill.setTotalBdt(bill.getTotalBdt().add(subtotal));
  }
  bills.save(bill);
  return response(order,savedItems,bill,null,List.of(ticket(order,savedItems)));
 }

 @Transactional(readOnly=true)
 public String getSessionStatus(String token){return requireSession(token).getStatus().name();}

 @Transactional(readOnly=true)
 public OrderResponse getOrder(String token){
  DiningSession session=requireSession(token);
  List<DiningOrder> sessionOrders=orders.findAllByDiningSessionIdOrderByCreatedAtAsc(session.getId());
  DiningOrder order=sessionOrders.stream().filter(value->value.getStatus()!=OrderStatus.CANCELLED).reduce((first,second)->second)
    .orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"No active order has been placed for this dining session."));
  DiningBill bill=bills.findByDiningSessionId(session.getId()).orElseThrow();
  OrderPayment payment=payments.findFirstByBillIdOrderByCreatedAtDesc(bill.getId()).orElse(null);
  List<DiningOrderItem> allItems=sessionOrders.stream().filter(value->value.getStatus()!=OrderStatus.CANCELLED)
    .flatMap(value->orderItems.findByOrderId(value.getId()).stream()).toList();
  List<OrderResponse.OrderTicket> tickets=sessionOrders.stream()
    .filter(value->value.getStatus()!=OrderStatus.CANCELLED)
    .map(value->ticket(value,orderItems.findByOrderId(value.getId()))).toList();
  return response(order,allItems,bill,payment,tickets);
 }

 @Transactional(noRollbackFor=ApiException.class)
 public OrderCheckoutResponse startCheckout(String token,OrderCheckoutRequest request,String idempotencyKey){
  if(!StringUtils.hasText(idempotencyKey)||idempotencyKey.length()>100)throw new ApiException(HttpStatus.BAD_REQUEST,"A valid Idempotency-Key header is required.");
  DiningSession session=requireOpenSession(token);
  List<DiningOrder> sessionOrders=orders.findAllByDiningSessionIdOrderByCreatedAtAsc(session.getId());
  if(sessionOrders.isEmpty())throw new ApiException(HttpStatus.NOT_FOUND,"Order not found.");
  if(sessionOrders.stream().noneMatch(order->order.getStatus()!=OrderStatus.CANCELLED))throw new ApiException(HttpStatus.CONFLICT,"All orders in this session were cancelled and cannot be paid.");
  DiningBill bill=bills.findByDiningSessionId(session.getId()).orElseThrow();
  if(bill.getStatus()!=BillStatus.UNPAID)throw new ApiException(HttpStatus.CONFLICT,"This bill has already been paid or voided.");
  if(payments.findFirstByBillIdAndStatusOrderByCreatedAtDesc(bill.getId(),OrderPaymentStatus.REVIEW_REQUIRED).isPresent())
   throw new ApiException(HttpStatus.CONFLICT,"A previous payment for this bill requires manual review. A new payment attempt is blocked until the review is resolved.");
  OrderPayment existing=payments.findByBillIdAndIdempotencyKey(bill.getId(),idempotencyKey).orElse(null);
  if(existing!=null){
   if(existing.getStatus()==OrderPaymentStatus.PENDING)reconcilePendingPayment(existing);
   return checkoutResponse(existing);
  }
  OrderPayment pending=payments.findFirstByBillIdAndStatusOrderByCreatedAtDesc(bill.getId(),OrderPaymentStatus.PENDING).orElse(null);
  if(pending!=null){
   reconcilePendingPayment(pending);
   if(pending.getStatus()==OrderPaymentStatus.PENDING)return checkoutResponse(pending);
   if(pending.getStatus()==OrderPaymentStatus.VALID||pending.getStatus()==OrderPaymentStatus.REVIEW_REQUIRED)
    throw new ApiException(HttpStatus.CONFLICT,"The previous payment has been processed or requires review. Please refresh the bill.");
  }
  OrderPayment payment=new OrderPayment();payment.setId(UUID.randomUUID());payment.setBillId(bill.getId());payment.setMerchantTransactionId("SRP"+UUID.randomUUID().toString().replace("-","").substring(0,28).toUpperCase(Locale.ROOT));
  payment.setIdempotencyKey(idempotencyKey);payment.setAmountBdt(bill.getTotalBdt());payment.setQrToken(findQrToken(session.getTableId()));
  payment.setCustomerName(request.customerName().trim());payment.setCustomerEmail(request.customerEmail().trim());payment.setCustomerPhone(request.customerPhone().trim());
  payment.setCustomerAddress(request.customerAddress().trim());payment.setCustomerCity(request.customerCity().trim());payment.setCustomerPostalCode(request.customerPostalCode().trim());
  payments.saveAndFlush(payment);
  try{
   var gatewaySession=gateway.createOrderSession(payment,publicBaseUrl+"/api/public/order-payments/success",publicBaseUrl+"/api/public/order-payments/fail",publicBaseUrl+"/api/public/order-payments/cancel",publicBaseUrl+"/api/public/order-payments/ipn");
   payment.setGatewayPageUrl(gatewaySession.gatewayPageUrl());payments.save(payment);return checkoutResponse(payment);
  }catch(RuntimeException ex){payment.setStatus(OrderPaymentStatus.FAILED);payments.save(payment);throw ex;}
 }

 @Transactional
 public String handleCallback(String transactionId,String validationId){
  if(!StringUtils.hasText(transactionId)||!StringUtils.hasText(validationId))return "pending";
  var validation=gateway.validateTransaction(validationId);
  return settle(transactionId,validationId,validation);
 }

 @Transactional
 protected String settle(String transactionId,String validationId,com.spiceroute.feedback.payment.SslCommerzValidationResponse v){
  // Read only enough to identify the session, then acquire locks in the same
  // order as order placement/cancellation: session -> payment -> bill.
  OrderPayment candidate=payments.findByMerchantTransactionId(transactionId).orElse(null);
  if(candidate==null)return "pending";
  DiningBill candidateBill=bills.findById(candidate.getBillId()).orElseThrow();
  sessions.findByIdForUpdate(candidateBill.getDiningSessionId())
    .orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"Dining session not found."));
  OrderPayment payment=payments.findByMerchantTransactionIdForUpdate(transactionId).orElse(null);
  if(payment==null)return "pending";
  if(payment.getStatus()==OrderPaymentStatus.VALID)return "success";
  if(payment.getStatus()!=OrderPaymentStatus.PENDING)return payment.getStatus().name().toLowerCase(Locale.ROOT);
  if(v==null||!transactionId.equals(v.transactionId())||!validationId.equals(v.validationId())
   ||!("VALID".equalsIgnoreCase(v.status())||"VALIDATED".equalsIgnoreCase(v.status()))
   ||!"BDT".equalsIgnoreCase(v.currency())||!amountMatches(payment.getAmountBdt(),v.amount()))return "pending";
  DiningBill bill=bills.findByIdForUpdate(payment.getBillId()).orElseThrow();
  if(!candidateBill.getDiningSessionId().equals(bill.getDiningSessionId()))return "pending";
  if(bill.getStatus()!=BillStatus.UNPAID)return "pending";
  payment.setSslcommerzValidationId(v.validationId());payment.setSslcommerzTransactionId(v.transactionId());payment.setSslcommerzGatewayStatus(v.status());payment.setSslcommerzRiskLevel(v.riskLevel());payment.setVerifiedAt(java.time.Instant.now());
  if(!"0".equals(v.riskLevel())){payment.setStatus(OrderPaymentStatus.REVIEW_REQUIRED);payments.save(payment);return "review";}
  payment.setStatus(OrderPaymentStatus.VALID);payments.save(payment);
  bill.setStatus(BillStatus.PAID);bill.setPaidAt(java.time.Instant.now());bills.save(bill);return "success";
 }

 @Transactional(readOnly=true)
 public String getPaymentQrToken(String transactionId){return payments.findByMerchantTransactionId(transactionId).map(OrderPayment::getQrToken).orElse(null);}
 private DiningSession requireOpenSession(String token){return sessions.findOpenByPublicTokenForUpdate(token,DiningSessionStatus.OPEN.name()).orElseThrow(()->new ApiException(HttpStatus.GONE,"This dining session is closed or invalid."));}
 private DiningSession requireSession(String token){return sessions.findByPublicToken(token).orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"Dining session not found."));}
 private void reconcilePendingPayment(OrderPayment payment){
  var query=gateway.queryTransaction(payment.getMerchantTransactionId());
  if(query==null||!"DONE".equalsIgnoreCase(query.apiConnect()))
   throw new ApiException(HttpStatus.BAD_GATEWAY,"SSLCommerz could not confirm the previous payment status. Please try again shortly.");
  var record=query.element()==null?null:query.element().stream()
   .filter(item->item!=null&&payment.getMerchantTransactionId().equals(item.transactionId())).findFirst().orElse(null);
  if(record==null)
   throw new ApiException(HttpStatus.CONFLICT,"The previous checkout is awaiting gateway confirmation. Please try again later.");
  String status=record.status()==null?"":record.status().trim().toUpperCase(Locale.ROOT);
  if("FAILED".equals(status)||"CANCELLED".equals(status)||"CANCELED".equals(status)){
   payment.setStatus("FAILED".equals(status)?OrderPaymentStatus.FAILED:OrderPaymentStatus.CANCELLED);
   payment.setSslcommerzGatewayStatus(record.status());
   payments.save(payment);
   return;
  }
  if("VALID".equals(status)||"VALIDATED".equals(status)){
   if(!StringUtils.hasText(record.validationId()))
    throw new ApiException(HttpStatus.BAD_GATEWAY,"SSLCommerz reported a completed transaction without a validation ID.");
   var validation=gateway.validateTransaction(record.validationId());
   String result=settle(payment.getMerchantTransactionId(),record.validationId(),validation);
   if(!"success".equals(result)&&!"review".equals(result))
    throw new ApiException(HttpStatus.CONFLICT,"The previous payment could not yet be verified. Please retry shortly.");
   payment.setStatus("success".equals(result)?OrderPaymentStatus.VALID:OrderPaymentStatus.REVIEW_REQUIRED);
   return;
  }
  if(!"PENDING".equals(status))
   throw new ApiException(HttpStatus.CONFLICT,"The previous payment is still being processed by SSLCommerz.");
 }
 private String findQrToken(UUID tableId){return sessions.findTableQrToken(tableId).orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"Table not found."));}
 private static boolean amountMatches(BigDecimal expected,String actual){try{return expected.compareTo(new BigDecimal(actual))==0;}catch(Exception e){return false;}}
 private static String blank(String s){return s==null||s.isBlank()?null:s.trim();}
 private static OrderCheckoutResponse checkoutResponse(OrderPayment p){return new OrderCheckoutResponse(p.getMerchantTransactionId(),p.getStatus().name(),p.getAmountBdt(), "BDT",p.getStatus()==OrderPaymentStatus.PENDING?p.getGatewayPageUrl():null);}
 private OrderResponse response(DiningOrder o,List<DiningOrderItem> items,DiningBill b,OrderPayment p,List<OrderResponse.OrderTicket> tickets){
  var list=items.stream().map(this::itemResponse).toList();
  OrderResponse.OrderTicket latest=ticket(o,orderItems.findByOrderId(o.getId()));
  return new OrderResponse(o.getOrderNumber(),o.getStatus().name(),o.getCreatedAt(),list,latest.timerVisible(),latest.preparationMinutes(),latest.estimatedReadyAt(),
   new OrderResponse.Bill(b.getId(),b.getBillNumber(),b.getStatus().name(),b.getCurrency(),b.getSubtotalBdt(),b.getTotalBdt(),b.getGeneratedAt(),p==null?"NONE":p.getStatus().name(),p==null||p.getStatus()!=OrderPaymentStatus.PENDING?null:p.getGatewayPageUrl()),tickets);
 }
 private OrderResponse.OrderTicket ticket(DiningOrder order,List<DiningOrderItem> items){
  boolean timerVisible=order.isPreparationTimerEnabled()&&order.isCustomerTimerVisible()
   &&order.getStatus()==OrderStatus.PREPARING&&order.getPreparationStartedAt()!=null;
  java.time.Instant estimatedReadyAt=timerVisible
   ?order.getPreparationStartedAt().plusSeconds(order.getPreparationMinutes()*60L):null;
  return new OrderResponse.OrderTicket(order.getOrderNumber(),order.getStatus().name(),order.getCreatedAt(),
   items.stream().map(this::itemResponse).toList(),timerVisible,
   order.isPreparationTimerEnabled()&&order.isCustomerTimerVisible()?order.getPreparationMinutes():null,estimatedReadyAt);
 }
 private OrderResponse.Item itemResponse(DiningOrderItem item){
  return new OrderResponse.Item(item.getMenuItemId(),item.getItemName(),item.getUnitPriceBdt(),item.getQuantity(),item.getLineTotalBdt(),item.getSpecialInstructions());
 }
}
