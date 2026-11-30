
package com.spiceroute.feedback.manager;

import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@WebMvcTest(
        controllers = ManagerController.class,
        excludeAutoConfiguration = UserDetailsServiceAutoConfiguration.class
)
@Import({SecurityConfig.class, JwtService.class})
class ManagerControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private ManagerService managerService;

    @MockBean
    private UserRepository users;

    @MockBean
    private RestaurantRepository restaurants;

    private final UUID restaurantId = UUID.randomUUID();
    private final UUID managerId = UUID.randomUUID();
    private final UUID branchId = UUID.randomUUID();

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

    private ManagerResponse response() {
        return new ManagerResponse(
                managerId,
                "Test Manager",
                "manager@example.com",
                true,
                Instant.now(),
                List.of()
        );
    }

    private String createRequestBody() throws Exception {
        return objectMapper.writeValueAsString(
                new CreateManagerRequest(
                        "Test Manager",
                        "manager@example.com",
                        "password123",
                        List.of(branchId),
                        restaurantId
                )
        );
    }

    private String updateRequestBody() throws Exception {
        return objectMapper.writeValueAsString(
                new UpdateManagerRequest(
                        "Updated Manager",
                        true,
                        List.of(branchId)
                )
        );
    }

    private String resetPasswordRequestBody() throws Exception {
        return objectMapper.writeValueAsString(
                new ResetPasswordRequest("newpassword123")
        );
    }

    // Authentication

    @Test
    void unauthenticatedUserCannotListManagers() throws Exception {
        mockMvc.perform(get("/api/managers"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(managerService);
    }

    // Manager restrictions

    @Test
    void managerCannotListManagers() throws Exception {
        mockMvc.perform(
                        get("/api/managers")
                                .cookie(accessCookie(Role.MANAGER))
                )
                .andExpect(status().isForbidden());

        verifyNoInteractions(managerService);
    }

    @Test
    void managerCannotCreateManager() throws Exception {
        mockMvc.perform(
                        withCsrf(post("/api/managers"))
                                .cookie(accessCookie(Role.MANAGER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(createRequestBody())
                )
                .andExpect(status().isForbidden());

        verifyNoInteractions(managerService);
    }

    @Test
    void managerCannotUpdateManager() throws Exception {
        mockMvc.perform(
                        withCsrf(put("/api/managers/{id}", managerId))
                                .cookie(accessCookie(Role.MANAGER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(updateRequestBody())
                )
                .andExpect(status().isForbidden());

        verifyNoInteractions(managerService);
    }

    @Test
    void managerCannotDeleteManager() throws Exception {
        mockMvc.perform(
                        withCsrf(delete("/api/managers/{id}", managerId))
                                .cookie(accessCookie(Role.MANAGER))
                )
                .andExpect(status().isForbidden());

        verifyNoInteractions(managerService);
    }

    @Test
    void managerCannotResetManagerPassword() throws Exception {
        mockMvc.perform(
                        withCsrf(patch("/api/managers/{id}/password", managerId))
                                .cookie(accessCookie(Role.MANAGER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(resetPasswordRequestBody())
                )
                .andExpect(status().isForbidden());

        verifyNoInteractions(managerService);
    }

    // Owner permissions

    @Test
    void ownerCanListManagers() throws Exception {
        when(managerService.list()).thenReturn(List.of(response()));

        mockMvc.perform(
                        get("/api/managers")
                                .cookie(accessCookie(Role.OWNER))
                )
                .andExpect(status().isOk());

        verify(managerService).list();
    }

    @Test
    void ownerCanCreateManager() throws Exception {
        when(managerService.create(any(CreateManagerRequest.class)))
                .thenReturn(response());

        mockMvc.perform(
                        withCsrf(post("/api/managers"))
                                .cookie(accessCookie(Role.OWNER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(createRequestBody())
                )
                .andExpect(status().isCreated());

        verify(managerService).create(any(CreateManagerRequest.class));
    }

    @Test
    void ownerCanUpdateManager() throws Exception {
        when(managerService.update(
                eq(managerId), any(UpdateManagerRequest.class)))
                .thenReturn(response());

        mockMvc.perform(
                        withCsrf(put("/api/managers/{id}", managerId))
                                .cookie(accessCookie(Role.OWNER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(updateRequestBody())
                )
                .andExpect(status().isOk());

        verify(managerService).update(
                eq(managerId), any(UpdateManagerRequest.class));
    }

    @Test
    void ownerCanDeleteManager() throws Exception {
        mockMvc.perform(
                        withCsrf(delete("/api/managers/{id}", managerId))
                                .cookie(accessCookie(Role.OWNER))
                )
                .andExpect(status().isNoContent());

        verify(managerService).delete(managerId);
    }

    @Test
    void ownerCanResetManagerPassword() throws Exception {
        mockMvc.perform(
                        withCsrf(patch("/api/managers/{id}/password", managerId))
                                .cookie(accessCookie(Role.OWNER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(resetPasswordRequestBody())
                )
                .andExpect(status().isNoContent());

        verify(managerService).resetPassword(
                eq(managerId), any(ResetPasswordRequest.class));
    }

    // Super Admin permissions

    @Test
    void superAdminCanListManagers() throws Exception {
        when(managerService.list()).thenReturn(List.of(response()));

        mockMvc.perform(
                        get("/api/managers")
                                .cookie(accessCookie(Role.SUPER_ADMIN))
                )
                .andExpect(status().isOk());

        verify(managerService).list();
    }

    @Test
    void superAdminCanCreateManager() throws Exception {
        when(managerService.create(any(CreateManagerRequest.class)))
                .thenReturn(response());

        mockMvc.perform(
                        withCsrf(post("/api/managers"))
                                .cookie(accessCookie(Role.SUPER_ADMIN))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(createRequestBody())
                )
                .andExpect(status().isCreated());

        verify(managerService).create(any(CreateManagerRequest.class));
    }

    @Test
    void superAdminCanUpdateManager() throws Exception {
        when(managerService.update(
                eq(managerId), any(UpdateManagerRequest.class)))
                .thenReturn(response());

        mockMvc.perform(
                        withCsrf(put("/api/managers/{id}", managerId))
                                .cookie(accessCookie(Role.SUPER_ADMIN))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(updateRequestBody())
                )
                .andExpect(status().isOk());

        verify(managerService).update(
                eq(managerId), any(UpdateManagerRequest.class));
    }

    @Test
    void superAdminCanDeleteManager() throws Exception {
        mockMvc.perform(
                        withCsrf(delete("/api/managers/{id}", managerId))
                                .cookie(accessCookie(Role.SUPER_ADMIN))
                )
                .andExpect(status().isNoContent());

        verify(managerService).delete(managerId);
    }

    @Test
    void superAdminCanResetManagerPassword() throws Exception {
        mockMvc.perform(
                        withCsrf(patch("/api/managers/{id}/password", managerId))
                                .cookie(accessCookie(Role.SUPER_ADMIN))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(resetPasswordRequestBody())
                )
                .andExpect(status().isNoContent());

        verify(managerService).resetPassword(
                eq(managerId), any(ResetPasswordRequest.class));
    }
}
