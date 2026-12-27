package com.spiceroute.feedback.feedback;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import com.spiceroute.feedback.auth.UserRepository;
import com.spiceroute.feedback.security.JwtService;
import com.spiceroute.feedback.security.SecurityConfig;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@WebMvcTest(
        controllers = FeedbackController.class,
        excludeAutoConfiguration = UserDetailsServiceAutoConfiguration.class
)
@Import({SecurityConfig.class, JwtService.class})
class FeedbackControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockBean
    private FeedbackService feedbackService;

    @MockBean
    private FeedbackSubmissionService feedbackSubmissionService;

    @MockBean
    private UserRepository users;

    @MockBean
    private RestaurantRepository restaurants;

    private final UUID restaurantA = UUID.randomUUID();
    private final UUID restaurantB = UUID.randomUUID();

    @BeforeEach
    void resetMocks() {
        reset(feedbackService, feedbackSubmissionService, users, restaurants);
    }

    private Cookie accessCookie(Role role, UUID restaurantId) {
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

    private void stubServiceListSuccess() {
        when(feedbackService.list(
                any(), any(), any(), any(), any(), any(), any(), anyInt(), anyInt()
        )).thenReturn(new FeedbackPageResponse(
                List.of(), 0L, 0, 0, 20
        ));
    }

    private void stubServiceStatsSuccess() {
        when(feedbackService.stats(any())).thenReturn(new FeedbackStatsResponse(
                0L, null, 0L, 0L, 0L, 0L, 0L
        ));
    }

    private void stubServiceThrowCrossTenant() {
        when(feedbackService.list(
                any(), any(), any(), any(), any(), any(), any(), anyInt(), anyInt()
        )).thenThrow(new ApiException(HttpStatus.NOT_FOUND, "Branch not found"));

        when(feedbackService.stats(any())).thenThrow(new ApiException(HttpStatus.NOT_FOUND, "Branch not found"));
    }

    @Test
    void unauthenticatedUsersCannotAccessFeedbackDashboardEndpoints()
            throws Exception {

        mockMvc.perform(get("/api/feedback"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/feedback/stats"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(feedbackService);
    }

    @Test
    void allThreeRolesCanAccessFeedbackDashboardEndpoints()
            throws Exception {

        stubServiceListSuccess();
        stubServiceStatsSuccess();

        for (Role role : new Role[]{
                Role.SUPER_ADMIN,
                Role.OWNER,
                Role.MANAGER
        }) {
            UUID restaurantId = role == Role.SUPER_ADMIN ? null : restaurantA;

            mockMvc.perform(
                    get("/api/feedback").cookie(accessCookie(role, restaurantId))
            ).andExpect(status().isOk());

            mockMvc.perform(
                    get("/api/feedback/stats").cookie(accessCookie(role, restaurantId))
            ).andExpect(status().isOk());
        }

        verify(feedbackService, times(3)).list(
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                eq(0),
                eq(20)
        );

        verify(feedbackService, times(3)).stats(isNull());
    }

    @Test
    void publicFeedbackSubmissionDoesNotRequireAuthentication()
            throws Exception {

        String requestBody = """
                {
                    "qrToken": "test-qr-token",
                    "sessionToken": "test-session-token",
                    "rating": 5,
                    "foodRating": 5,
                    "serviceRating": 5,
                    "ambienceRating": 5,
                    "comment": "Great food",
                    "customerName": "Test Customer",
                    "customerPhone": "+8801712345678",
                    "language": "en",
                    "anonymous": false
                }
                """;

        mockMvc.perform(
                post("/api/public/feedback")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody)
        ).andExpect(status().isCreated());

        verify(feedbackSubmissionService).submit(
                new SubmitFeedbackRequest(
                        "test-qr-token",
                        5,
                        "Great food",
                        "Test Customer",
                        "+8801712345678",
                        "en",
                        false,
                        "test-session-token",
                        5,
                        null,
                        5,
                        null,
                        5,
                        null
                )
        );
    }

    @Test
    void superAdminCanAccessFeedbackAcrossRestaurants()
            throws Exception {

        stubServiceListSuccess();
        stubServiceStatsSuccess();

        UUID userId = UUID.randomUUID();
        User superAdmin = mock(User.class);
        when(superAdmin.getId()).thenReturn(userId);
        when(superAdmin.getEmail()).thenReturn("admin@spiceroute.local");
        when(superAdmin.getRole()).thenReturn(Role.SUPER_ADMIN);
        when(superAdmin.getRestaurantId()).thenReturn(null);
        when(superAdmin.isActive()).thenReturn(true);
        when(users.findById(userId)).thenReturn(Optional.of(superAdmin));

        Cookie superAdminCookie = new Cookie(
                "accessToken",
                jwtService.createAccessToken(superAdmin)
        );

        // SUPER_ADMIN can filter by branchId from any restaurant
        mockMvc.perform(
                get("/api/feedback")
                        .cookie(superAdminCookie)
                        .param("branchId", restaurantB.toString())
        ).andExpect(status().isOk());

        mockMvc.perform(
                get("/api/feedback/stats")
                        .cookie(superAdminCookie)
                        .param("branchId", restaurantB.toString())
        ).andExpect(status().isOk());

        // Should call service with the branchId parameter
        verify(feedbackService).list(
                eq(restaurantB), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), eq(0), eq(20)
        );
        verify(feedbackService).stats(eq(restaurantB));
    }

    @Test
    void ownerCannotAccessAnotherRestaurantsBranchViaFilter()
            throws Exception {

        stubServiceThrowCrossTenant();

        Cookie ownerCookie = accessCookie(Role.OWNER, restaurantA);

        // OWNER from restaurantA trying to access branch from restaurantB
        mockMvc.perform(
                get("/api/feedback")
                        .cookie(ownerCookie)
                        .param("branchId", restaurantB.toString())
        ).andExpect(status().isNotFound());

        mockMvc.perform(
                get("/api/feedback/stats")
                        .cookie(ownerCookie)
                        .param("branchId", restaurantB.toString())
        ).andExpect(status().isNotFound());

        verify(feedbackService).list(
                eq(restaurantB), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), eq(0), eq(20)
        );
        verify(feedbackService).stats(eq(restaurantB));
    }

    @Test
    void ownerCannotAccessAnotherRestaurantsTableViaFilter()
            throws Exception {

        stubServiceThrowCrossTenant();

        UUID tableId = UUID.randomUUID();
        Cookie ownerCookie = accessCookie(Role.OWNER, restaurantA);

        // OWNER from restaurantA trying to access table from restaurantB
        mockMvc.perform(
                get("/api/feedback")
                        .cookie(ownerCookie)
                        .param("tableId", tableId.toString())
        ).andExpect(status().isNotFound());

        verify(feedbackService).list(
                isNull(), eq(tableId), isNull(), isNull(), isNull(), isNull(), isNull(), eq(0), eq(20)
        );
    }

    @Test
    void managerCanAccessAssignedBranchOnly()
            throws Exception {

        stubServiceListSuccess();
        stubServiceStatsSuccess();

        UUID branchA = UUID.randomUUID();
        UUID branchB = UUID.randomUUID();
        Cookie managerCookie = accessCookie(Role.MANAGER, restaurantA);

        // MANAGER with access to branchA (service will allow)
        when(feedbackService.list(
                eq(branchA), isNull(), any(), any(), any(), any(), any(), anyInt(), anyInt()
        )).thenReturn(new FeedbackPageResponse(List.of(), 0L, 0, 0, 20));

        when(feedbackService.stats(eq(branchA)))
                .thenReturn(new FeedbackStatsResponse(0L, null, 0L, 0L, 0L, 0L, 0L));

        mockMvc.perform(
                get("/api/feedback")
                        .cookie(managerCookie)
                        .param("branchId", branchA.toString())
        ).andExpect(status().isOk());

        mockMvc.perform(
                get("/api/feedback/stats")
                        .cookie(managerCookie)
                        .param("branchId", branchA.toString())
        ).andExpect(status().isOk());

        verify(feedbackService).list(
                eq(branchA), isNull(), any(), any(), any(), any(), any(), eq(0), eq(20)
        );
        verify(feedbackService).stats(eq(branchA));
    }

    @Test
    void managerCannotAccessUnassignedBranch()
            throws Exception {

        stubServiceThrowCrossTenant();

        UUID branchA = UUID.randomUUID();
        UUID branchB = UUID.randomUUID();
        Cookie managerCookie = accessCookie(Role.MANAGER, restaurantA);

        // MANAGER trying to access branchB (not assigned)
        mockMvc.perform(
                get("/api/feedback")
                        .cookie(managerCookie)
                        .param("branchId", branchB.toString())
        ).andExpect(status().isNotFound());

        mockMvc.perform(
                get("/api/feedback/stats")
                        .cookie(managerCookie)
                        .param("branchId", branchB.toString())
        ).andExpect(status().isNotFound());

        verify(feedbackService).list(
                eq(branchB), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), eq(0), eq(20)
        );
        verify(feedbackService).stats(eq(branchB));
    }

    @Test
    void managerCannotAccessTableFromUnassignedBranch()
            throws Exception {

        stubServiceThrowCrossTenant();

        UUID branchA = UUID.randomUUID();
        UUID branchB = UUID.randomUUID();
        UUID tableB = UUID.randomUUID();
        Cookie managerCookie = accessCookie(Role.MANAGER, restaurantA);

        // MANAGER with access to branchA, trying to access table from branchB
        mockMvc.perform(
                get("/api/feedback")
                        .cookie(managerCookie)
                        .param("tableId", tableB.toString())
        ).andExpect(status().isNotFound());

        verify(feedbackService).list(
                isNull(), eq(tableB), isNull(), isNull(), isNull(), isNull(), isNull(), eq(0), eq(20)
        );
    }

    @Test
    void managerWithNoAssignedBranchesGetsEmptyResults()
            throws Exception {

        stubServiceListSuccess();
        stubServiceStatsSuccess();

        Cookie managerCookie = accessCookie(Role.MANAGER, restaurantA);

        // No branch filter - should return empty results (not error)
        mockMvc.perform(
                get("/api/feedback").cookie(managerCookie)
        ).andExpect(status().isOk());

        mockMvc.perform(
                get("/api/feedback/stats").cookie(managerCookie)
        ).andExpect(status().isOk());

        verify(feedbackService).list(
                isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), eq(0), eq(20)
        );
        verify(feedbackService).stats(isNull());
    }

    @Test
    void invalidBranchIdFormatReturnsBadRequest()
            throws Exception {

        Cookie ownerCookie = accessCookie(Role.OWNER, restaurantA);

        mockMvc.perform(
                get("/api/feedback")
                        .cookie(ownerCookie)
                        .param("branchId", "not-a-uuid")
        ).andExpect(status().isBadRequest());

        verifyNoInteractions(feedbackService);
    }

    @Test
    void invalidTableIdFormatReturnsBadRequest()
            throws Exception {

        Cookie ownerCookie = accessCookie(Role.OWNER, restaurantA);

        mockMvc.perform(
                get("/api/feedback")
                        .cookie(ownerCookie)
                        .param("tableId", "not-a-uuid")
        ).andExpect(status().isBadRequest());

        verifyNoInteractions(feedbackService);
    }

    @Test
    void suspendedRestaurantUserCannotAccessFeedback()
            throws Exception {

        UUID userId = UUID.randomUUID();
        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);
        when(user.getEmail()).thenReturn("test@spiceroute.local");
        when(user.getRole()).thenReturn(Role.OWNER);
        when(user.getRestaurantId()).thenReturn(restaurantA);
        when(user.isActive()).thenReturn(true);
        when(users.findById(userId)).thenReturn(Optional.of(user));

        Restaurant suspendedRestaurant = mock(Restaurant.class);
        when(suspendedRestaurant.getStatus()).thenReturn(RestaurantStatus.SUSPENDED);
        when(restaurants.findById(restaurantA))
                .thenReturn(Optional.of(suspendedRestaurant));

        Cookie suspendedCookie = new Cookie(
                "accessToken",
                jwtService.createAccessToken(user)
        );

        mockMvc.perform(
                get("/api/feedback").cookie(suspendedCookie)
        ).andExpect(status().isUnauthorized());

        mockMvc.perform(
                get("/api/feedback/stats").cookie(suspendedCookie)
        ).andExpect(status().isUnauthorized());

        verifyNoInteractions(feedbackService);
    }

    @Test
    void inactiveUserCannotAccessFeedback()
            throws Exception {

        UUID userId = UUID.randomUUID();
        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);
        when(user.getEmail()).thenReturn("test@spiceroute.local");
        when(user.getRole()).thenReturn(Role.OWNER);
        when(user.getRestaurantId()).thenReturn(restaurantA);
        when(user.isActive()).thenReturn(false);
        when(users.findById(userId)).thenReturn(Optional.of(user));

        Restaurant activeRestaurant = mock(Restaurant.class);
        when(activeRestaurant.getStatus()).thenReturn(RestaurantStatus.ACTIVE);
        when(restaurants.findById(restaurantA))
                .thenReturn(Optional.of(activeRestaurant));

        Cookie inactiveCookie = new Cookie(
                "accessToken",
                jwtService.createAccessToken(user)
        );

        mockMvc.perform(
                get("/api/feedback").cookie(inactiveCookie)
        ).andExpect(status().isUnauthorized());

        mockMvc.perform(
                get("/api/feedback/stats").cookie(inactiveCookie)
        ).andExpect(status().isUnauthorized());

        verifyNoInteractions(feedbackService);
    }

    @Test
    void stateChangingRequestRequiresCsrfToken()
            throws Exception {

        String requestBody = """
                {
                    "qrToken": "test-qr-token",
                    "rating": 5,
                    "comment": "Great food",
                    "customerName": "Test Customer",
                    "customerPhone": "+8801712345678",
                    "language": "en",
                    "anonymous": false
                }
                """;

        // POST /api/public/feedback requires CSRF
        mockMvc.perform(
                post("/api/public/feedback")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody)
        ).andExpect(status().isForbidden());

        verifyNoInteractions(feedbackService, feedbackSubmissionService);
    }
}