package com.spiceroute.feedback.publicapi;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.dining.*;
import com.spiceroute.feedback.domain.*;
import com.spiceroute.feedback.menu.BranchMenuItemOverrideRepository;
import com.spiceroute.feedback.menu.MenuCategoryRepository;
import com.spiceroute.feedback.menu.MenuItemRepository;
import com.spiceroute.feedback.branch.BranchRepository;
import com.spiceroute.feedback.payment.SslCommerzClient;
import com.spiceroute.feedback.payment.SslCommerzValidationResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import org.mockito.InOrder;

class PublicOrderServiceTest {
    private static final String TOKEN = "public-session-token";
    private final DiningSessionRepository sessions = mock(DiningSessionRepository.class);
    private final DiningOrderRepository orders = mock(DiningOrderRepository.class);
    private final DiningOrderItemRepository orderItems = mock(DiningOrderItemRepository.class);
    private final DiningBillRepository bills = mock(DiningBillRepository.class);
    private final OrderPaymentRepository payments = mock(OrderPaymentRepository.class);
    private final MenuItemRepository menuItems = mock(MenuItemRepository.class);
    private final MenuCategoryRepository menuCategories = mock(MenuCategoryRepository.class);
    private final BranchMenuItemOverrideRepository menuOverrides = mock(BranchMenuItemOverrideRepository.class);
    private final BranchRepository branches = mock(BranchRepository.class);
    private final SslCommerzClient gateway = mock(SslCommerzClient.class);

    private final UUID restaurantId = UUID.randomUUID();
    private final UUID branchId = UUID.randomUUID();
    private final UUID sessionId = UUID.randomUUID();
    private final UUID categoryId = UUID.randomUUID();
    private final UUID itemId = UUID.randomUUID();
    private PublicOrderService service;
    private Branch branch;
    private MenuItem item;

    @BeforeEach
    void setUp() {
        service = new PublicOrderService(sessions, orders, orderItems, bills, payments,
                menuItems, menuCategories, menuOverrides, branches, gateway,
                "https://api.spiceroute.test", "https://spiceroute.test");

        DiningSession session = mock(DiningSession.class);
        UUID tableId = UUID.randomUUID();
        when(session.getId()).thenReturn(sessionId);
        when(session.getRestaurantId()).thenReturn(restaurantId);
        when(session.getBranchId()).thenReturn(branchId);
        when(session.getTableId()).thenReturn(tableId);
        when(sessions.findOpenByPublicTokenForUpdate(TOKEN, DiningSessionStatus.OPEN.name()))
                .thenReturn(Optional.of(session));

        branch = new Branch();
        ReflectionTestUtils.setField(branch, "id", branchId);
        branch.setRestaurantId(restaurantId);
        branch.setActive(true);
        when(branches.findById(branchId)).thenReturn(Optional.of(branch));

        MenuCategory category = new MenuCategory();
        ReflectionTestUtils.setField(category, "id", categoryId);
        category.setRestaurantId(restaurantId);
        category.setActive(true);
        when(menuCategories.findByIdAndRestaurantId(categoryId, restaurantId))
                .thenReturn(Optional.of(category));

        item = new MenuItem();
        ReflectionTestUtils.setField(item, "id", itemId);
        item.setRestaurantId(restaurantId);
        item.setCategoryId(categoryId);
        item.setName("Chicken Biryani");
        item.setPrice(new BigDecimal("320.00"));
        item.setActive(true);
        item.setAvailable(true);
        when(menuItems.findByIdAndRestaurantId(itemId, restaurantId))
                .thenReturn(Optional.of(item));
        when(menuOverrides.findByBranchIdAndMenuItemIdIn(eq(branchId), anyCollection()))
                .thenReturn(List.of());
    }

    private PlaceOrderRequest request() {
        return new PlaceOrderRequest(
                List.of(new PlaceOrderRequest.Item(itemId, 2, "Less spicy")), null);
    }

    @Test
    void closedOrInvalidSessionCannotCreateAnotherOrder() {
        when(sessions.findOpenByPublicTokenForUpdate(TOKEN, DiningSessionStatus.OPEN.name()))
                .thenReturn(Optional.empty());

        ApiException exception = assertThrows(
                ApiException.class, () -> service.placeOrder(TOKEN, request()));

        assertEquals(410, exception.getStatus().value());
        verify(branches, never()).findById(any());
        verifyNoInteractions(orders, orderItems, bills, payments,
                menuItems, menuCategories, menuOverrides);
    }

    @Test
    void snapshotsBranchOverridePriceAndUsesBranchAvailability() {
        item.setAvailable(false);
        BranchMenuItemOverride override = new BranchMenuItemOverride();
        override.setBranchId(branchId);
        override.setMenuItemId(itemId);
        override.setPrice(new BigDecimal("345.50"));
        override.setAvailable(true);
        when(menuOverrides.findByBranchIdAndMenuItemIdIn(eq(branchId), anyCollection()))
                .thenReturn(List.of(override));

        OrderResponse response = service.placeOrder(TOKEN, request());

        assertEquals(new BigDecimal("691.00"), response.bill().total());
        assertEquals(new BigDecimal("345.50"), response.items().get(0).unitPrice());
        assertEquals(new BigDecimal("691.00"), response.items().get(0).lineTotal());
        assertEquals(new BigDecimal("320.00"), item.getPrice());

        var orderCaptor = org.mockito.ArgumentCaptor.forClass(DiningOrder.class);
        verify(orders).save(orderCaptor.capture());
        assertEquals(new BigDecimal("691.00"), orderCaptor.getValue().getSubtotalBdt());

        var rowsCaptor = org.mockito.ArgumentCaptor.forClass(Iterable.class);
        verify(orderItems).saveAll(rowsCaptor.capture());
        DiningOrderItem saved = (DiningOrderItem) rowsCaptor.getValue().iterator().next();
        assertEquals(new BigDecimal("345.50"), saved.getUnitPriceBdt());
        assertEquals("Chicken Biryani", saved.getItemName());
    }

    @Test
    void rejectsItemUnavailableAtThisBranch() {
        BranchMenuItemOverride override = new BranchMenuItemOverride();
        override.setBranchId(branchId);
        override.setMenuItemId(itemId);
        override.setAvailable(false);
        when(menuOverrides.findByBranchIdAndMenuItemIdIn(eq(branchId), anyCollection()))
                .thenReturn(List.of(override));

        assertThrows(ApiException.class, () -> service.placeOrder(TOKEN, request()));

        verify(orders, never()).save(any(DiningOrder.class));
        verify(orderItems, never()).saveAll(anyIterable());
        verify(bills, never()).save(any(DiningBill.class));
    }

    @Test
    void fallsBackToSharedCatalogPriceWhenBranchHasNoPriceOverride() {
        OrderResponse response = service.placeOrder(TOKEN, request());

        assertEquals(new BigDecimal("320.00"), response.items().get(0).unitPrice());
        assertEquals(new BigDecimal("640.00"), response.bill().total());
    }

    @Test
    void checkoutCannotCreateAnotherAttemptWhenPreviousPaymentRequiresReview() {
        DiningOrder order = new DiningOrder();
        order.setStatus(OrderStatus.RECEIVED);
        when(orders.findAllByDiningSessionIdOrderByCreatedAtAsc(sessionId)).thenReturn(List.of(order));

        DiningBill bill = new DiningBill();
        UUID billId = UUID.randomUUID();
        bill.setId(billId);
        bill.setStatus(BillStatus.UNPAID);
        bill.setTotalBdt(new BigDecimal("640.00"));
        when(bills.findByDiningSessionId(sessionId)).thenReturn(Optional.of(bill));

        OrderPayment reviewRequired = new OrderPayment();
        reviewRequired.setId(UUID.randomUUID());
        reviewRequired.setBillId(billId);
        reviewRequired.setStatus(OrderPaymentStatus.REVIEW_REQUIRED);
        when(payments.findFirstByBillIdAndStatusOrderByCreatedAtDesc(
                billId, OrderPaymentStatus.REVIEW_REQUIRED)).thenReturn(Optional.of(reviewRequired));

        ApiException exception = assertThrows(
                ApiException.class,
                () -> service.startCheckout(TOKEN, null, "new-checkout-attempt"));

        assertEquals(409, exception.getStatus().value());
        verify(payments).findFirstByBillIdAndStatusOrderByCreatedAtDesc(
                billId, OrderPaymentStatus.REVIEW_REQUIRED);
        verify(payments, never()).findByBillIdAndIdempotencyKey(any(), anyString());
        verify(payments, never()).saveAndFlush(any(OrderPayment.class));
        verifyNoInteractions(gateway);
    }

    @Test
    void callbackLocksSessionPaymentAndBillBeforeFinalizingPayment() {
        String transactionId = "SRP-LOCK-TEST";
        String validationId = "VAL-LOCK-TEST";
        UUID billId = UUID.randomUUID();
        UUID diningSessionId = UUID.randomUUID();

        OrderPayment payment = new OrderPayment();
        payment.setId(UUID.randomUUID());
        payment.setBillId(billId);
        payment.setMerchantTransactionId(transactionId);
        payment.setAmountBdt(new BigDecimal("640.00"));
        payment.setStatus(OrderPaymentStatus.PENDING);

        DiningBill bill = new DiningBill();
        bill.setId(billId);
        bill.setDiningSessionId(diningSessionId);
        bill.setStatus(BillStatus.UNPAID);

        when(payments.findByMerchantTransactionId(transactionId)).thenReturn(Optional.of(payment));
        when(sessions.findByIdForUpdate(diningSessionId)).thenReturn(Optional.of(mock(DiningSession.class)));
        when(payments.findByMerchantTransactionIdForUpdate(transactionId)).thenReturn(Optional.of(payment));
        when(bills.findById(billId)).thenReturn(Optional.of(bill));
        when(bills.findByIdForUpdate(billId)).thenReturn(Optional.of(bill));
        when(gateway.validateTransaction(validationId)).thenReturn(new SslCommerzValidationResponse(
                "VALID", transactionId, validationId, "640.00", "BDT",
                null, null, null, null, null, null, "0", null));

        assertEquals("success", service.handleCallback(transactionId, validationId));
        assertEquals(OrderPaymentStatus.VALID, payment.getStatus());
        assertEquals(BillStatus.PAID, bill.getStatus());
        assertNotNull(bill.getPaidAt());

        InOrder lockOrder = inOrder(sessions, payments, bills);
        lockOrder.verify(sessions).findByIdForUpdate(diningSessionId);
        lockOrder.verify(payments).findByMerchantTransactionIdForUpdate(transactionId);
        lockOrder.verify(bills).findByIdForUpdate(billId);
    }

    @Test
    void callbackDoesNotMarkBillPaidWhenBillIsAlreadyVoidedOrPaid() {
        String transactionId = "SRP-ALREADY-CLOSED";
        String validationId = "VAL-ALREADY-CLOSED";
        UUID billId = UUID.randomUUID();
        UUID diningSessionId = UUID.randomUUID();

        OrderPayment payment = new OrderPayment();
        payment.setId(UUID.randomUUID());
        payment.setBillId(billId);
        payment.setMerchantTransactionId(transactionId);
        payment.setAmountBdt(new BigDecimal("640.00"));
        payment.setStatus(OrderPaymentStatus.PENDING);

        DiningBill bill = new DiningBill();
        bill.setId(billId);
        bill.setDiningSessionId(diningSessionId);
        bill.setStatus(BillStatus.VOID);

        when(payments.findByMerchantTransactionId(transactionId)).thenReturn(Optional.of(payment));
        when(sessions.findByIdForUpdate(diningSessionId)).thenReturn(Optional.of(mock(DiningSession.class)));
        when(payments.findByMerchantTransactionIdForUpdate(transactionId)).thenReturn(Optional.of(payment));
        when(bills.findById(billId)).thenReturn(Optional.of(bill));
        when(bills.findByIdForUpdate(billId)).thenReturn(Optional.of(bill));
        when(gateway.validateTransaction(validationId)).thenReturn(new SslCommerzValidationResponse(
                "VALID", transactionId, validationId, "640.00", "BDT",
                null, null, null, null, null, null, "0", null));

        assertEquals("pending", service.handleCallback(transactionId, validationId));
        assertEquals(OrderPaymentStatus.PENDING, payment.getStatus());
        assertEquals(BillStatus.VOID, bill.getStatus());
        verify(payments, never()).save(any(OrderPayment.class));
    }


    @Test
    void trackingReturnsEachActiveOrderWithItsOwnItemsAndKeepsTheSessionBillCombined() {
        DiningSession session = mock(DiningSession.class);
        when(session.getId()).thenReturn(sessionId);
        when(sessions.findByPublicToken(TOKEN)).thenReturn(Optional.of(session));

        DiningOrder first = trackingOrder("SR-FIRST", OrderStatus.COMPLETED);
        DiningOrder second = trackingOrder("SR-SECOND", OrderStatus.PREPARING);
        DiningOrder cancelled = trackingOrder("SR-CANCELLED", OrderStatus.CANCELLED);
        when(orders.findAllByDiningSessionIdOrderByCreatedAtAsc(sessionId))
                .thenReturn(List.of(first, second, cancelled));

        DiningOrderItem firstItem = trackingItem(first.getId(), "Soup");
        DiningOrderItem secondItem = trackingItem(second.getId(), "Biryani");
        when(orderItems.findByOrderId(first.getId())).thenReturn(List.of(firstItem));
        when(orderItems.findByOrderId(second.getId())).thenReturn(List.of(secondItem));
        when(orderItems.findByOrderId(cancelled.getId())).thenReturn(List.of());

        DiningBill bill = new DiningBill();
        bill.setId(UUID.randomUUID());
        bill.setBillNumber("BILL-SESSION");
        bill.setStatus(BillStatus.UNPAID);
        bill.setSubtotalBdt(new BigDecimal("500.00"));
        bill.setTotalBdt(new BigDecimal("500.00"));
        when(bills.findByDiningSessionId(sessionId)).thenReturn(Optional.of(bill));

        OrderResponse response = service.getOrder(TOKEN);

        assertEquals("SR-SECOND", response.orderNumber());
        assertEquals(2, response.orders().size());
        assertEquals("SR-FIRST", response.orders().get(0).orderNumber());
        assertEquals(List.of("Soup"), response.orders().get(0).items().stream()
                .map(OrderResponse.Item::name).toList());
        assertEquals("SR-SECOND", response.orders().get(1).orderNumber());
        assertEquals(List.of("Biryani"), response.orders().get(1).items().stream()
                .map(OrderResponse.Item::name).toList());
        assertEquals(List.of("Soup", "Biryani"), response.items().stream()
                .map(OrderResponse.Item::name).toList());
        assertEquals(new BigDecimal("500.00"), response.bill().total());
        assertFalse(response.orders().stream().anyMatch(ticket -> "SR-CANCELLED".equals(ticket.orderNumber())));
    }

    private DiningOrder trackingOrder(String number, OrderStatus status) {
        DiningOrder order = new DiningOrder();
        order.setId(UUID.randomUUID());
        order.setOrderNumber(number);
        order.setStatus(status);
        return order;
    }

    private DiningOrderItem trackingItem(UUID orderId, String name) {
        DiningOrderItem item = new DiningOrderItem();
        item.setId(UUID.randomUUID());
        item.setOrderId(orderId);
        item.setMenuItemId(UUID.randomUUID());
        item.setItemName(name);
        item.setUnitPriceBdt(new BigDecimal("250.00"));
        item.setQuantity(1);
        item.setLineTotalBdt(new BigDecimal("250.00"));
        return item;
    }

}
