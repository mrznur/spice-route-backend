package com.spiceroute.feedback.admin;

import com.spiceroute.feedback.domain.Payment;
import com.spiceroute.feedback.domain.PaymentStatus;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.SubscriptionPlan;
import com.spiceroute.feedback.payment.PaymentWorkflowService;
import com.spiceroute.feedback.payment.PaymentRepository;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import com.spiceroute.feedback.subscription.SubscriptionPlanRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminPaymentReviewServiceTest {

    @Mock
    private PaymentRepository payments;

    @Mock
    private RestaurantRepository restaurants;

    @Mock
    private PaymentWorkflowService workflow;

    @Mock
    private SubscriptionPlanRepository plans;

    @InjectMocks
    private AdminPaymentReviewService service;

    @Test
    void listsAllPaymentsWithFiltersAndMapsRestaurantName() {
        UUID restaurantId = UUID.randomUUID();
        Payment payment = new Payment();
        payment.setRestaurantId(restaurantId);
        payment.setMerchantTransactionId("SP-123");
        payment.setCheckoutPlanCode("STARTER");
        UUID purchasedPlanId = UUID.randomUUID();
        payment.setPlanId(purchasedPlanId);

        SubscriptionPlan purchasedPlan = new SubscriptionPlan();
        purchasedPlan.setCode("GROWTH");
        payment.setAmountBdt(1500);
        payment.setStatus(PaymentStatus.VALID);

        Restaurant restaurant = new Restaurant();
        restaurant.setName("Test Restaurant");

        when(payments.searchAdminPayments(
                eq(PaymentStatus.VALID),
                eq(restaurantId),
                eq("SP-123"),
                any(Pageable.class)
        )).thenReturn(new PageImpl<>(List.of(payment)));

        when(restaurants.findById(restaurantId))
                .thenReturn(Optional.of(restaurant));
        when(plans.findById(purchasedPlanId))
                .thenReturn(Optional.of(purchasedPlan));

        AdminPaymentReviewPageResponse response = service.listAllPayments(
                2,
                20,
                PaymentStatus.VALID,
                restaurantId,
                "  SP-123  "
        );

        assertEquals(1, response.items().size());
        assertEquals(1, response.totalElements());
        assertEquals(2, response.page());
        assertEquals(20, response.size());
        assertEquals("Test Restaurant", response.items().get(0).restaurantName());
        assertEquals("SP-123", response.items().get(0).transactionId());
        assertEquals("VALID", response.items().get(0).status());
        assertEquals("GROWTH", response.items().get(0).planCode());

        verify(payments).searchAdminPayments(
                eq(PaymentStatus.VALID),
                eq(restaurantId),
                eq("SP-123"),
                any(Pageable.class)
        );
    }

    @Test
    void clampsPageAndPageSizeForAllPayments() {
        when(payments.findAdminPayments(
                isNull(),
                isNull(),
                any(Pageable.class)
        )).thenReturn(new PageImpl<>(List.of()));

        AdminPaymentReviewPageResponse response = service.listAllPayments(
                -5,
                500,
                null,
                null,
                "   "
        );

        assertEquals(0, response.page());
        assertEquals(50, response.size());
        verify(payments).findAdminPayments(
                isNull(),
                isNull(),
                argThat(pageable ->
                        pageable.getPageNumber() == 0
                                && pageable.getPageSize() == 50
                )
        );
        verifyNoInteractions(restaurants);
    }
}
