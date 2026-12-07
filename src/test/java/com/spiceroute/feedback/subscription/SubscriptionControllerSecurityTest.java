
package com.spiceroute.feedback.subscription;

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
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@WebMvcTest(
        controllers = SubscriptionController.class,
        excludeAutoConfiguration = UserDetailsServiceAutoConfiguration.class
)
@Import({SecurityConfig.class, JwtService.class})
class SubscriptionControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockBean
    private SubscriptionService subscriptionService;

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

        String token = jwtService.createAccessToken(user);

        return new Cookie("accessToken", token);
    }

    private MockHttpServletRequestBuilder withCsrf(
            MockHttpServletRequestBuilder request
    ) {
        String token = UUID.randomUUID().toString();

        return request
                .cookie(new Cookie("XSRF-TOKEN", token))
                .header("X-XSRF-TOKEN", token);
    }

    @Test
    void publicPlansAreAccessibleWithoutAuthentication() throws Exception {
        when(subscriptionService.getPublicPlans())
                .thenReturn(List.of());

        mockMvc.perform(get("/api/subscription/plans"))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));

        verify(subscriptionService).getPublicPlans();
    }

    @Test
    void unauthenticatedUserCannotAccessCurrentSubscription()
            throws Exception {

        mockMvc.perform(get("/api/subscription/me"))
                .andExpect(status().isUnauthorized());

        verify(subscriptionService, never())
                .getCurrentSubscription(any());
    }

    @Test
    void ownerCanAccessCurrentSubscription() throws Exception {
        when(subscriptionService.getCurrentSubscription(restaurantId))
                .thenReturn(null);

        mockMvc.perform(
                        get("/api/subscription/me")
                                .cookie(accessCookie(Role.OWNER))
                )
                .andExpect(status().isOk());

        verify(subscriptionService).getCurrentSubscription(restaurantId);
    }

    @Test
    void managerCanAccessCurrentSubscription() throws Exception {
        when(subscriptionService.getCurrentSubscription(restaurantId))
                .thenReturn(null);

        mockMvc.perform(
                        get("/api/subscription/me")
                                .cookie(accessCookie(Role.MANAGER))
                )
                .andExpect(status().isOk());

        verify(subscriptionService).getCurrentSubscription(restaurantId);
    }

    @Test
    void superAdminCannotAccessCurrentSubscription() throws Exception {
        mockMvc.perform(
                        get("/api/subscription/me")
                                .cookie(accessCookie(Role.SUPER_ADMIN))
                )
                .andExpect(status().isForbidden());

        verify(subscriptionService, never())
                .getCurrentSubscription(any());
    }

    @Test
    void unauthenticatedUserCannotStartTrial() throws Exception {
        mockMvc.perform(
                        withCsrf(post("/api/subscription/trial"))
                )
                .andExpect(status().isUnauthorized());

        verify(subscriptionService, never()).startGrowthTrial(any());
    }

    @Test
    void ownerCanStartGrowthTrial() throws Exception {
        when(subscriptionService.startGrowthTrial(restaurantId))
                .thenReturn(null);

        mockMvc.perform(
                        withCsrf(post("/api/subscription/trial"))
                                .cookie(accessCookie(Role.OWNER))
                )
                .andExpect(status().isOk());

        verify(subscriptionService).startGrowthTrial(restaurantId);
    }

    @Test
    void managerCannotStartGrowthTrial() throws Exception {
        mockMvc.perform(
                        withCsrf(post("/api/subscription/trial"))
                                .cookie(accessCookie(Role.MANAGER))
                )
                .andExpect(status().isForbidden());

        verify(subscriptionService, never()).startGrowthTrial(any());
    }

    @Test
    void superAdminCannotStartGrowthTrial() throws Exception {
        mockMvc.perform(
                        withCsrf(post("/api/subscription/trial"))
                                .cookie(accessCookie(Role.SUPER_ADMIN))
                )
                .andExpect(status().isForbidden());

        verify(subscriptionService, never()).startGrowthTrial(any());
    }

    @Test
    void unauthenticatedUserCannotCancelSubscription() throws Exception {
        mockMvc.perform(
                        withCsrf(post("/api/subscription/cancel"))
                )
                .andExpect(status().isUnauthorized());

        verify(subscriptionService, never()).cancelSubscription(any());
    }

    @Test
    void ownerCanCancelSubscription() throws Exception {
        when(subscriptionService.cancelSubscription(restaurantId))
                .thenReturn(null);

        mockMvc.perform(
                        withCsrf(post("/api/subscription/cancel"))
                                .cookie(accessCookie(Role.OWNER))
                )
                .andExpect(status().isOk());

        verify(subscriptionService).cancelSubscription(restaurantId);
    }

    @Test
    void managerCannotCancelSubscription() throws Exception {
        mockMvc.perform(
                        withCsrf(post("/api/subscription/cancel"))
                                .cookie(accessCookie(Role.MANAGER))
                )
                .andExpect(status().isForbidden());

        verify(subscriptionService, never()).cancelSubscription(any());
    }

    @Test
    void superAdminCannotCancelSubscription() throws Exception {
        mockMvc.perform(
                        withCsrf(post("/api/subscription/cancel"))
                                .cookie(accessCookie(Role.SUPER_ADMIN))
                )
                .andExpect(status().isForbidden());

        verify(subscriptionService, never()).cancelSubscription(any());
    }

        @Test
    void unauthenticatedUserCannotResumeSubscription() throws Exception {
        mockMvc.perform(
                        withCsrf(post("/api/subscription/resume"))
                )
                .andExpect(status().isUnauthorized());

        verify(subscriptionService, never()).resumeSubscription(any());
    }

    @Test
    void ownerCanResumeSubscription() throws Exception {
        when(subscriptionService.resumeSubscription(restaurantId))
                .thenReturn(null);

        mockMvc.perform(
                        withCsrf(post("/api/subscription/resume"))
                                .cookie(accessCookie(Role.OWNER))
                )
                .andExpect(status().isOk());

        verify(subscriptionService).resumeSubscription(restaurantId);
    }

    @Test
    void managerCannotResumeSubscription() throws Exception {
        mockMvc.perform(
                        withCsrf(post("/api/subscription/resume"))
                                .cookie(accessCookie(Role.MANAGER))
                )
                .andExpect(status().isForbidden());

        verify(subscriptionService, never()).resumeSubscription(any());
    }

    @Test
    void superAdminCannotResumeSubscription() throws Exception {
        mockMvc.perform(
                        withCsrf(post("/api/subscription/resume"))
                                .cookie(accessCookie(Role.SUPER_ADMIN))
                )
                .andExpect(status().isForbidden());

        verify(subscriptionService, never()).resumeSubscription(any());
    }
}
