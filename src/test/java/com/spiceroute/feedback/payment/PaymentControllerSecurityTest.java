package com.spiceroute.feedback.payment;

import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.repository.RestaurantRepository;
import com.spiceroute.feedback.repository.UserRepository;
import com.spiceroute.feedback.security.JwtService;
import com.spiceroute.feedback.security.SecurityConfig;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@WebMvcTest(
        controllers = PaymentController.class,
        excludeAutoConfiguration = UserDetailsServiceAutoConfiguration.class
)
@Import({SecurityConfig.class, JwtService.class})
class PaymentControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockBean
    private PaymentService paymentService;

    @MockBean
    private UserRepository users;

    @MockBean
    private RestaurantRepository restaurants;

    private final UUID restaurantId = UUID.randomUUID();

    private Cookie accessCookie(Role role) {
        UUID userId = UUID.randomUUID();
        User user = mock(User.class);

        when(user.getId()).thenReturn(userId);
        when(user.getEmail()).thenReturn("test@spiceroute.local");
        when(user.getRole()).thenReturn(role);
        when(user.getRestaurantId()).thenReturn(
                role == Role.SUPER_ADMIN ? null : restaurantId
        );
        when(user.isActive()).thenReturn(true);

        when(users.findById(userId)).thenReturn(Optional.of(user));

        if (role != Role.SUPER_ADMIN) {
            Restaurant restaurant = mock(Restaurant.class);
            when(restaurant.getStatus()).thenReturn(RestaurantStatus.ACTIVE);
            when(restaurants.findById(restaurantId))
                    .thenReturn(Optional.of(restaurant));
        }

        return new Cookie("accessToken", jwtService.createAccessToken(user));
    }

    private MockHttpServletRequestBuilder withCsrf(
            MockHttpServletRequestBuilder request
    ) {
        String token = UUID.randomUUID().toString();
        return request
                .cookie(new Cookie("XSRF-TOKEN", token))
                .header("X-XSRF-TOKEN", token);
    }

    private String validCheckoutJson() {
        return """
                {
                  "phone": "01700000000",
                  "address": "12 Example Road",
                  "city": "Dhaka",
                  "postalCode": "1207",
                  "country": "Bangladesh"
                }
                """;
    }

    @Test
    void unauthenticatedUserCannotStartCheckout() throws Exception {
        mockMvc.perform(
                        withCsrf(post("/api/payments/checkout/growth"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .header("Idempotency-Key", "checkout-1")
                                .content(validCheckoutJson())
                )
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(paymentService);
    }

    @Test
    void ownerCanStartGrowthCheckout() throws Exception {
        mockMvc.perform(
                        withCsrf(post("/api/payments/checkout/growth"))
                                .cookie(accessCookie(Role.OWNER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .header("Idempotency-Key", "checkout-1")
                                .content(validCheckoutJson())
                )
                .andExpect(status().isOk());

        verify(paymentService).startGrowthCheckout(
                any(CheckoutRequest.class),
                eq("checkout-1")
        );
    }

    @Test
    void managerCannotStartGrowthCheckout() throws Exception {
        mockMvc.perform(
                        withCsrf(post("/api/payments/checkout/growth"))
                                .cookie(accessCookie(Role.MANAGER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .header("Idempotency-Key", "checkout-1")
                                .content(validCheckoutJson())
                )
                .andExpect(status().isForbidden());

        verifyNoInteractions(paymentService);
    }

    @Test
    void superAdminCannotStartGrowthCheckout() throws Exception {
        mockMvc.perform(
                        withCsrf(post("/api/payments/checkout/growth"))
                                .cookie(accessCookie(Role.SUPER_ADMIN))
                                .contentType(MediaType.APPLICATION_JSON)
                                .header("Idempotency-Key", "checkout-1")
                                .content(validCheckoutJson())
                )
                .andExpect(status().isForbidden());

        verifyNoInteractions(paymentService);
    }

    @Test
    void checkoutRequiresIdempotencyKey() throws Exception {
        mockMvc.perform(
                        withCsrf(post("/api/payments/checkout/growth"))
                                .cookie(accessCookie(Role.OWNER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(validCheckoutJson())
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(paymentService);
    }

    @Test
    void checkoutRejectsInvalidCustomerDetails() throws Exception {
        mockMvc.perform(
                        withCsrf(post("/api/payments/checkout/growth"))
                                .cookie(accessCookie(Role.OWNER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .header("Idempotency-Key", "checkout-1")
                                .content("""
                                        {
                                          "phone": "",
                                          "address": "12 Example Road",
                                          "city": "Dhaka",
                                          "postalCode": "1207",
                                          "country": "Bangladesh"
                                        }
                                        """)
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(paymentService);
    }


    @Test
    void unauthenticatedUserCannotViewPaymentHistory() throws Exception {
        mockMvc.perform(get("/api/payments/me"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(paymentService);
    }

    @Test
    void ownerCanViewPaymentHistory() throws Exception {
        when(paymentService.getMyPaymentHistory(restaurantId, 0, 20))
                .thenReturn(new PaymentHistoryPageResponse(
                        List.of(), 0, 0, 0, 20
                ));

        mockMvc.perform(get("/api/payments/me")
                        .cookie(accessCookie(Role.OWNER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20));

        verify(paymentService).getMyPaymentHistory(restaurantId, 0, 20);
    }

    @Test
    void ownerCanRequestSpecificPaymentHistoryPage() throws Exception {
        when(paymentService.getMyPaymentHistory(restaurantId, 2, 10))
                .thenReturn(new PaymentHistoryPageResponse(
                        List.of(), 25, 3, 2, 10
                ));

        mockMvc.perform(get("/api/payments/me")
                        .cookie(accessCookie(Role.OWNER))
                        .param("page", "2")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(25))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(10));

        verify(paymentService).getMyPaymentHistory(restaurantId, 2, 10);
    }

    @Test
    void managerCannotViewPaymentHistory() throws Exception {
        mockMvc.perform(get("/api/payments/me")
                        .cookie(accessCookie(Role.MANAGER)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(paymentService);
    }

    @Test
    void superAdminCannotViewPaymentHistory() throws Exception {
        mockMvc.perform(get("/api/payments/me")
                        .cookie(accessCookie(Role.SUPER_ADMIN)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(paymentService);
    }

    @Test
    void unauthenticatedUserCannotRecoverPayment() throws Exception {
        UUID paymentId = UUID.randomUUID();

        mockMvc.perform(
                        withCsrf(post("/api/payments/{paymentId}/recover", paymentId))
                )
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(paymentService);
    }

    @Test
    void ownerCanRecoverPayment() throws Exception {
        UUID paymentId = UUID.randomUUID();
        when(paymentService.recoverPayment(paymentId)).thenReturn(
                new CheckoutResponse(
                        paymentId,
                        "SP1234567890123456789012345678",
                        999,
                        "BDT",
                        "PENDING",
                        "https://sandbox.sslcommerz.com/EasyCheckOut/test"
                )
        );

        mockMvc.perform(
                        withCsrf(post("/api/payments/{paymentId}/recover", paymentId))
                                .cookie(accessCookie(Role.OWNER))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").value(paymentId.toString()))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.gatewayPageUrl").value(
                        "https://sandbox.sslcommerz.com/EasyCheckOut/test"
                ));

        verify(paymentService).recoverPayment(paymentId);
    }

    @Test
    void managerCannotRecoverPayment() throws Exception {
        UUID paymentId = UUID.randomUUID();

        mockMvc.perform(
                        withCsrf(post("/api/payments/{paymentId}/recover", paymentId))
                                .cookie(accessCookie(Role.MANAGER))
                )
                .andExpect(status().isForbidden());

        verifyNoInteractions(paymentService);
    }

    @Test
    void superAdminCannotRecoverPayment() throws Exception {
        UUID paymentId = UUID.randomUUID();

        mockMvc.perform(
                        withCsrf(post("/api/payments/{paymentId}/recover", paymentId))
                                .cookie(accessCookie(Role.SUPER_ADMIN))
                )
                .andExpect(status().isForbidden());

        verifyNoInteractions(paymentService);
    }

    @Test
    void successCallbackVerifiesPaymentAndRedirects() throws Exception {
        when(paymentService.verifyCallback("TX-123", "VAL-123"))
                .thenReturn("success");

        mockMvc.perform(post("/api/payments/success")
                        .param("tran_id", "TX-123")
                        .param("val_id", "VAL-123"))
                .andExpect(status().isSeeOther())
                .andExpect(header().string(
                        "Location",
                        "http://localhost:3000/dashboard?payment=success"
                ));

        verify(paymentService).verifyCallback("TX-123", "VAL-123");
    }

    @Test
    void ipnCallbackVerifiesPaymentWithoutAuthentication() throws Exception {
        when(paymentService.verifyCallback("TX-123", "VAL-123"))
                .thenReturn("success");

        mockMvc.perform(post("/api/payments/ipn")
                        .param("tran_id", "TX-123")
                        .param("val_id", "VAL-123"))
                .andExpect(status().isOk());

        verify(paymentService).verifyCallback("TX-123", "VAL-123");
    }

    @Test
    void failCallbackOnlyRedirectsWithoutChangingPayment() throws Exception {
        mockMvc.perform(post("/api/payments/fail"))
                .andExpect(status().isSeeOther())
                .andExpect(header().string(
                        "Location",
                        "http://localhost:3000/dashboard?payment=pending"
                ));

        verifyNoInteractions(paymentService);
    }

    @Test
    void cancelCallbackOnlyRedirectsWithoutChangingPayment() throws Exception {
        mockMvc.perform(post("/api/payments/cancel"))
                .andExpect(status().isSeeOther())
                .andExpect(header().string(
                        "Location",
                        "http://localhost:3000/dashboard?payment=pending"
                ));

        verifyNoInteractions(paymentService);
    }
}
