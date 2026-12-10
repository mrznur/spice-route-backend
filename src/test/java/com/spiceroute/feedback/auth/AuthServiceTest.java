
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
import com.spiceroute.feedback.subscription.SubscriptionService;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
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

    @Mock
    private SubscriptionService subscriptionService;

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
                revocationService,
                subscriptionService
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

    @Test
    void logoutRevokesValidRefreshToken() {
        String rawToken = "valid-refresh-token";
        UUID tokenId = UUID.randomUUID();

        Claims claims = mock(Claims.class);
        RefreshToken storedToken = mock(RefreshToken.class);

        when(jwt.parse(rawToken)).thenReturn(claims);
        when(claims.get("typ", String.class)).thenReturn("refresh");
        when(refreshTokens.findByTokenHash(JwtService.hash(rawToken)))
                .thenReturn(Optional.of(storedToken));
        when(storedToken.isUsed()).thenReturn(false);
        when(storedToken.getExpiresAt())
                .thenReturn(Instant.now().plusSeconds(3600));
        when(storedToken.getId()).thenReturn(tokenId);

        assertDoesNotThrow(() -> authService.logout(rawToken));

        verify(refreshTokens).consumeIfUnused(tokenId);
    }

    @Test
    void logoutIgnoresMissingOrBlankRefreshToken() {
        assertDoesNotThrow(() -> authService.logout(null));
        assertDoesNotThrow(() -> authService.logout(""));

        verifyNoInteractions(jwt, refreshTokens);
    }

    @Test
    void logoutIgnoresInvalidJwt() {
        String rawToken = "invalid-token";

        when(jwt.parse(rawToken))
                .thenThrow(new JwtException("Invalid token"));

        assertDoesNotThrow(() -> authService.logout(rawToken));

        verifyNoInteractions(refreshTokens);
    }

    @Test
    void logoutIgnoresAccessToken() {
        String rawToken = "access-token";

        Claims claims = mock(Claims.class);

        when(jwt.parse(rawToken)).thenReturn(claims);
        when(claims.get("typ", String.class)).thenReturn("access");

        assertDoesNotThrow(() -> authService.logout(rawToken));

        verifyNoInteractions(refreshTokens);
    }

    @Test
    void logoutDoesNotRevokeAlreadyUsedRefreshToken() {
        String rawToken = "already-used-token";

        Claims claims = mock(Claims.class);
        RefreshToken storedToken = mock(RefreshToken.class);

        when(jwt.parse(rawToken)).thenReturn(claims);
        when(claims.get("typ", String.class)).thenReturn("refresh");
        when(refreshTokens.findByTokenHash(JwtService.hash(rawToken)))
                .thenReturn(Optional.of(storedToken));
        when(storedToken.isUsed()).thenReturn(true);

        assertDoesNotThrow(() -> authService.logout(rawToken));

        verify(refreshTokens, never()).consumeIfUnused(any());
    }

    @Test
    void logoutDoesNotRevokeExpiredRefreshToken() {
        String rawToken = "expired-refresh-token";

        Claims claims = mock(Claims.class);
        RefreshToken storedToken = mock(RefreshToken.class);

        when(jwt.parse(rawToken)).thenReturn(claims);
        when(claims.get("typ", String.class)).thenReturn("refresh");
        when(refreshTokens.findByTokenHash(JwtService.hash(rawToken)))
                .thenReturn(Optional.of(storedToken));
        when(storedToken.isUsed()).thenReturn(false);
        when(storedToken.getExpiresAt())
                .thenReturn(Instant.now().minusSeconds(3600));

        assertDoesNotThrow(() -> authService.logout(rawToken));

        verify(refreshTokens, never()).consumeIfUnused(any());
    }

    @Test
    void inactiveUserCannotRefresh() {
        String rawToken = "refresh-token-for-inactive-user";
        UUID userId = UUID.randomUUID();

        Claims claims = mock(Claims.class);
        RefreshToken storedToken = mock(RefreshToken.class);
        User user = mock(User.class);

        when(jwt.parse(rawToken)).thenReturn(claims);
        when(claims.get("typ", String.class)).thenReturn("refresh");
        when(refreshTokens.findByTokenHash(JwtService.hash(rawToken)))
                .thenReturn(Optional.of(storedToken));
        when(storedToken.isUsed()).thenReturn(false);
        when(storedToken.getExpiresAt())
                .thenReturn(Instant.now().plusSeconds(3600));
        when(storedToken.getUserId()).thenReturn(userId);
        when(refreshTokens.consumeIfUnused(storedToken.getId())).thenReturn(1);
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(user.isActive()).thenReturn(false);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.refresh(new RefreshRequest(rawToken))
        );

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatus());
        assertEquals("Account is disabled", exception.getMessage());

        verify(jwt, never()).createAccessToken(any());
        verify(jwt, never()).createRefreshToken(any());
        verify(refreshTokens, never()).save(any());
    }

    @Test
    void userOfSuspendedRestaurantCannotRefresh() {
        String rawToken = "refresh-token-for-suspended-restaurant";
        UUID userId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();

        Claims claims = mock(Claims.class);
        RefreshToken storedToken = mock(RefreshToken.class);
        User user = mock(User.class);
        Restaurant restaurant = mock(Restaurant.class);

        when(jwt.parse(rawToken)).thenReturn(claims);
        when(claims.get("typ", String.class)).thenReturn("refresh");
        when(refreshTokens.findByTokenHash(JwtService.hash(rawToken)))
                .thenReturn(Optional.of(storedToken));
        when(storedToken.isUsed()).thenReturn(false);
        when(storedToken.getExpiresAt())
                .thenReturn(Instant.now().plusSeconds(3600));
        when(storedToken.getUserId()).thenReturn(userId);
        when(refreshTokens.consumeIfUnused(storedToken.getId())).thenReturn(1);
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(user.isActive()).thenReturn(true);
        when(user.getRestaurantId()).thenReturn(restaurantId);
        when(restaurants.findById(restaurantId))
                .thenReturn(Optional.of(restaurant));
        when(restaurant.getStatus()).thenReturn(RestaurantStatus.SUSPENDED);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.refresh(new RefreshRequest(rawToken))
        );

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatus());
        assertEquals("Restaurant is suspended", exception.getMessage());

        verify(jwt, never()).createAccessToken(any());
        verify(jwt, never()).createRefreshToken(any());
        verify(refreshTokens, never()).save(any());
    }

    @Test
    void reusedRefreshTokenIsRejected() {
        String rawToken = "reused-refresh-token";
        UUID userId = UUID.randomUUID();

        Claims claims = mock(Claims.class);
        RefreshToken storedToken = mock(RefreshToken.class);

        when(jwt.parse(rawToken)).thenReturn(claims);
        when(claims.get("typ", String.class)).thenReturn("refresh");
        when(refreshTokens.findByTokenHash(JwtService.hash(rawToken)))
                .thenReturn(Optional.of(storedToken));
        when(storedToken.isUsed()).thenReturn(true);
        when(storedToken.getUserId()).thenReturn(userId);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.refresh(new RefreshRequest(rawToken))
        );

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatus());
        assertEquals("Refresh token already used. All sessions have been invalidated for security.", exception.getMessage());

        verify(revocationService).revokeAllForUser(userId);
        verify(jwt, never()).createAccessToken(any());
        verify(jwt, never()).createRefreshToken(any());
        verify(refreshTokens, never()).save(any());
        verify(refreshTokens, never()).consumeIfUnused(any());
    }

    @Test
    void reuseRevokesEntireTokenFamily() {
        String rawToken = "reused-refresh-token";
        UUID userId = UUID.randomUUID();

        Claims claims = mock(Claims.class);
        RefreshToken storedToken = mock(RefreshToken.class);

        when(jwt.parse(rawToken)).thenReturn(claims);
        when(claims.get("typ", String.class)).thenReturn("refresh");
        when(refreshTokens.findByTokenHash(JwtService.hash(rawToken)))
                .thenReturn(Optional.of(storedToken));
        when(storedToken.isUsed()).thenReturn(false);
        when(storedToken.getExpiresAt())
                .thenReturn(Instant.now().plusSeconds(3600));
        when(storedToken.getUserId()).thenReturn(userId);
        when(refreshTokens.consumeIfUnused(storedToken.getId())).thenReturn(0);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.refresh(new RefreshRequest(rawToken))
        );

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatus());
        assertEquals("Refresh token already used. All sessions have been invalidated for security.", exception.getMessage());

        verify(revocationService).revokeAllForUser(userId);
        verify(jwt, never()).createAccessToken(any());
        verify(jwt, never()).createRefreshToken(any());
        verify(refreshTokens, never()).save(any());
    }

    @Test
    void noTokensIssuedAfterReuseDetection() {
        String rawToken = "reused-refresh-token";
        UUID userId = UUID.randomUUID();

        Claims claims = mock(Claims.class);
        RefreshToken storedToken = mock(RefreshToken.class);

        when(jwt.parse(rawToken)).thenReturn(claims);
        when(claims.get("typ", String.class)).thenReturn("refresh");
        when(refreshTokens.findByTokenHash(JwtService.hash(rawToken)))
                .thenReturn(Optional.of(storedToken));
        when(storedToken.isUsed()).thenReturn(true);
        when(storedToken.getUserId()).thenReturn(userId);

        assertThrows(ApiException.class, () -> authService.refresh(new RefreshRequest(rawToken)));

        verify(jwt, never()).createAccessToken(any());
        verify(jwt, never()).createRefreshToken(any());
        verify(refreshTokens, never()).save(any());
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

    @Test
    void successfulRefreshRotatesTokensAndInvalidatesOldToken() {
        String oldRefreshToken = "old-refresh-token";
        String newAccessToken = "new-access-token";
        String newRefreshToken = "new-refresh-token";
        UUID userId = UUID.randomUUID();

        Claims claims = mock(Claims.class);
        RefreshToken storedToken = mock(RefreshToken.class);
        User user = mock(User.class);

        when(jwt.parse(oldRefreshToken)).thenReturn(claims);
        when(claims.get("typ", String.class)).thenReturn("refresh");
        when(refreshTokens.findByTokenHash(JwtService.hash(oldRefreshToken)))
                .thenReturn(Optional.of(storedToken));
        when(storedToken.isUsed()).thenReturn(false);
        when(storedToken.getExpiresAt())
                .thenReturn(Instant.now().plusSeconds(3600));
        when(storedToken.getUserId()).thenReturn(userId);
        when(refreshTokens.consumeIfUnused(storedToken.getId())).thenReturn(1);
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(user.isActive()).thenReturn(true);
        when(user.getId()).thenReturn(userId);
        when(jwt.createAccessToken(user)).thenReturn(newAccessToken);
        when(jwt.createRefreshToken(user)).thenReturn(newRefreshToken);
        when(jwt.getRefreshDays()).thenReturn(7L);

        AuthResponse response = authService.refresh(new RefreshRequest(oldRefreshToken));

        assertEquals(newAccessToken, response.accessToken());
        assertEquals(newRefreshToken, response.refreshToken());

        verify(refreshTokens).consumeIfUnused(storedToken.getId());

        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokens).save(captor.capture());
        RefreshToken savedToken = captor.getValue();
        assertEquals(JwtService.hash(newRefreshToken), savedToken.getTokenHash());
        assertEquals(userId, savedToken.getUserId());

        when(refreshTokens.findByTokenHash(JwtService.hash(oldRefreshToken)))
                .thenReturn(Optional.of(storedToken));
        when(storedToken.isUsed()).thenReturn(true);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.refresh(new RefreshRequest(oldRefreshToken))
        );

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatus());
        assertEquals("Refresh token already used. All sessions have been invalidated for security.", exception.getMessage());
    }

    @Test
    void expiredRefreshTokenReturnsUnauthorized() {
        String expiredToken = "expired-refresh-token";
        UUID userId = UUID.randomUUID();

        Claims claims = mock(Claims.class);
        RefreshToken storedToken = mock(RefreshToken.class);

        when(jwt.parse(expiredToken)).thenReturn(claims);
        when(claims.get("typ", String.class)).thenReturn("refresh");
        when(refreshTokens.findByTokenHash(JwtService.hash(expiredToken)))
                .thenReturn(Optional.of(storedToken));
        when(storedToken.isUsed()).thenReturn(false);
        when(storedToken.getExpiresAt())
                .thenReturn(Instant.now().minusSeconds(3600));

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.refresh(new RefreshRequest(expiredToken))
        );

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatus());
        assertEquals("Refresh token expired", exception.getMessage());

        verify(jwt, never()).createAccessToken(any());
        verify(jwt, never()).createRefreshToken(any());
        verify(refreshTokens, never()).save(any());
    }

    @Test
    void malformedRefreshTokenReturnsUnauthorized() {
        String malformedToken = "malformed.invalid.token";

        when(jwt.parse(malformedToken))
                .thenThrow(new JwtException("Invalid token"));

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.refresh(new RefreshRequest(malformedToken))
        );

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatus());
        assertEquals("Invalid or expired refresh token", exception.getMessage());

        verifyNoInteractions(refreshTokens, users);
    }

    @Test
    void unknownRefreshTokenNotInDatabaseReturnsUnauthorized() {
        String unknownToken = "unknown-refresh-token";

        Claims claims = mock(Claims.class);

        when(jwt.parse(unknownToken)).thenReturn(claims);
        when(claims.get("typ", String.class)).thenReturn("refresh");
        when(refreshTokens.findByTokenHash(JwtService.hash(unknownToken)))
                .thenReturn(Optional.empty());

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.refresh(new RefreshRequest(unknownToken))
        );

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatus());
        assertEquals("Refresh token not recognised", exception.getMessage());

        verify(jwt, never()).createAccessToken(any());
        verify(jwt, never()).createRefreshToken(any());
        verify(refreshTokens, never()).save(any());
    }

    @Test
    void logoutThenRefreshWithSameTokenReturnsUnauthorized() {
        String refreshToken = "refresh-token-to-logout";
        UUID userId = UUID.randomUUID();

        Claims claims = mock(Claims.class);
        RefreshToken storedToken = mock(RefreshToken.class);
        User user = mock(User.class);

        when(jwt.parse(refreshToken)).thenReturn(claims);
        when(claims.get("typ", String.class)).thenReturn("refresh");
        when(refreshTokens.findByTokenHash(JwtService.hash(refreshToken)))
                .thenReturn(Optional.of(storedToken));
        when(storedToken.isUsed()).thenReturn(false);
        when(storedToken.getExpiresAt())
                .thenReturn(Instant.now().plusSeconds(3600));
        when(storedToken.getId()).thenReturn(UUID.randomUUID());

        authService.logout(refreshToken);

        verify(refreshTokens).consumeIfUnused(storedToken.getId());

        when(refreshTokens.findByTokenHash(JwtService.hash(refreshToken)))
                .thenReturn(Optional.of(storedToken));
        when(storedToken.isUsed()).thenReturn(true);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.refresh(new RefreshRequest(refreshToken))
        );

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatus());
        assertEquals("Refresh token already used. All sessions have been invalidated for security.", exception.getMessage());
    }

    @Test
    void reusedTokenRevokesAllUnusedTokensForThatUserButNotOtherUsers() {
        String reusedToken = "reused-refresh-token";
        UUID targetUserId = UUID.randomUUID();
        UUID otherUserId = UUID.randomUUID();

        Claims claims = mock(Claims.class);
        RefreshToken storedToken = mock(RefreshToken.class);

        when(jwt.parse(reusedToken)).thenReturn(claims);
        when(claims.get("typ", String.class)).thenReturn("refresh");
        when(refreshTokens.findByTokenHash(JwtService.hash(reusedToken)))
                .thenReturn(Optional.of(storedToken));
        when(storedToken.isUsed()).thenReturn(true);
        when(storedToken.getUserId()).thenReturn(targetUserId);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.refresh(new RefreshRequest(reusedToken))
        );

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatus());
        assertEquals("Refresh token already used. All sessions have been invalidated for security.", exception.getMessage());

        verify(revocationService).revokeAllForUser(targetUserId);
        verify(revocationService, never()).revokeAllForUser(otherUserId);
        verify(jwt, never()).createAccessToken(any());
        verify(jwt, never()).createRefreshToken(any());
        verify(refreshTokens, never()).save(any());
        verify(refreshTokens, never()).consumeIfUnused(any());
    }

    @Test
    void raceConditionReuseRevokesAllUnusedTokensForThatUserButNotOtherUsers() {
        String reusedToken = "reused-refresh-token";
        UUID targetUserId = UUID.randomUUID();
        UUID otherUserId = UUID.randomUUID();

        Claims claims = mock(Claims.class);
        RefreshToken storedToken = mock(RefreshToken.class);

        when(jwt.parse(reusedToken)).thenReturn(claims);
        when(claims.get("typ", String.class)).thenReturn("refresh");
        when(refreshTokens.findByTokenHash(JwtService.hash(reusedToken)))
                .thenReturn(Optional.of(storedToken));
        when(storedToken.isUsed()).thenReturn(false);
        when(storedToken.getExpiresAt())
                .thenReturn(Instant.now().plusSeconds(3600));
        when(storedToken.getUserId()).thenReturn(targetUserId);
        when(refreshTokens.consumeIfUnused(storedToken.getId())).thenReturn(0);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.refresh(new RefreshRequest(reusedToken))
        );

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatus());
        assertEquals("Refresh token already used. All sessions have been invalidated for security.", exception.getMessage());

        verify(revocationService).revokeAllForUser(targetUserId);
        verify(revocationService, never()).revokeAllForUser(otherUserId);
        verify(jwt, never()).createAccessToken(any());
        verify(jwt, never()).createRefreshToken(any());
        verify(refreshTokens, never()).save(any());
    }
}
