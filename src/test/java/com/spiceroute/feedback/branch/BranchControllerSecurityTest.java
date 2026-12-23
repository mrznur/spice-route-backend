package com.spiceroute.feedback.branch;

import com.fasterxml.jackson.databind.ObjectMapper;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
@ActiveProfiles("test")
@WebMvcTest(
    controllers = BranchController.class,
    excludeAutoConfiguration = UserDetailsServiceAutoConfiguration.class
)
@Import({SecurityConfig.class, JwtService.class})
class BranchControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private BranchService branchService;

    @MockBean
    private UserRepository users;

    @MockBean
    private RestaurantRepository restaurants;

    private final UUID restaurantId = UUID.randomUUID();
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

    private BranchResponse response() {
        return new BranchResponse(
                branchId,
                "Test Branch",
                "Dhaka",
                true,
                Instant.now(),
                true,
                true,
                20
        );
    }

    private String createRequestBody(UUID targetRestaurantId)
            throws Exception {

        BranchRequest request = new BranchRequest(
                "Test Branch",
                "Dhaka",
                null,
                targetRestaurantId
        );

        return objectMapper.writeValueAsString(request);
    }

    @Test
    void unauthenticatedUserCannotListBranches() throws Exception {
        mockMvc.perform(get("/api/branches"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void allThreeRolesCanListBranches() throws Exception {
        when(branchService.list()).thenReturn(List.of(response()));

        for (Role role : List.of(
                Role.SUPER_ADMIN,
                Role.OWNER,
                Role.MANAGER
        )) {
            mockMvc.perform(
                            get("/api/branches")
                                    .cookie(accessCookie(role))
                    )
                    .andExpect(status().isOk());
        }

        verify(branchService, times(3)).list();
    }

    @Test
    void managerCannotCreateBranch() throws Exception {
        mockMvc.perform(
                        withCsrf(post("/api/branches"))
                                .cookie(accessCookie(Role.MANAGER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(createRequestBody(restaurantId))
                )
                .andExpect(status().isForbidden());

        verify(branchService, never()).create(any());
    }

    @Test
    void ownerCanCreateBranch() throws Exception {
        when(branchService.create(any(BranchRequest.class)))
                .thenReturn(response());

        mockMvc.perform(
                        withCsrf(post("/api/branches"))
                                .cookie(accessCookie(Role.OWNER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(createRequestBody(null))
                )
                .andExpect(status().isCreated());

        verify(branchService).create(any(BranchRequest.class));
    }

    @Test
    void superAdminCanCreateBranch() throws Exception {
        when(branchService.create(any(BranchRequest.class)))
                .thenReturn(response());

        mockMvc.perform(
                        withCsrf(post("/api/branches"))
                                .cookie(accessCookie(Role.SUPER_ADMIN))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(createRequestBody(restaurantId))
                )
                .andExpect(status().isCreated());

        verify(branchService).create(any(BranchRequest.class));
    }

    @Test
    void superAdminCannotUpdateBranch() throws Exception {
        mockMvc.perform(
                        withCsrf(put("/api/branches/{id}", branchId))
                                .cookie(accessCookie(Role.SUPER_ADMIN))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(createRequestBody(null))
                )
                .andExpect(status().isForbidden());

        verify(branchService, never()).update(any(), any());
    }

    @Test
    void managerCannotUpdateBranch() throws Exception {
        mockMvc.perform(
                        withCsrf(put("/api/branches/{id}", branchId))
                                .cookie(accessCookie(Role.MANAGER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(createRequestBody(null))
                )
                .andExpect(status().isForbidden());

        verify(branchService, never()).update(any(), any());
    }

    @Test
    void ownerCanUpdateBranch() throws Exception {
        when(branchService.update(any(), any()))
                .thenReturn(response());

        mockMvc.perform(
                        withCsrf(put("/api/branches/{id}", branchId))
                                .cookie(accessCookie(Role.OWNER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(createRequestBody(null))
                )
                .andExpect(status().isOk());

        verify(branchService).update(any(), any());
    }

    @Test
    void managerCannotDeactivateBranch() throws Exception {
        mockMvc.perform(
                        withCsrf(delete("/api/branches/{id}", branchId))
                                .cookie(accessCookie(Role.MANAGER))
                )
                .andExpect(status().isForbidden());

        verify(branchService, never()).delete(any());
    }

    @Test
    void ownerCanDeactivateBranch() throws Exception {
        mockMvc.perform(
                        withCsrf(delete("/api/branches/{id}", branchId))
                                .cookie(accessCookie(Role.OWNER))
                )
                .andExpect(status().isNoContent());

        verify(branchService).delete(branchId);
    }

    @Test
    void superAdminCanDeactivateBranch() throws Exception {
        mockMvc.perform(
                        withCsrf(delete("/api/branches/{id}", branchId))
                                .cookie(accessCookie(Role.SUPER_ADMIN))
                )
                .andExpect(status().isNoContent());

        verify(branchService).delete(branchId);
    }
}
