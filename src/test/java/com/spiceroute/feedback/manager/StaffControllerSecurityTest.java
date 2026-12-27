package com.spiceroute.feedback.manager;

import com.spiceroute.feedback.auth.UserRepository;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@WebMvcTest(
        controllers = StaffController.class,
        excludeAutoConfiguration = UserDetailsServiceAutoConfiguration.class
)
@Import({SecurityConfig.class, JwtService.class})
class StaffControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockBean
    private StaffService staffService;

    @MockBean
    private UserRepository users;

    @MockBean
    private RestaurantRepository restaurants;

    private final UUID restaurantId = UUID.randomUUID();

    private Cookie accessCookie(Role role) {
        UUID userId = UUID.randomUUID();
        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);
        when(user.getEmail()).thenReturn("staff-security@spiceroute.local");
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

    @Test
    void unauthenticatedUserCannotListStaff() throws Exception {
        mockMvc.perform(get("/api/staff"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(staffService);
    }

    @Test
    void ownerCanListStaff() throws Exception {
        when(staffService.list()).thenReturn(java.util.List.of());

        mockMvc.perform(get("/api/staff").cookie(accessCookie(Role.OWNER)))
                .andExpect(status().isOk());

        verify(staffService).list();
    }

    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request) {
        String token = UUID.randomUUID().toString();
        return request.cookie(new Cookie("XSRF-TOKEN", token))
                .header("X-XSRF-TOKEN", token);
    }

    @Test
    void managerAndServiceStaffCannotListStaff() throws Exception {
        for (Role role : java.util.List.of(
                Role.MANAGER, Role.WAITER, Role.KITCHEN_STAFF, Role.SUPER_ADMIN)) {
            mockMvc.perform(get("/api/staff").cookie(accessCookie(role)))
                    .andExpect(status().isForbidden());
        }

        verifyNoInteractions(staffService);
    }

    @Test
    void nonOwnersCannotCreateUpdateOrDeactivateStaff() throws Exception {
        String validRequest = """
                {
                  "name": "Test Staff",
                  "email": "staff@example.com",
                  "password": "secure-pass-123",
                  "role": "WAITER",
                  "branchIds": ["%s"]
                }
                """.formatted(UUID.randomUUID());
        UUID staffId = UUID.randomUUID();

        for (Role role : java.util.List.of(
                Role.MANAGER, Role.WAITER, Role.KITCHEN_STAFF, Role.SUPER_ADMIN)) {
            Cookie access = accessCookie(role);

            mockMvc.perform(withCsrf(post("/api/staff"))
                            .cookie(access)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(validRequest))
                    .andExpect(status().isForbidden());

            mockMvc.perform(withCsrf(put("/api/staff/{id}", staffId))
                            .cookie(access)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(validRequest))
                    .andExpect(status().isForbidden());

            mockMvc.perform(withCsrf(delete("/api/staff/{id}", staffId))
                            .cookie(access))
                    .andExpect(status().isForbidden());
        }

        verifyNoInteractions(staffService);
    }
}
