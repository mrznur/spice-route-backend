
package com.spiceroute.feedback.feedback.analytics;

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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@WebMvcTest(
        controllers = AnalyticsController.class,
        excludeAutoConfiguration = UserDetailsServiceAutoConfiguration.class
)
@Import({SecurityConfig.class, JwtService.class})
class AnalyticsControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockBean
    private AnalyticsService analyticsService;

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

        return new Cookie(
                "accessToken",
                jwtService.createAccessToken(user)
        );
    }

    @Test
    void unauthenticatedUsersCannotAccessAnalyticsEndpoints()
            throws Exception {

        mockMvc.perform(get("/api/analytics/summary"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/analytics/trend"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/analytics/branches"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(analyticsService);
    }

    @Test
    void allThreeRolesCanAccessAllAnalyticsEndpoints()
            throws Exception {

        for (Role role : new Role[]{
                Role.SUPER_ADMIN,
                Role.OWNER,
                Role.MANAGER
        }) {
            Cookie cookie = accessCookie(role);

            mockMvc.perform(
                    get("/api/analytics/summary").cookie(cookie)
            ).andExpect(status().isOk());

            cookie = accessCookie(role);

            mockMvc.perform(
                    get("/api/analytics/trend").cookie(cookie)
            ).andExpect(status().isOk());

            cookie = accessCookie(role);

            mockMvc.perform(
                    get("/api/analytics/branches").cookie(cookie)
            ).andExpect(status().isOk());
        }

        verify(analyticsService, times(3))
                .summary(null, null, null, null, null, null);

        verify(analyticsService, times(3))
                .trend(null, null, null, null, null, null, "day");

        verify(analyticsService, times(3))
                .branches(null, null, null, null);
    }
}
