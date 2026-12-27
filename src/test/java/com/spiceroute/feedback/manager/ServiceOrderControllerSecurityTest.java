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
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@WebMvcTest(
        controllers = ServiceOrderController.class,
        excludeAutoConfiguration = UserDetailsServiceAutoConfiguration.class
)
@Import({SecurityConfig.class, JwtService.class})
class ServiceOrderControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockBean
    private ServiceOrderService service;

    @MockBean
    private UserRepository users;

    @MockBean
    private RestaurantRepository restaurants;

    private final UUID restaurantId = UUID.randomUUID();
    private final UUID branchId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID();
    private final UUID itemId = UUID.randomUUID();

    private Cookie accessCookie(Role role) {
        UUID userId = UUID.randomUUID();
        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);
        when(user.getEmail()).thenReturn("staff@spiceroute.local");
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
        return request.cookie(new Cookie("XSRF-TOKEN", token))
                .header("X-XSRF-TOKEN", token);
    }

    @Test
    void unauthenticatedUsersCannotReadKitchenOrWaiterQueues() throws Exception {
        mockMvc.perform(get("/api/branches/{branchId}/kitchen-orders", branchId))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/branches/{branchId}/waiter-orders", branchId))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void kitchenStaffCanReadOnlyKitchenQueue() throws Exception {
        when(service.kitchenQueue(branchId)).thenReturn(List.of());

        mockMvc.perform(get("/api/branches/{branchId}/kitchen-orders", branchId)
                        .cookie(accessCookie(Role.KITCHEN_STAFF)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/branches/{branchId}/waiter-orders", branchId)
                        .cookie(accessCookie(Role.KITCHEN_STAFF)))
                .andExpect(status().isForbidden());

        verify(service).kitchenQueue(branchId);
        verify(service, never()).waiterQueue(any());
    }

    @Test
    void waiterCanReadOnlyWaiterQueue() throws Exception {
        when(service.waiterQueue(branchId)).thenReturn(List.of());

        mockMvc.perform(get("/api/branches/{branchId}/waiter-orders", branchId)
                        .cookie(accessCookie(Role.WAITER)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/branches/{branchId}/kitchen-orders", branchId)
                        .cookie(accessCookie(Role.WAITER)))
                .andExpect(status().isForbidden());

        verify(service).waiterQueue(branchId);
        verify(service, never()).kitchenQueue(any());
    }

    @Test
    void ownerAndManagerCanReadBothOperationalQueuesButSuperAdminCannot() throws Exception {
        when(service.kitchenQueue(branchId)).thenReturn(List.of());
        when(service.waiterQueue(branchId)).thenReturn(List.of());

        for (Role role : List.of(Role.OWNER, Role.MANAGER)) {
            mockMvc.perform(get("/api/branches/{branchId}/kitchen-orders", branchId)
                            .cookie(accessCookie(role)))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/branches/{branchId}/waiter-orders", branchId)
                            .cookie(accessCookie(role)))
                    .andExpect(status().isOk());
        }

        mockMvc.perform(get("/api/branches/{branchId}/kitchen-orders", branchId)
                        .cookie(accessCookie(Role.SUPER_ADMIN)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/branches/{branchId}/waiter-orders", branchId)
                        .cookie(accessCookie(Role.SUPER_ADMIN)))
                .andExpect(status().isForbidden());

        verify(service, times(2)).kitchenQueue(branchId);
        verify(service, times(2)).waiterQueue(branchId);
    }

    @Test
    void ownerAndManagerCanManageKitchenAndServingStatuses() throws Exception {
        for (Role role : List.of(Role.OWNER, Role.MANAGER)) {
            mockMvc.perform(withCsrf(patch(
                            "/api/branches/{branchId}/kitchen-orders/{orderId}/status",
                            branchId, orderId))
                            .cookie(accessCookie(role))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\\"status\\":\\"PREPARING\\"}"))
                    .andExpect(status().isOk());

            mockMvc.perform(withCsrf(patch(
                            "/api/branches/{branchId}/kitchen-orders/{orderId}/items/{itemId}/ready",
                            branchId, orderId, itemId))
                            .cookie(accessCookie(role)))
                    .andExpect(status().isOk());

            mockMvc.perform(withCsrf(patch(
                            "/api/branches/{branchId}/waiter-orders/{orderId}/status",
                            branchId, orderId))
                            .cookie(accessCookie(role))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\\"status\\":\\"COMPLETED\\"}"))
                    .andExpect(status().isOk());
        }

        verify(service, times(2)).updateKitchenStatus(eq(branchId), eq(orderId), any());
        verify(service, times(2)).markItemReady(branchId, orderId, itemId);
        verify(service, times(2)).markServed(eq(branchId), eq(orderId), any());
    }

    @Test
    void waiterCannotChangeKitchenOrderOrItemState() throws Exception {
        mockMvc.perform(withCsrf(patch(
                        "/api/branches/{branchId}/kitchen-orders/{orderId}/status",
                        branchId, orderId))
                        .cookie(accessCookie(Role.WAITER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PREPARING\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(withCsrf(patch(
                        "/api/branches/{branchId}/kitchen-orders/{orderId}/items/{itemId}/ready",
                        branchId, orderId, itemId))
                        .cookie(accessCookie(Role.WAITER)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @Test
    void kitchenStaffCannotMarkOrdersServed() throws Exception {
        mockMvc.perform(withCsrf(patch(
                        "/api/branches/{branchId}/waiter-orders/{orderId}/status",
                        branchId, orderId))
                        .cookie(accessCookie(Role.KITCHEN_STAFF))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"COMPLETED\"}"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }
}
