
package com.spiceroute.feedback.auth;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.common.SlidingWindowRateLimiter;
import com.spiceroute.feedback.domain.RefreshToken;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.repository.RefreshTokenRepository;
import com.spiceroute.feedback.repository.RestaurantRepository;
import com.spiceroute.feedback.repository.UserRepository;
import com.spiceroute.feedback.security.JwtService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository users;

    @Mock
    private RestaurantRepository restaurants;

    @Mock
    private RefreshTokenRepository refreshTokens;

    @Mock
    private PasswordEncoder encoder;

    @Mock
    private JwtService jwt;

    @Mock
    private RefreshTokenRevocationService revocationService;

    private AuthService authService;

    private final String email = "owner@example.com";
    private final String password = "password123";

    @BeforeEach
    void setUp() {
        authService = new AuthService(
                users,
                restaurants,
                refreshTokens,
                encoder,
                jwt,
                new SlidingWindowRateLimiter(),
                revocationService
        );
    }

    @Test
    void successfulOwnerLoginReturnsTokensAndStoresRefreshToken() {
        UUID restaurantId = UUID.randomUUID();
        User user = createUser(Role.OWNER, restaurantId, true);

        Restaurant restaurant = mock(Restaurant.class);
        when(restaurant.getStatus()).thenReturn(RestaurantStatus.ACTIVE);

        when(users.findByEmail(email)).thenReturn(Optional.of(user));
        when(encoder.matches(password, "hashed-password")).thenReturn(true);
        when(restaurants.findById(restaurantId))
                .thenReturn(Optional.of(restaurant));

        mockTokenGeneration(user);

        AuthResponse response = authService.login(
                new LoginRequest(email, password)
        );

        assertEquals("access-token", response.accessToken());
        assertEquals("refresh-token", response.refreshToken());

        verify(refreshTokens).save(any(RefreshToken.class));
        verify(restaurants).findById(restaurantId);
    }

    @Test
    void incorrectPasswordForExistingUserReturnsUnauthorized() {
        User user = mock(User.class);

        when(user.getPasswordHash()).thenReturn("hashed-password");
        when(users.findByEmail(email)).thenReturn(Optional.of(user));
        when(encoder.matches(password, "hashed-password")).thenReturn(false);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.login(new LoginRequest(email, password))
        );

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatus());

        verifyNoInteractions(restaurants, refreshTokens, jwt);
    }

    @Test
    void disabledUserCannotLogin() {
        User user = mock(User.class);

        when(user.getPasswordHash()).thenReturn("hashed-password");
        when(user.isActive()).thenReturn(false);

        when(users.findByEmail(email)).thenReturn(Optional.of(user));
        when(encoder.matches(password, "hashed-password")).thenReturn(true);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.login(new LoginRequest(email, password))
        );

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatus());

        verifyNoInteractions(restaurants, refreshTokens, jwt);
    }

    @Test
    void userOfSuspendedRestaurantCannotLogin() {
        UUID restaurantId = UUID.randomUUID();

        User user = mock(User.class);
        when(user.getPasswordHash()).thenReturn("hashed-password");
        when(user.isActive()).thenReturn(true);
        when(user.getRestaurantId()).thenReturn(restaurantId);

        Restaurant restaurant = mock(Restaurant.class);
        when(restaurant.getStatus()).thenReturn(RestaurantStatus.SUSPENDED);

        when(users.findByEmail(email)).thenReturn(Optional.of(user));
        when(encoder.matches(password, "hashed-password")).thenReturn(true);
        when(restaurants.findById(restaurantId))
            .thenReturn(Optional.of(restaurant));

        ApiException exception = assertThrows(
            ApiException.class,
            () -> authService.login(new LoginRequest(email, password))
        );

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatus());

        verify(restaurants).findById(restaurantId);
        verifyNoInteractions(refreshTokens, jwt);
    }
    @Test
    void superAdminCanLoginWithoutRestaurant() {
        User user = createUser(Role.SUPER_ADMIN, null, true);

        when(users.findByEmail(email)).thenReturn(Optional.of(user));
        when(encoder.matches(password, "hashed-password")).thenReturn(true);

        mockTokenGeneration(user);

        AuthResponse response = authService.login(
                new LoginRequest(email, password)
        );

        assertEquals("access-token", response.accessToken());
        assertEquals("refresh-token", response.refreshToken());

        verifyNoInteractions(restaurants);
        verify(refreshTokens).save(any(RefreshToken.class));
    }

    private User createUser(
            Role role,
            UUID restaurantId,
            boolean active
    ) {
        User user = mock(User.class);

        when(user.getId()).thenReturn(UUID.randomUUID());
        when(user.getName()).thenReturn("Test User");
        when(user.getEmail()).thenReturn(email);
        when(user.getPasswordHash()).thenReturn("hashed-password");
        when(user.getRole()).thenReturn(role);
        when(user.getRestaurantId()).thenReturn(restaurantId);
        when(user.isActive()).thenReturn(active);

        return user;
    }

    private void mockTokenGeneration(User user) {
        when(jwt.createAccessToken(user)).thenReturn("access-token");
        when(jwt.createRefreshToken(user)).thenReturn("refresh-token");
        when(jwt.getRefreshDays()).thenReturn(7L);
    }
}
