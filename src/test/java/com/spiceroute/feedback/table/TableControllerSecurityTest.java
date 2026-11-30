
package com.spiceroute.feedback.table;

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

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@WebMvcTest(
        controllers = TableController.class,
        excludeAutoConfiguration = UserDetailsServiceAutoConfiguration.class
)
@Import({SecurityConfig.class, JwtService.class})
class TableControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private TableService tableService;

    @MockBean
    private UserRepository users;

    @MockBean
    private RestaurantRepository restaurants;

    private final UUID restaurantId = UUID.randomUUID();
    private final UUID branchId = UUID.randomUUID();
    private final UUID tableId = UUID.randomUUID();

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

    private TableResponse response() {
        return new TableResponse(
                tableId,
                branchId,
                "Table 10",
                "test-qr-token",
                true,
                Instant.now()
        );
    }

    private String tableRequestBody() throws Exception {
        return objectMapper.writeValueAsString(
                new TableRequest("Table 10", true)
        );
    }

    private String bulkRequestBody() throws Exception {
        return objectMapper.writeValueAsString(
                new BulkTablesRequest(3, "Table")
        );
    }

    // Authentication

    @Test
    void unauthenticatedUserCannotListTables() throws Exception {
        mockMvc.perform(get("/api/branches/{branchId}/tables", branchId))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(tableService);
    }

    // List permissions

    @Test
    void allThreeRolesCanListTables() throws Exception {
        when(tableService.list(branchId))
                .thenReturn(List.of(response()));

        for (Role role : List.of(
                Role.SUPER_ADMIN,
                Role.OWNER,
                Role.MANAGER
        )) {
            mockMvc.perform(
                            get("/api/branches/{branchId}/tables", branchId)
                                    .cookie(accessCookie(role))
                    )
                    .andExpect(status().isOk());
        }

        verify(tableService, times(3)).list(branchId);
    }

    // Manager restrictions

    @Test
    void managerCannotCreateTable() throws Exception {
        mockMvc.perform(
                        withCsrf(post("/api/branches/{branchId}/tables", branchId))
                                .cookie(accessCookie(Role.MANAGER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(tableRequestBody())
                )
                .andExpect(status().isForbidden());

        verifyNoInteractions(tableService);
    }

    @Test
    void managerCannotBulkCreateTables() throws Exception {
        mockMvc.perform(
                        withCsrf(post("/api/branches/{branchId}/tables/bulk", branchId))
                                .cookie(accessCookie(Role.MANAGER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bulkRequestBody())
                )
                .andExpect(status().isForbidden());

        verifyNoInteractions(tableService);
    }

    @Test
    void managerCannotUpdateTable() throws Exception {
        mockMvc.perform(
                        withCsrf(put("/api/tables/{id}", tableId))
                                .cookie(accessCookie(Role.MANAGER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(tableRequestBody())
                )
                .andExpect(status().isForbidden());

        verifyNoInteractions(tableService);
    }

    @Test
    void managerCannotDeleteTable() throws Exception {
        mockMvc.perform(
                        withCsrf(delete("/api/tables/{id}", tableId))
                                .cookie(accessCookie(Role.MANAGER))
                )
                .andExpect(status().isForbidden());

        verifyNoInteractions(tableService);
    }

    // Owner permissions

    @Test
    void ownerCanCreateTable() throws Exception {
        when(tableService.create(eq(branchId), any(TableRequest.class)))
                .thenReturn(response());

        mockMvc.perform(
                        withCsrf(post("/api/branches/{branchId}/tables", branchId))
                                .cookie(accessCookie(Role.OWNER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(tableRequestBody())
                )
                .andExpect(status().isCreated());

        verify(tableService).create(eq(branchId), any(TableRequest.class));
    }

    @Test
    void ownerCanBulkCreateTables() throws Exception {
        when(tableService.createBulk(eq(branchId), any(BulkTablesRequest.class)))
                .thenReturn(new BulkTablesResponse(List.of(response()), List.of()));

        mockMvc.perform(
                        withCsrf(post("/api/branches/{branchId}/tables/bulk", branchId))
                                .cookie(accessCookie(Role.OWNER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bulkRequestBody())
                )
                .andExpect(status().isCreated());

        verify(tableService).createBulk(
                eq(branchId), any(BulkTablesRequest.class)
        );
    }

    @Test
    void ownerCanUpdateTable() throws Exception {
        when(tableService.update(eq(tableId), any(TableRequest.class)))
                .thenReturn(response());

        mockMvc.perform(
                        withCsrf(put("/api/tables/{id}", tableId))
                                .cookie(accessCookie(Role.OWNER))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(tableRequestBody())
                )
                .andExpect(status().isOk());

        verify(tableService).update(eq(tableId), any(TableRequest.class));
    }

    @Test
    void ownerCanDeleteTable() throws Exception {
        mockMvc.perform(
                        withCsrf(delete("/api/tables/{id}", tableId))
                                .cookie(accessCookie(Role.OWNER))
                )
                .andExpect(status().isNoContent());

        verify(tableService).delete(tableId);
    }

    // Super Admin permissions

    @Test
    void superAdminCanCreateTable() throws Exception {
        when(tableService.create(eq(branchId), any(TableRequest.class)))
                .thenReturn(response());

        mockMvc.perform(
                        withCsrf(post("/api/branches/{branchId}/tables", branchId))
                                .cookie(accessCookie(Role.SUPER_ADMIN))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(tableRequestBody())
                )
                .andExpect(status().isCreated());

        verify(tableService).create(eq(branchId), any(TableRequest.class));
    }

    @Test
    void superAdminCanBulkCreateTables() throws Exception {
        when(tableService.createBulk(eq(branchId), any(BulkTablesRequest.class)))
                .thenReturn(new BulkTablesResponse(List.of(response()), List.of()));

        mockMvc.perform(
                        withCsrf(post("/api/branches/{branchId}/tables/bulk", branchId))
                                .cookie(accessCookie(Role.SUPER_ADMIN))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bulkRequestBody())
                )
                .andExpect(status().isCreated());

        verify(tableService).createBulk(
                eq(branchId), any(BulkTablesRequest.class)
        );
    }

    @Test
    void superAdminCanUpdateTable() throws Exception {
        when(tableService.update(eq(tableId), any(TableRequest.class)))
                .thenReturn(response());

        mockMvc.perform(
                        withCsrf(put("/api/tables/{id}", tableId))
                                .cookie(accessCookie(Role.SUPER_ADMIN))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(tableRequestBody())
                )
                .andExpect(status().isOk());

        verify(tableService).update(eq(tableId), any(TableRequest.class));
    }

    @Test
    void superAdminCanDeleteTable() throws Exception {
        mockMvc.perform(
                        withCsrf(delete("/api/tables/{id}", tableId))
                                .cookie(accessCookie(Role.SUPER_ADMIN))
                )
                .andExpect(status().isNoContent());

        verify(tableService).delete(tableId);
    }
}
