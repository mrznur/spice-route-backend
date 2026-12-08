package com.spiceroute.feedback.feedback;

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

import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

        for (Role role : new Role[]{
                Role.SUPER_ADMIN,
                Role.OWNER,
                Role.MANAGER
        }) {
            mockMvc.perform(
                    get("/api/feedback").cookie(accessCookie(role))
            ).andExpect(status().isOk());

            mockMvc.perform(
                    get("/api/feedback/stats").cookie(accessCookie(role))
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
                    "rating": 5,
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

        verify(feedbackService).submit(
                new SubmitFeedbackRequest(
                        "test-qr-token",
                        5,
                        "Great food",
                        "Test Customer",
                        "+8801712345678",
                        "en",
                        false
                )
        );
    }
}
