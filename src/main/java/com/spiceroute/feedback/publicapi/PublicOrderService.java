package com.spiceroute.feedback.publicapi;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.dining.*;
import com.spiceroute.feedback.domain.*;
import com.spiceroute.feedback.menu.MenuItemRepository;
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
 private final SslCommerzClient gateway;
 private final String publicBaseUrl;
 private final String frontendBaseUrl;
 public PublicOrderService(DiningSessionRepository sessions,DiningOrderRepository orders,DiningOrderItemRepository orderItems,
   DiningBillRepository bills,OrderPaymentRepository payments,MenuItemRepository menuItems,SslCommerzClient gateway,
   @org.springframework.beans.factory.annotation.Value("${app.public-base-url}") String publicBaseUrl,
   @org.springframework.beans.factory.annotation.Value("${app.frontend-base-url:http://localhost:3000}") String frontendBaseUrl){
  this.sessions=sessions;this.orders=orders;this.orderItems=orderItems;this.bills=bills;this.payments=payments;this.menuItems=menuItems;this.gateway=gateway;
  this.publicBaseUrl=publicBaseUrl.replaceAll("/+$","");this.frontendBaseUrl=frontendBaseUrl.replaceAll("/+$","");
 }

 @Transactional
 public OrderResponse placeOrder(String token,PlaceOrderRequest request){
  DiningSession session=requireOpenSession(token);
  if(orders.findByDiningSessionId(session.getId()).isPresent()) throw new ApiException(HttpStatus.CONFLICT,"An order has already been placed for this dining session.");
  DiningOrder order=new DiningOrder();order.setId(UUID.randomUUID());order.setRestaurantId(session.getRestaurantId());order.setBranchId(session.getBranchId());
  order.setTableId(session.getTableId());order.setDiningSessionId(session.getId());order.setOrderNumber("SR-"+UUID.randomUUID().toString().substring(0,8).toUpperCase(Locale.ROOT));
  order.setStatus(OrderStatus.RECEIVED);order.setCustomerNote(blank(request.customerNote()));
  BigDecimal subtotal=BigDecimal.ZERO;List<DiningOrderItem> savedItems=new ArrayList<>();
  for(PlaceOrderRequest.Item requested:request.items()){
   MenuItem item=menuItems.findByIdAndRestaurantId(requested.menuItemId(),session.getRestaurantId())
     .filter(MenuItem::isActive).filter(MenuItem::isAvailable)
     .orElseThrow(()->new ApiException(HttpStatus.CONFLICT,"One or more menu items are no longer available."));
   BigDecimal line=item.getPrice().multiply(BigDecimal.valueOf(requested.quantity())).setScale(2,java.math.RoundingMode.HALF_UP);
   subtotal=subtotal.add(line);
   DiningOrderItem row=new DiningOrderItem();row.setId(UUID.randomUUID());row.setOrderId(order.getId());row.setMenuItemId(item.getId());
   row.setItemName(item.getName());row.setUnitPriceBdt(item.getPrice());row.setQuantity(requested.quantity());row.setLineTotalBdt(line);
   row.setSpecialInstructions(blank(requested.specialInstructions()));savedItems.add(row);
  }
  order.setSubtotalBdt(subtotal);order.setTotalBdt(subtotal);orders.save(order);orderItems.saveAll(savedItems);
  DiningBill bill=new DiningBill();bill.setId(UUID.randomUUID());bill.setOrderId(order.getId());bill.setBillNumber("BILL-"+UUID.randomUUID().toString().substring(0,12).toUpperCase(Locale.ROOT));
  bill.setSubtotalBdt(subtotal);bill.setTotalBdt(subtotal);bill.setStatus(BillStatus.UNPAID);bills.save(bill);
  return response(order,savedItems,bill,null);
 }

 @Transactional(readOnly=true)
 public OrderResponse getOrder(String token){
  DiningSession session=requireSession(token);
  DiningOrder order=orders.findByDiningSessionId(session.getId()).orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"No order has been placed for this dining session."));
  DiningBill bill=bills.findByOrderId(order.getId()).orElseThrow();
  OrderPayment payment=payments.findFirstByBillIdAndStatusOrderByCreatedAtDesc(bill.getId(),OrderPaymentStatus.PENDING).orElse(null);
  return response(order,orderItems.findByOrderId(order.getId()),bill,payment);
 }

 @Transactional
 public OrderCheckoutResponse startCheckout(String token,OrderCheckoutRequest request,String idempotencyKey){
  if(!StringUtils.hasText(idempotencyKey)||idempotencyKey.length()>100)throw new ApiException(HttpStatus.BAD_REQUEST,"A valid Idempotency-Key header is required.");
  DiningSession session=requireOpenSession(token);
  DiningOrder order=orders.findByDiningSessionId(session.getId()).orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"Order not found."));
  DiningBill bill=bills.findByOrderId(order.getId()).orElseThrow();
  if(bill.getStatus()!=BillStatus.UNPAID)throw new ApiException(HttpStatus.CONFLICT,"This bill has already been paid or voided.");
  OrderPayment existing=payments.findByBillIdAndIdempotencyKey(bill.getId(),idempotencyKey).orElse(null);
  if(existing!=null)return checkoutResponse(existing);
  OrderPayment pending=payments.findFirstByBillIdAndStatusOrderByCreatedAtDesc(bill.getId(),OrderPaymentStatus.PENDING).orElse(null);
  if(pending!=null&&StringUtils.hasText(pending.getGatewayPageUrl()))return checkoutResponse(pending);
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
  OrderPayment payment=payments.findByMerchantTransactionId(transactionId).orElse(null);
  if(payment==null)return "pending";
  if(payment.getStatus()==OrderPaymentStatus.VALID)return "success";
  if(payment.getStatus()!=OrderPaymentStatus.PENDING)return payment.getStatus().name().toLowerCase(Locale.ROOT);
  if(v==null||!transactionId.equals(v.transactionId())||!validationId.equals(v.validationId())
   ||!("VALID".equalsIgnoreCase(v.status())||"VALIDATED".equalsIgnoreCase(v.status()))
   ||!"BDT".equalsIgnoreCase(v.currency())||!amountMatches(payment.getAmountBdt(),v.amount()))return "pending";
  payment.setSslcommerzValidationId(v.validationId());payment.setSslcommerzTransactionId(v.transactionId());payment.setSslcommerzGatewayStatus(v.status());payment.setSslcommerzRiskLevel(v.riskLevel());payment.setVerifiedAt(java.time.Instant.now());
  if(!"0".equals(v.riskLevel())){payment.setStatus(OrderPaymentStatus.REVIEW_REQUIRED);payments.save(payment);return "review";}
  payment.setStatus(OrderPaymentStatus.VALID);payments.save(payment);
  DiningBill bill=bills.findById(payment.getBillId()).orElseThrow();bill.setStatus(BillStatus.PAID);bill.setPaidAt(java.time.Instant.now());bills.save(bill);return "success";
 }

 @Transactional(readOnly=true)
 public String getPaymentQrToken(String transactionId){return payments.findByMerchantTransactionId(transactionId).map(OrderPayment::getQrToken).orElse(null);}
 private DiningSession requireOpenSession(String token){return sessions.findByPublicTokenAndStatus(token,DiningSessionStatus.OPEN.name()).orElseThrow(()->new ApiException(HttpStatus.GONE,"This dining session is closed or invalid."));}
 private DiningSession requireSession(String token){return sessions.findByPublicToken(token).orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"Dining session not found."));}
 private String findQrToken(UUID tableId){return sessions.findTableQrToken(tableId).orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"Table not found."));}
 private static boolean amountMatches(BigDecimal expected,String actual){try{return expected.compareTo(new BigDecimal(actual))==0;}catch(Exception e){return false;}}
 private static String blank(String s){return s==null||s.isBlank()?null:s.trim();}
 private static OrderCheckoutResponse checkoutResponse(OrderPayment p){return new OrderCheckoutResponse(p.getMerchantTransactionId(),p.getStatus().name(),p.getAmountBdt(), "BDT",p.getGatewayPageUrl());}
 private OrderResponse response(DiningOrder o,List<DiningOrderItem> items,DiningBill b,OrderPayment p){
  var list=items.stream().map(i->new OrderResponse.Item(i.getMenuItemId(),i.getItemName(),i.getUnitPriceBdt(),i.getQuantity(),i.getLineTotalBdt(),i.getSpecialInstructions())).toList();
  return new OrderResponse(o.getOrderNumber(),o.getStatus().name(),o.getCreatedAt(),list,new OrderResponse.Bill(b.getId(),b.getBillNumber(),b.getStatus().name(),b.getCurrency(),b.getSubtotalBdt(),b.getTotalBdt(),b.getGeneratedAt(),p==null?"NONE":p.getStatus().name(),p==null?null:p.getGatewayPageUrl()));
 }
}
