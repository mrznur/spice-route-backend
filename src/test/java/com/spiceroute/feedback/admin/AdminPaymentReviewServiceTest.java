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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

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
    void listsAllPaymentsWithFiltersAndNewestFirstOrdering() {
        UUID restaurantId = UUID.randomUUID();
        Payment payment = new Payment();
        payment.setRestaurantId(restaurantId);

        Restaurant restaurant = new Restaurant();
        restaurant.setName("Test Restaurant");

        Pageable expectedPageable = PageRequest.of(
                0,
                10,
                Sort.by(
                        Sort.Order.desc("createdAt"),
                        Sort.Order.desc("id")
                )
        );

        when(payments.findAllForAdmin(
                eq(PaymentStatus.VALID),
                eq(restaurantId),
                eq("SP123"),
                any(Pageable.class)
        )).thenReturn(new PageImpl<>(List.of(payment), expectedPageable, 1));

        when(restaurants.findById(restaurantId))
                .thenReturn(Optional.of(restaurant));

        AdminPaymentReviewPageResponse result = service.listAllPayments(
                0, 10, PaymentStatus.VALID, restaurantId, " SP123 "
        );

        assertEquals(1, result.items().size());
        assertEquals(1, result.totalElements());
        assertEquals(1, result.totalPages());
        assertEquals(0, result.page());
        assertEquals(10, result.size());

        verify(payments).findAllForAdmin(
                eq(PaymentStatus.VALID),
                eq(restaurantId),
                eq("SP123"),
                eq(expectedPageable)
        );
    }

    @Test
    void clampsPaginationAndTreatsBlankTransactionIdAsNoFilter() {
        when(payments.findAllForAdmin(
                isNull(),
                isNull(),
                isNull(),
                any(Pageable.class)
        )).thenReturn(Page.empty());

        AdminPaymentReviewPageResponse result = service.listAllPayments(
                -2, 100, null, null, "   "
        );

        assertEquals(0, result.page());
        assertEquals(50, result.size());

        verify(payments).findAllForAdmin(
                isNull(),
                isNull(),
                isNull(),
                eq(PageRequest.of(
                        0,
                        50,
                        Sort.by(
                                Sort.Order.desc("createdAt"),
                                Sort.Order.desc("id")
                        )
                ))
        );
    }
}
