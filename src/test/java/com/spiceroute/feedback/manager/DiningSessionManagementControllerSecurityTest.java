package com.spiceroute.feedback.manager;

import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import com.spiceroute.feedback.auth.UserRepository;
import com.spiceroute.feedback.security.JwtService;
import com.spiceroute.feedback.security.SecurityConfig;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@WebMvcTest(
        controllers = DiningSessionManagementController.class,
        excludeAutoConfiguration = UserDetailsServiceAutoConfiguration.class
)
@Import({SecurityConfig.class, JwtService.class})
class DiningSessionManagementControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockBean
    private DiningSessionManagementService service;

    @MockBean
    private UserRepository users;

    @MockBean
    private RestaurantRepository restaurants;

    private final UUID restaurantId = UUID.randomUUID();
    private final UUID branchId = UUID.randomUUID();
    private final UUID sessionId = UUID.randomUUID();

    private Cookie accessCookie(Role role) {
        UUID userId = UUID.randomUUID();
        User user = mock(User.class);

        when(user.getId()).thenReturn(userId);
        when(user.getEmail()).thenReturn("test@spiceroute.local");
        when(user.getRole()).thenReturn(role);
        when(user.getRestaurantId()).thenReturn(
                role == Role.SUPER_ADMIN ? null : restaurantId);
        when(user.isActive()).thenReturn(true);
        when(users.findById(userId)).thenReturn(Optional.of(user));

        if (role != Role.SUPER_ADMIN) {
            Restaurant restaurant = mock(Restaurant.class);
            when(restaurant.getStatus()).thenReturn(RestaurantStatus.ACTIVE);
            when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));
        }

        return new Cookie("accessToken", jwtService.createAccessToken(user));
    }

    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request) {
        String token = UUID.randomUUID().toString();
        return request.cookie(new Cookie("XSRF-TOKEN", token)).header("X-XSRF-TOKEN", token);
    }

    @Test
    void unauthenticatedUserCannotCloseOrSettleDiningSession() throws Exception {
        mockMvc.perform(withCsrf(post(
                        "/api/branches/{branchId}/dining-sessions/{sessionId}/close", branchId, sessionId)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(withCsrf(post(
                        "/api/branches/{branchId}/dining-sessions/{sessionId}/cash-payment", branchId, sessionId)))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    @Test
    void ownerManagerAndSuperAdminCanRequestSessionClosureAndCashSettlement() throws Exception {
        for (Role role : List.of(Role.OWNER, Role.MANAGER, Role.SUPER_ADMIN)) {
            mockMvc.perform(withCsrf(post(
                                    "/api/branches/{branchId}/dining-sessions/{sessionId}/close", branchId, sessionId))
                            .cookie(accessCookie(role)))
                    .andExpect(status().isNoContent());

            mockMvc.perform(withCsrf(post(
                                    "/api/branches/{branchId}/dining-sessions/{sessionId}/cash-payment", branchId, sessionId))
                            .cookie(accessCookie(role)))
                    .andExpect(status().isOk());
        }

        verify(service, times(3)).close(branchId, sessionId);
        verify(service, times(3)).recordCashPayment(eq(branchId), eq(sessionId), any(UUID.class));
    }

    @Test
    void waiterAndKitchenStaffCannotRecordCashSettlement() throws Exception {
        for (Role role : List.of(Role.WAITER, Role.KITCHEN_STAFF)) {
            mockMvc.perform(withCsrf(post(
                                    "/api/branches/{branchId}/dining-sessions/{sessionId}/cash-payment", branchId, sessionId))
                            .cookie(accessCookie(role)))
                    .andExpect(status().isForbidden());
        }

        verifyNoInteractions(service);
    }
}
