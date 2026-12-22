package com.spiceroute.feedback.admin;

import com.spiceroute.feedback.domain.Payment;
import com.spiceroute.feedback.domain.PaymentStatus;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.payment.PaymentWorkflowService;
import com.spiceroute.feedback.repository.PaymentRepository;
import com.spiceroute.feedback.repository.RestaurantRepository;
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

    @InjectMocks
    private AdminPaymentReviewService service;

    @Test
    void listsAllPaymentsWithFiltersAndMapsRestaurantName() {
        UUID restaurantId = UUID.randomUUID();
        Payment payment = new Payment();
        payment.setRestaurantId(restaurantId);
        payment.setMerchantTransactionId("SP-123");
        payment.setCheckoutPlanCode("GROWTH");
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

        verify(payments).searchAdminPayments(
                eq(PaymentStatus.VALID),
                eq(restaurantId),
                eq("SP-123"),
                any(Pageable.class)
        );
    }

    @Test
    void clampsPageAndPageSizeForAllPayments() {
        when(payments.searchAdminPayments(
                isNull(),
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
        verify(payments).searchAdminPayments(
                isNull(),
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
