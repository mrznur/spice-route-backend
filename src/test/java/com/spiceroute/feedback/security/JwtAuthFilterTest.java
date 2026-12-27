
package com.spiceroute.feedback.security;

import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import com.spiceroute.feedback.auth.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JwtAuthFilterTest {

    private final UserRepository users = mock(UserRepository.class);
    private final RestaurantRepository restaurants =
            mock(RestaurantRepository.class);

    private final JwtService jwtService = new JwtService(
            "test-secret-key-that-is-at-least-32-bytes-long",
            15,
            7
    );

    private final JwtAuthFilter filter =
            new JwtAuthFilter(jwtService, users, restaurants);

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void superAdminWithNullRestaurantIdIsAuthenticated() throws Exception {
        UUID userId = UUID.randomUUID();
        User user = createUser(userId, Role.SUPER_ADMIN, null);

        when(users.findById(userId)).thenReturn(Optional.of(user));

        runFilter(user);

        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();

        assertNotNull(authentication);
        assertEquals(
                Role.SUPER_ADMIN,
                ((AuthPrincipal) authentication.getPrincipal()).role()
        );

        verifyNoInteractions(restaurants);
    }

    @Test
    void ownerWithActiveRestaurantIsAuthenticated() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();

        User user = createUser(userId, Role.OWNER, restaurantId);

        Restaurant restaurant = mock(Restaurant.class);
        when(restaurant.getStatus()).thenReturn(RestaurantStatus.ACTIVE);

        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(restaurants.findById(restaurantId))
                .thenReturn(Optional.of(restaurant));

        runFilter(user);

        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();

        assertNotNull(authentication);
        assertEquals(
                Role.OWNER,
                ((AuthPrincipal) authentication.getPrincipal()).role()
        );
    }

    @Test
    void ownerWithNullRestaurantIdIsNotAuthenticated() throws Exception {
        UUID userId = UUID.randomUUID();

        User user = createUser(userId, Role.OWNER, null);

        when(users.findById(userId)).thenReturn(Optional.of(user));

        runFilter(user);

        assertNull(
                SecurityContextHolder.getContext().getAuthentication()
        );

        verifyNoInteractions(restaurants);
    }

    @Test
    void managerWithSuspendedRestaurantIsNotAuthenticated()
            throws Exception {

        UUID userId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();

        User user = createUser(userId, Role.MANAGER, restaurantId);

        Restaurant restaurant = mock(Restaurant.class);
        when(restaurant.getStatus())
                .thenReturn(RestaurantStatus.SUSPENDED);

        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(restaurants.findById(restaurantId))
                .thenReturn(Optional.of(restaurant));

        runFilter(user);

        assertNull(
                SecurityContextHolder.getContext().getAuthentication()
        );
    }

    @Test
    void inactiveUserWithValidAccessTokenIsNotAuthenticated()
            throws Exception {

        UUID userId = UUID.randomUUID();

        User user = createUser(userId, Role.OWNER, UUID.randomUUID());
        when(user.isActive()).thenReturn(false);

        when(users.findById(userId)).thenReturn(Optional.of(user));

        runFilter(user);

        assertNull(
                SecurityContextHolder.getContext().getAuthentication()
        );

        verifyNoInteractions(restaurants);
    }
    @Test
void consecutiveRefreshTokensForSameUserAreUnique() {
    UUID userId = UUID.randomUUID();
    UUID restaurantId = UUID.randomUUID();

    User user = createUser(userId, Role.OWNER, restaurantId);

    String first = jwtService.createRefreshToken(user);
    String second = jwtService.createRefreshToken(user);

    assertNotEquals(first, second);

    String firstId = jwtService.parse(first).getId();
    String secondId = jwtService.parse(second).getId();

    assertNotNull(firstId);
    assertNotNull(secondId);
    assertNotEquals(firstId, secondId);
}

    @Test
    void temporaryPasswordUserIsBlockedFromProtectedApis() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();
        User user = createUser(userId, Role.OWNER, restaurantId);
        when(user.isMustChangePassword()).thenReturn(true);

        Restaurant restaurant = mock(Restaurant.class);
        when(restaurant.getStatus()).thenReturn(RestaurantStatus.ACTIVE);
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/branches");
        request.setServletPath("/api/branches");
        request.setCookies(new Cookie("accessToken", jwtService.createAccessToken(user)));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("Password change required"));
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        assertNull(chain.getRequest());
    }

    @Test
    void temporaryPasswordUserCanReachChangePasswordEndpoint() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();
        User user = createUser(userId, Role.OWNER, restaurantId);
        when(user.isMustChangePassword()).thenReturn(true);

        Restaurant restaurant = mock(Restaurant.class);
        when(restaurant.getStatus()).thenReturn(RestaurantStatus.ACTIVE);
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/change-password");
        request.setServletPath("/api/auth/change-password");
        request.setCookies(new Cookie("accessToken", jwtService.createAccessToken(user)));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(200, response.getStatus());
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
        assertNotNull(chain.getRequest());
    }

    @Test
    void temporaryPasswordUserCanCompleteCorsPreflight() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();
        User user = createUser(userId, Role.OWNER, restaurantId);
        when(user.isMustChangePassword()).thenReturn(true);

        Restaurant restaurant = mock(Restaurant.class);
        when(restaurant.getStatus()).thenReturn(RestaurantStatus.ACTIVE);
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        MockHttpServletRequest request = new MockHttpServletRequest("OPTIONS", "/api/branches");
        request.setServletPath("/api/branches");
        request.setCookies(new Cookie("accessToken", jwtService.createAccessToken(user)));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(200, response.getStatus());
        assertNotNull(chain.getRequest());
    }

    private User createUser(
            UUID userId,
            Role role,
            UUID restaurantId
    ) {
        User user = mock(User.class);

        when(user.getId()).thenReturn(userId);
        when(user.getEmail()).thenReturn("test@spiceroute.local");
        when(user.getRole()).thenReturn(role);
        when(user.getRestaurantId()).thenReturn(restaurantId);
        when(user.isActive()).thenReturn(true);

        return user;
    }

    private void runFilter(User user) throws Exception {
        String token = jwtService.createAccessToken(user);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("accessToken", token));

        MockHttpServletResponse response =
                new MockHttpServletResponse();

        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);
    }
}
