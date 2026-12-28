package com.spiceroute.feedback.auth;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.common.SlidingWindowRateLimiter;
import com.spiceroute.feedback.domain.RefreshToken;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.email.EmailService;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import com.spiceroute.feedback.security.AuthPrincipal;
import com.spiceroute.feedback.security.JwtService;
import com.spiceroute.feedback.subscription.SubscriptionService;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.quality.Strictness;
import org.mockito.junit.jupiter.MockitoSettings;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Date;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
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

    @Mock
    private EmailService emailService;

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
                mock(SlidingWindowRateLimiter.class),
                revocationService,
                subscriptionService,
                emailService,
                24L,   // verificationTokenExpiryHours
                3,     // resendMaxAttempts
                1L,    // resendWindowHours
                30L,   // resetTokenExpiryMinutes
                3,     // resetMaxAttempts
                1L     // resetWindowHours
        );
    }

    @Test
    void successfulOwnerLoginReturnsTokensAndStoresRefreshToken() {
        UUID restaurantId = UUID.randomUUID();
        User user = createUser(Role.OWNER, restaurantId, true, true);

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
        lenient().when(user.getPasswordHash()).thenReturn("hashed-password");
        lenient().when(user.isActive()).thenReturn(true);
        lenient().when(user.getRestaurantId()).thenReturn(restaurantId);
        lenient().when(user.isEmailVerified()).thenReturn(true);

        Restaurant restaurant = mock(Restaurant.class);
        lenient().when(restaurant.getStatus()).thenReturn(RestaurantStatus.SUSPENDED);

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
        User user = createUser(Role.SUPER_ADMIN, null, true, true);

        when(users.findByEmail(email)).thenReturn(Optional.of(user));
        when(encoder.matches(password, "hashed-password")).thenReturn(true);

        // Only stub JWT methods that are actually called for SUPER_ADMIN (no restaurant check)
        when(jwt.createAccessToken(user)).thenReturn("access-token");
        when(jwt.createRefreshToken(user)).thenReturn("refresh-token");
        when(jwt.getRefreshHours()).thenReturn(4L);

        AuthResponse response = authService.login(
                new LoginRequest(email, password)
        );

        assertEquals("access-token", response.accessToken());
        assertEquals("refresh-token", response.refreshToken());

        verifyNoInteractions(restaurants);
        verify(refreshTokens).save(any(RefreshToken.class));
    }

    @Test
    void managerCanLoginWithoutEmailVerification() {
        UUID restaurantId = UUID.randomUUID();
        User user = createUser(Role.MANAGER, restaurantId, true, false);

        Restaurant restaurant = mock(Restaurant.class);
        when(restaurant.getStatus()).thenReturn(RestaurantStatus.ACTIVE);

        when(users.findByEmail(email)).thenReturn(Optional.of(user));
        when(encoder.matches(password, "hashed-password")).thenReturn(true);
        when(restaurants.findById(restaurantId))
                .thenReturn(Optional.of(restaurant));

        // Only stub JWT methods that are actually called for MANAGER (restaurant check runs but no email verification)
        when(jwt.createAccessToken(user)).thenReturn("access-token");
        when(jwt.createRefreshToken(user)).thenReturn("refresh-token");
        when(jwt.getRefreshHours()).thenReturn(4L);

        AuthResponse response = authService.login(
                new LoginRequest(email, password)
        );

        assertEquals("access-token", response.accessToken());
        assertEquals("refresh-token", response.refreshToken());

        verify(restaurants).findById(restaurantId);
    }

    @Test
    void unverifiedOwnerCannotLogin() {
        UUID restaurantId = UUID.randomUUID();
        User user = createUser(Role.OWNER, restaurantId, true, false);

        when(users.findByEmail(email)).thenReturn(Optional.of(user));
        when(encoder.matches(password, "hashed-password")).thenReturn(true);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.login(new LoginRequest(email, password))
        );

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatus());
        assertEquals("Email not verified. Please check your inbox for the verification link.", exception.getMessage());

        verifyNoInteractions(refreshTokens, jwt, restaurants);
    }

    @Test
    void logoutRevokesValidRefreshToken() {
        String rawToken = "valid-refresh-token";
        UUID tokenId = UUID.randomUUID();

        Claims claims = mock(Claims.class);
        RefreshToken storedToken = mock(RefreshToken.class);

        when(jwt.parse(rawToken)).thenReturn(claims);
        when(claims.get("typ", String.class)).thenReturn("refresh");
        when(claims.getIssuedAt()).thenReturn(Date.from(Instant.now().minusSeconds(60)));
        when(claims.getIssuedAt()).thenReturn(Date.from(Instant.now().minusSeconds(60)));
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
        when(claims.getIssuedAt()).thenReturn(Date.from(Instant.now().minusSeconds(60)));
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
        when(claims.getIssuedAt()).thenReturn(Date.from(Instant.now().minusSeconds(60)));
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
        when(claims.getIssuedAt()).thenReturn(Date.from(Instant.now().minusSeconds(60)));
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
        when(claims.getIssuedAt()).thenReturn(Date.from(Instant.now().minusSeconds(60)));
        when(refreshTokens.findByTokenHash(JwtService.hash(rawToken)))
                .thenReturn(Optional.of(storedToken));
        when(storedToken.isUsed()).thenReturn(false);
        when(storedToken.getExpiresAt())
                .thenReturn(Instant.now().plusSeconds(3600));
        when(storedToken.getUserId()).thenReturn(userId);
        when(refreshTokens.consumeIfUnused(storedToken.getId())).thenReturn(1);
        when(users.findById(userId)).thenReturn(Optional.of(user));
        lenient().when(user.isActive()).thenReturn(true);
        lenient().when(user.getRestaurantId()).thenReturn(restaurantId);
        lenient().when(user.isEmailVerified()).thenReturn(true);
        lenient().when(restaurants.findById(restaurantId))
                .thenReturn(Optional.of(restaurant));
        lenient().when(restaurant.getStatus()).thenReturn(RestaurantStatus.SUSPENDED);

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
        when(claims.getIssuedAt()).thenReturn(Date.from(Instant.now().minusSeconds(60)));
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

        verify(revocationService).revokeAllForUserSecurity(userId);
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
        when(claims.getIssuedAt()).thenReturn(Date.from(Instant.now().minusSeconds(60)));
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

        verify(revocationService).revokeAllForUserSecurity(userId);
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
        when(claims.getIssuedAt()).thenReturn(Date.from(Instant.now().minusSeconds(60)));
        when(refreshTokens.findByTokenHash(JwtService.hash(rawToken)))
                .thenReturn(Optional.of(storedToken));
        when(storedToken.isUsed()).thenReturn(true);
        when(storedToken.getUserId()).thenReturn(userId);

        assertThrows(ApiException.class, () -> authService.refresh(new RefreshRequest(rawToken)));

        verify(jwt, never()).createAccessToken(any());
        verify(jwt, never()).createRefreshToken(any());
        verify(refreshTokens, never()).save(any());
    }

    /**
     * Creates a mock User with only the stubs needed for authentication checks.
     * JWT generation stubs (getId, getName, getEmail) are NOT included here -
     * tests that need successful authentication must add them explicitly.
     * 
     * Stubs that are role-specific (not used for all roles) are marked lenient
     * to avoid UnnecessaryStubbingException in tests where they aren't invoked.
     */

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAs(UUID userId) {
        AuthPrincipal principal = new AuthPrincipal(
                userId,
                "owner@example.com",
                Role.OWNER,
                UUID.randomUUID()
        );

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null)
        );
    }

    @Test
    void changePasswordUpdatesHashAndRevokesAllRefreshTokens() {
        UUID userId = UUID.randomUUID();
        User user = mock(User.class);

        authenticateAs(userId);
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(user.getPasswordHash()).thenReturn("old-hash");
        when(encoder.matches("Current123!", "old-hash")).thenReturn(true);
        when(encoder.matches("NewPassword123!", "old-hash")).thenReturn(false);
        when(encoder.encode("NewPassword123!")).thenReturn("new-hash");

        assertDoesNotThrow(
                () -> authService.changePassword("Current123!", "NewPassword123!")
        );

        verify(user).setPasswordHash("new-hash");
        verify(revocationService).revokeAllForUser(userId);
    }

    @Test
    void changePasswordRejectsIncorrectCurrentPassword() {
        UUID userId = UUID.randomUUID();
        User user = mock(User.class);

        authenticateAs(userId);
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(user.getPasswordHash()).thenReturn("old-hash");
        when(encoder.matches("WrongPassword123!", "old-hash")).thenReturn(false);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.changePassword(
                        "WrongPassword123!",
                        "NewPassword123!"
                )
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Current password is incorrect", exception.getMessage());
        verify(user, never()).setPasswordHash(anyString());
        verifyNoInteractions(revocationService);
    }

    @Test
    void changePasswordRejectsReusingCurrentPassword() {
        UUID userId = UUID.randomUUID();
        User user = mock(User.class);

        authenticateAs(userId);
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(user.getPasswordHash()).thenReturn("old-hash");
        when(encoder.matches("Current123!", "old-hash")).thenReturn(true);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.changePassword(
                        "Current123!",
                        "Current123!"
                )
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals(
                "New password must be different from current password",
                exception.getMessage()
        );
        verify(user, never()).setPasswordHash(anyString());
        verifyNoInteractions(revocationService);
    }

    @Test
    void changePasswordRejectsNonAsciiPassword() {
        UUID userId = UUID.randomUUID();
        User user = mock(User.class);

        authenticateAs(userId);
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(user.getPasswordHash()).thenReturn("old-hash");
        when(encoder.matches("Current123!", "old-hash")).thenReturn(true);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.changePassword(
                        "Current123!",
                        "validPassé123"
                )
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals(
                "Password must contain printable ASCII characters only",
                exception.getMessage()
        );
        verify(user, never()).setPasswordHash(anyString());
        verifyNoInteractions(revocationService);
    }

    private User createUser(
            Role role,
            UUID restaurantId,
            boolean active,
            boolean emailVerified
    ) {
        User user = mock(User.class);

        lenient().when(user.getPasswordHash()).thenReturn("hashed-password");
        lenient().when(user.getName()).thenReturn("Test User");
        lenient().when(user.getEmail()).thenReturn("owner@example.com");
        lenient().when(user.isActive()).thenReturn(active);
        lenient().when(user.isEmailVerified()).thenReturn(emailVerified);
        lenient().when(user.getRestaurantId()).thenReturn(restaurantId);
        lenient().when(user.getRole()).thenReturn(role);

        return user;
    }

    private void mockTokenGeneration(User user) {
        when(jwt.createAccessToken(user)).thenReturn("access-token");
        when(jwt.createRefreshToken(user)).thenReturn("refresh-token");
        when(jwt.getRefreshHours()).thenReturn(4L);
    }

    @Test
    void refreshRejectsTokensIssuedMoreThanFourHoursAgo() {
        String oldRefreshToken = "expired-refresh-token";
        Claims claims = mock(Claims.class);

        when(jwt.parse(oldRefreshToken)).thenReturn(claims);
        when(claims.get("typ", String.class)).thenReturn("refresh");
        when(claims.getIssuedAt()).thenReturn(Date.from(Instant.now().minusSeconds(5 * 60 * 60)));
        when(claims.getIssuedAt()).thenReturn(Date.from(Instant.now().minusSeconds(5 * 60 * 60)));
        when(jwt.getRefreshHours()).thenReturn(4L);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.refresh(new RefreshRequest(oldRefreshToken))
        );

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatus());
        assertEquals("Refresh token expired", exception.getMessage());
        verifyNoInteractions(refreshTokens);
    }

    @Test
    void successfulRefreshRotatesTokensAndInvalidatesOldToken() {
        String oldRefreshToken = "old-refresh-token";
        String newAccessToken = "new-access-token";
        String newRefreshToken = "new-refresh-token";
        UUID userId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();

        Claims claims = mock(Claims.class);
        RefreshToken storedToken = mock(RefreshToken.class);
        User user = mock(User.class);
        Restaurant restaurant = mock(Restaurant.class);

        when(jwt.parse(oldRefreshToken)).thenReturn(claims);
        when(claims.get("typ", String.class)).thenReturn("refresh");
        when(claims.getIssuedAt()).thenReturn(Date.from(Instant.now().minusSeconds(60)));
        when(refreshTokens.findByTokenHash(JwtService.hash(oldRefreshToken)))
                .thenReturn(Optional.of(storedToken));
        when(storedToken.isUsed()).thenReturn(false);
        when(storedToken.getExpiresAt())
                .thenReturn(Instant.now().plusSeconds(3600));
        when(storedToken.getUserId()).thenReturn(userId);
        when(refreshTokens.consumeIfUnused(storedToken.getId())).thenReturn(1);
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(user.isActive()).thenReturn(true);
        when(user.isEmailVerified()).thenReturn(true);
        when(user.getRole()).thenReturn(Role.OWNER);
        when(user.getRestaurantId()).thenReturn(restaurantId);
        // getId() is only used in JWT generation which is stubbed directly - mark lenient
        lenient().when(user.getId()).thenReturn(userId);
        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));
        when(restaurant.getStatus()).thenReturn(RestaurantStatus.ACTIVE);
        when(jwt.createAccessToken(user)).thenReturn(newAccessToken);
        when(jwt.createRefreshToken(user)).thenReturn(newRefreshToken);
        when(jwt.getRefreshHours()).thenReturn(4L);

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
        when(claims.getIssuedAt()).thenReturn(Date.from(Instant.now().minusSeconds(60)));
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
        when(claims.getIssuedAt()).thenReturn(Date.from(Instant.now().minusSeconds(60)));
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
        when(claims.getIssuedAt()).thenReturn(Date.from(Instant.now().minusSeconds(60)));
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
        when(claims.getIssuedAt()).thenReturn(Date.from(Instant.now().minusSeconds(60)));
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

        verify(revocationService).revokeAllForUserSecurity(targetUserId);
        verify(revocationService, never()).revokeAllForUserSecurity(otherUserId);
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
        when(claims.getIssuedAt()).thenReturn(Date.from(Instant.now().minusSeconds(60)));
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

        verify(revocationService).revokeAllForUserSecurity(targetUserId);
        verify(revocationService, never()).revokeAllForUserSecurity(otherUserId);
        verify(jwt, never()).createAccessToken(any());
        verify(jwt, never()).createRefreshToken(any());
        verify(refreshTokens, never()).save(any());
        verify(refreshTokens).consumeIfUnused(storedToken.getId());
    }

    // ===== Email Verification Tests =====

    @Test
    void newOwnerRegistrationCreatesUnverifiedAccount() {
        RegisterRequest req = new RegisterRequest(
                "John Doe",
                "john@example.com",
                "password123",
                "Test Restaurant"
        );

        when(users.existsByEmail("john@example.com")).thenReturn(false);

        Restaurant restaurant = new Restaurant();
        restaurant.setName("Test Restaurant");
        when(restaurants.save(any(Restaurant.class))).thenReturn(restaurant);

        User owner = new User();
        owner.setName("John Doe");
        owner.setEmail("john@example.com");
        owner.setRole(Role.OWNER);
        owner.setRestaurantId(restaurant.getId());
        when(users.save(any(User.class))).thenReturn(owner);

        AuthResponse response = authService.registerOwner(req, "127.0.0.1");

        assertNull(response.accessToken());
        assertNull(response.refreshToken());
        assertNotNull(response.user());
        assertEquals("john@example.com", response.user().email());
        assertEquals(Role.OWNER, response.user().role());

        // Verify verification token was stored and email sent
        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(users).save(userCaptor.capture());
        User savedUser = userCaptor.getValue();
        assertFalse(savedUser.isEmailVerified());
        assertNotNull(savedUser.getVerificationTokenHash());
        verify(emailService).sendVerificationEmail(eq("john@example.com"), eq("John Doe"), anyString());
    }

    @Test
    void successfulEmailVerification() {
        String rawToken = "valid-verification-token";
        String tokenHash = JwtService.hash(rawToken);
        UUID userId = UUID.randomUUID();

        User user = mock(User.class);
        lenient().when(user.isEmailVerified()).thenReturn(false);
        lenient().when(user.getVerificationTokenHash()).thenReturn(tokenHash);
        lenient().when(user.getVerificationTokenExpiresAt()).thenReturn(Instant.now().plus(Duration.ofHours(1)));

        when(users.findByVerificationTokenHash(tokenHash)).thenReturn(Optional.of(user));

        assertDoesNotThrow(() -> authService.verifyEmail(rawToken));

        verify(user).setEmailVerified(true);
        verify(user, never()).setVerificationTokenHash(null);
        verify(user, never()).setVerificationTokenExpiresAt(null);
    }

    @Test
    void expiredVerificationTokenRejected() {
        String rawToken = "expired-verification-token";
        String tokenHash = JwtService.hash(rawToken);

        User user = mock(User.class);
        lenient().when(user.getVerificationTokenHash()).thenReturn(tokenHash);
        lenient().when(user.getVerificationTokenExpiresAt()).thenReturn(Instant.now().minus(Duration.ofHours(1)));

        when(users.findByVerificationTokenHash(tokenHash)).thenReturn(Optional.of(user));

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.verifyEmail(rawToken)
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Verification token has expired", exception.getMessage());
    }

    @Test
    void invalidVerificationTokenRejected() {
        String rawToken = "invalid-verification-token";
        String tokenHash = JwtService.hash(rawToken);

        when(users.findByVerificationTokenHash(tokenHash)).thenReturn(Optional.empty());

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.verifyEmail(rawToken)
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Invalid or expired verification token", exception.getMessage());
    }

    @Test
    void alreadyVerifiedEmailVerificationIsIdempotent() {
        String rawToken = "already-verified-token";
        String tokenHash = JwtService.hash(rawToken);

        User user = mock(User.class);
        when(user.isEmailVerified()).thenReturn(true);
        when(user.getVerificationTokenHash()).thenReturn(tokenHash);

        when(users.findByVerificationTokenHash(tokenHash)).thenReturn(Optional.of(user));

        assertDoesNotThrow(() -> authService.verifyEmail(rawToken));
        verify(user, never()).setEmailVerified(true);
    }

    @Test
    void consumedVerificationTokenCannotBeReused() {
        String rawToken = "consumed-verification-token";
        String tokenHash = JwtService.hash(rawToken);

        // Second attempt with same token - user lookup by hash returns empty since hash was cleared
        when(users.findByVerificationTokenHash(tokenHash)).thenReturn(Optional.empty());

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.verifyEmail(rawToken)
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Invalid or expired verification token", exception.getMessage());
    }

    @Test
    void resendVerificationInvalidatesPreviousToken() {
        String email = "owner@example.com";

        User user = mock(User.class);
        when(user.getRole()).thenReturn(Role.OWNER);
        when(user.isEmailVerified()).thenReturn(false);
        when(user.getName()).thenReturn("Test User");
        when(user.getEmail()).thenReturn(email);

        when(users.findByEmail(email)).thenReturn(Optional.of(user));

        // First resend
        authService.resendVerificationEmail(email);

        // Verify first token was stored
        verify(user).setVerificationTokenHash(anyString());
        verify(user).setVerificationTokenExpiresAt(any(Instant.class));
        verify(emailService).sendVerificationEmail(eq(email), eq("Test User"), anyString());

        // Second resend should invalidate first token
        reset(user, emailService);
        when(user.getRole()).thenReturn(Role.OWNER);
        when(user.isEmailVerified()).thenReturn(false);
        when(user.getName()).thenReturn("Test User");
        when(user.getEmail()).thenReturn(email);
        when(users.findByEmail(email)).thenReturn(Optional.of(user));

        authService.resendVerificationEmail(email);

        // Verify new token was stored (previous invalidated)
        verify(user).setVerificationTokenHash(anyString());
        verify(user).setVerificationTokenExpiresAt(any(Instant.class));
        verify(emailService).sendVerificationEmail(eq(email), eq("Test User"), anyString());
    }

    @Test
    void resendVerificationRateLimited() {
        String email = "owner@example.com";

        User user = mock(User.class);
        when(user.getRole()).thenReturn(Role.OWNER);
        when(user.isEmailVerified()).thenReturn(false);

        when(users.findByEmail(email)).thenReturn(Optional.of(user));

        // Use up all attempts (3)
        for (int i = 0; i < 3; i++) {
            authService.resendVerificationEmail(email);
        }

        // 4th attempt should be rate limited
        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.resendVerificationEmail(email)
        );

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, exception.getStatus());
        assertEquals("Too many resend attempts. Try again later.", exception.getMessage());
    }

    @Test
void resendVerificationForVerifiedUserDoesNothing() {
    String email = "owner@example.com";

    User user = mock(User.class);
    when(user.getRole()).thenReturn(Role.OWNER);
    when(user.isEmailVerified()).thenReturn(true);

    when(users.findByEmail(email)).thenReturn(Optional.of(user));

    ApiException exception = assertThrows(
            ApiException.class,
            () -> authService.resendVerificationEmail(email)
    );

    assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
    assertEquals("Email is already verified", exception.getMessage());

    verify(emailService, never())
            .sendVerificationEmail(anyString(), anyString(), anyString());
    verify(user, never()).setVerificationTokenHash(anyString());
}

@Test
void resendVerificationForNonOwnerDoesNothing() {
    String email = "manager@example.com";

    User user = mock(User.class);
    when(user.getRole()).thenReturn(Role.MANAGER);
    when(user.isEmailVerified()).thenReturn(false);

    when(users.findByEmail(email)).thenReturn(Optional.of(user));

    assertDoesNotThrow(() -> authService.resendVerificationEmail(email));

    verify(emailService, never())
            .sendVerificationEmail(anyString(), anyString(), anyString());
    verify(user, never()).setVerificationTokenHash(anyString());
}

@Test
void resendVerificationForUnknownEmailDoesNothing() {
    String email = "unknown@example.com";

    when(users.findByEmail(email)).thenReturn(Optional.empty());

    assertDoesNotThrow(() -> authService.resendVerificationEmail(email));

    verify(emailService, never())
            .sendVerificationEmail(anyString(), anyString(), anyString());
}
    @Test
    void verifiedOwnerLoginSuccess() {
        UUID restaurantId = UUID.randomUUID();
        User user = createUser(Role.OWNER, restaurantId, true, true);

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
    }

    @Test
    void managerAuthenticationUnchanged() {
        UUID restaurantId = UUID.randomUUID();
        User user = createUser(Role.MANAGER, restaurantId, true, false);

        Restaurant restaurant = mock(Restaurant.class);
        when(restaurant.getStatus()).thenReturn(RestaurantStatus.ACTIVE);

        when(users.findByEmail(email)).thenReturn(Optional.of(user));
        when(encoder.matches(password, "hashed-password")).thenReturn(true);
        when(restaurants.findById(restaurantId))
                .thenReturn(Optional.of(restaurant));

        // Only stub JWT methods that are actually called for MANAGER (restaurant check runs but no email verification)
        when(jwt.createAccessToken(user)).thenReturn("access-token");
        when(jwt.createRefreshToken(user)).thenReturn("refresh-token");
        when(jwt.getRefreshHours()).thenReturn(4L);

        AuthResponse response = authService.login(
                new LoginRequest(email, password)
        );

        assertEquals("access-token", response.accessToken());
        assertEquals("refresh-token", response.refreshToken());
    }

    @Test
    void superAdminAuthenticationUnchanged() {
        User user = createUser(Role.SUPER_ADMIN, null, true, true);

        when(users.findByEmail(email)).thenReturn(Optional.of(user));
        when(encoder.matches(password, "hashed-password")).thenReturn(true);

        when(jwt.createAccessToken(user)).thenReturn("access-token");
        when(jwt.createRefreshToken(user)).thenReturn("refresh-token");
        when(jwt.getRefreshHours()).thenReturn(4L);

        AuthResponse response = authService.login(
                new LoginRequest(email, password)
        );

        assertEquals("access-token", response.accessToken());
        assertEquals("refresh-token", response.refreshToken());
    }

    // ===== Password Reset Tests =====

    @Test
    void requestPasswordResetForExistingAccountSendsEmail() {
        String email = "owner@example.com";
        String clientIp = "192.168.1.1";

        User user = createUser(Role.OWNER, UUID.randomUUID(), true, true);

        when(users.findByEmail(email)).thenReturn(Optional.of(user));

        assertDoesNotThrow(() -> authService.requestPasswordReset(email, clientIp));

        verify(user).setResetTokenHash(anyString());
        verify(user).setResetTokenExpiresAt(any(Instant.class));
        verify(emailService).sendPasswordResetEmail(eq(email), eq("Test User"), anyString());
    }

    @Test
    void requestPasswordResetForNonExistentAccountReturnsGenericSuccess() {
        String email = "nonexistent@example.com";
        String clientIp = "192.168.1.1";

        when(users.findByEmail(email)).thenReturn(Optional.empty());

        assertDoesNotThrow(() -> authService.requestPasswordReset(email, clientIp));

        // Should not call email service or save any token
        verify(emailService, never()).sendPasswordResetEmail(anyString(), anyString(), anyString());
    }

    @Test
    void requestPasswordResetGenericResponseDoesNotRevealAccountExistence() {
        // Both existing and non-existing emails should complete without throwing
        User existingUser = createUser(Role.OWNER, UUID.randomUUID(), true, true);
        when(users.findByEmail("existing@example.com")).thenReturn(Optional.of(existingUser));
        when(users.findByEmail("nonexistent@example.com")).thenReturn(Optional.empty());

        assertDoesNotThrow(() -> authService.requestPasswordReset("existing@example.com", "1.1.1.1"));
        assertDoesNotThrow(() -> authService.requestPasswordReset("nonexistent@example.com", "1.1.1.1"));
    }

    @Test
    void successfulPasswordReset() {
        String rawToken = "valid-reset-token";
        String tokenHash = JwtService.hash(rawToken);
        UUID userId = UUID.randomUUID();
        String newPassword = "newSecurePassword123";

        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);
        when(user.getResetTokenHash()).thenReturn(tokenHash);
        when(user.getResetTokenExpiresAt()).thenReturn(Instant.now().plus(Duration.ofMinutes(10)));

        when(users.findByResetTokenHash(tokenHash)).thenReturn(Optional.of(user));
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(users.consumeResetToken(eq(tokenHash), any(Instant.class))).thenReturn(1);

        assertDoesNotThrow(() -> authService.resetPassword(rawToken, newPassword));

        verify(user).setPasswordHash(encoder.encode(newPassword));
        verify(users).consumeResetToken(eq(tokenHash), any(Instant.class));
        verify(revocationService).revokeAllForUser(userId);
    }

    @Test
    void expiredResetTokenRejected() {
        String rawToken = "expired-reset-token";
        String tokenHash = JwtService.hash(rawToken);

        User user = mock(User.class);
        when(user.getResetTokenHash()).thenReturn(tokenHash);
        when(user.getResetTokenExpiresAt()).thenReturn(Instant.now().minus(Duration.ofMinutes(1)));

        when(users.findByResetTokenHash(tokenHash)).thenReturn(Optional.of(user));

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.resetPassword(rawToken, "newPassword123")
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Reset token has expired", exception.getMessage());
    }

    @Test
    void invalidResetTokenRejected() {
        String rawToken = "invalid-reset-token";
        String tokenHash = JwtService.hash(rawToken);

        when(users.findByResetTokenHash(tokenHash)).thenReturn(Optional.empty());

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.resetPassword(rawToken, "newPassword123")
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Invalid or expired reset token", exception.getMessage());
    }

    @Test
    void consumedResetTokenCannotBeReused() {
        String rawToken = "consumed-reset-token";
        String tokenHash = JwtService.hash(rawToken);

        // Second attempt with same token - user lookup by hash returns empty since hash was cleared
        when(users.findByResetTokenHash(tokenHash)).thenReturn(Optional.empty());

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.resetPassword(rawToken, "newPassword123")
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Invalid or expired reset token", exception.getMessage());
    }

    @Test
    void requestPasswordResetInvalidatesPreviousToken() {
        String email = "owner@example.com";
        String clientIp = "192.168.1.1";

        User user = mock(User.class);
        when(user.getRole()).thenReturn(Role.OWNER);
        when(user.isEmailVerified()).thenReturn(true);
        when(user.getName()).thenReturn("Test User");
        when(user.getEmail()).thenReturn(email);

        when(users.findByEmail(email)).thenReturn(Optional.of(user));

        // First request
        authService.requestPasswordReset(email, clientIp);

        // Verify first token was stored
        verify(user).setResetTokenHash(anyString());
        verify(user).setResetTokenExpiresAt(any(Instant.class));
        verify(emailService).sendPasswordResetEmail(eq(email), eq("Test User"), anyString());

        // Second request should invalidate first token
        reset(user, emailService);
        when(user.getRole()).thenReturn(Role.OWNER);
        when(user.isEmailVerified()).thenReturn(true);
        when(user.getName()).thenReturn("Test User");
        when(user.getEmail()).thenReturn(email);
        when(users.findByEmail(email)).thenReturn(Optional.of(user));

        authService.requestPasswordReset(email, clientIp);

        // Verify new token was stored (previous invalidated)
        verify(user).setResetTokenHash(anyString());
        verify(user).setResetTokenExpiresAt(any(Instant.class));
        verify(emailService).sendPasswordResetEmail(eq(email), eq("Test User"), anyString());
    }

    @Test
    void passwordPolicyEnforcedOnReset() {
        String rawToken = "valid-reset-token";
        String tokenHash = JwtService.hash(rawToken);
        UUID userId = UUID.randomUUID();

        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);
        when(user.getResetTokenHash()).thenReturn(tokenHash);
        when(user.getResetTokenExpiresAt()).thenReturn(Instant.now().plus(Duration.ofMinutes(10)));

        when(users.findByResetTokenHash(tokenHash)).thenReturn(Optional.of(user));
        when(users.consumeResetToken(eq(tokenHash), any(Instant.class))).thenReturn(1);

        // Empty password should be rejected
        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.resetPassword(rawToken, "")
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Password is required", exception.getMessage());

        verify(user, never()).setPasswordHash(anyString());
    }

    @Test
    void passwordTooShortRejectedOnReset() {
        String rawToken = "valid-reset-token";
        String tokenHash = JwtService.hash(rawToken);
        UUID userId = UUID.randomUUID();

        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);
        when(user.getResetTokenHash()).thenReturn(tokenHash);
        when(user.getResetTokenExpiresAt()).thenReturn(Instant.now().plus(Duration.ofMinutes(10)));

        when(users.findByResetTokenHash(tokenHash)).thenReturn(Optional.of(user));
        when(users.consumeResetToken(eq(tokenHash), any(Instant.class))).thenReturn(1);

        // 7 characters - too short (min 8)
        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.resetPassword(rawToken, "short1!")
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Password must be 8-72 characters", exception.getMessage());

        verify(user, never()).setPasswordHash(anyString());
    }

    @Test
    void passwordTooLongRejectedOnReset() {
        String rawToken = "valid-reset-token";
        String tokenHash = JwtService.hash(rawToken);
        UUID userId = UUID.randomUUID();

        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);
        when(user.getResetTokenHash()).thenReturn(tokenHash);
        when(user.getResetTokenExpiresAt()).thenReturn(Instant.now().plus(Duration.ofMinutes(10)));

        when(users.findByResetTokenHash(tokenHash)).thenReturn(Optional.of(user));
        when(users.consumeResetToken(eq(tokenHash), any(Instant.class))).thenReturn(1);

        // 73 characters - too long (max 72)
        String tooLong = "A".repeat(73);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.resetPassword(rawToken, tooLong)
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Password must be 8-72 characters", exception.getMessage());

        verify(user, never()).setPasswordHash(anyString());
    }

    @Test
    void passwordWithNonPrintableAsciiRejectedOnReset() {
        String rawToken = "valid-reset-token";
        String tokenHash = JwtService.hash(rawToken);
        UUID userId = UUID.randomUUID();

        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);
        when(user.getResetTokenHash()).thenReturn(tokenHash);
        when(user.getResetTokenExpiresAt()).thenReturn(Instant.now().plus(Duration.ofMinutes(10)));

        when(users.findByResetTokenHash(tokenHash)).thenReturn(Optional.of(user));
        when(users.consumeResetToken(eq(tokenHash), any(Instant.class))).thenReturn(1);

        // Contains non-printable ASCII (control character)
        String withControlChar = "validPass" + (char) 0x07 + "123";

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.resetPassword(rawToken, withControlChar)
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Password must contain printable ASCII characters only", exception.getMessage());

        verify(user, never()).setPasswordHash(anyString());
    }

    @Test
    void passwordWithUnicodeRejectedOnReset() {
        String rawToken = "valid-reset-token";
        String tokenHash = JwtService.hash(rawToken);
        UUID userId = UUID.randomUUID();

        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);
        when(user.getResetTokenHash()).thenReturn(tokenHash);
        when(user.getResetTokenExpiresAt()).thenReturn(Instant.now().plus(Duration.ofMinutes(10)));

        when(users.findByResetTokenHash(tokenHash)).thenReturn(Optional.of(user));
        when(users.consumeResetToken(eq(tokenHash), any(Instant.class))).thenReturn(1);

        // Contains Unicode (non-ASCII)
        String withUnicode = "validPassé123";

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.resetPassword(rawToken, withUnicode)
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Password must contain printable ASCII characters only", exception.getMessage());

        verify(user, never()).setPasswordHash(anyString());
    }

    @Test
    void validPasswordsAcceptedOnReset() {
        String tokenHash = JwtService.hash("valid-reset-token");
        UUID userId = UUID.randomUUID();

        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);
        when(user.getResetTokenHash()).thenReturn(tokenHash);
        when(user.getResetTokenExpiresAt()).thenReturn(Instant.now().plus(Duration.ofMinutes(10)));

        when(users.findByResetTokenHash(tokenHash)).thenReturn(Optional.of(user));
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(users.consumeResetToken(eq(tokenHash), any(Instant.class))).thenReturn(1);

        // Exactly 8 chars - minimum valid
        assertDoesNotThrow(() -> authService.resetPassword("valid-reset-token", "Pass1234"));

        // Exactly 72 chars - maximum valid
        String maxLength = "A".repeat(72);
        reset(user);
        when(user.getId()).thenReturn(userId);
        when(user.getResetTokenHash()).thenReturn(tokenHash);
        when(user.getResetTokenExpiresAt()).thenReturn(Instant.now().plus(Duration.ofMinutes(10)));
        when(users.findByResetTokenHash(tokenHash)).thenReturn(Optional.of(user));
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(users.consumeResetToken(eq(tokenHash), any(Instant.class))).thenReturn(1);
        assertDoesNotThrow(() -> authService.resetPassword("valid-reset-token", maxLength));

        // Printable ASCII only - valid
        reset(user);
        when(user.getId()).thenReturn(userId);
        when(user.getResetTokenHash()).thenReturn(tokenHash);
        when(user.getResetTokenExpiresAt()).thenReturn(Instant.now().plus(Duration.ofMinutes(10)));
        when(users.findByResetTokenHash(tokenHash)).thenReturn(Optional.of(user));
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(users.consumeResetToken(eq(tokenHash), any(Instant.class))).thenReturn(1);
        assertDoesNotThrow(() -> authService.resetPassword("valid-reset-token", "Valid!@#$%^&*()_+-=[]{}|;:,.<>?"));
    }

    @Test
    void resetPasswordRevokesAllRefreshTokens() {
        String rawToken = "valid-reset-token";
        String tokenHash = JwtService.hash(rawToken);
        UUID userId = UUID.randomUUID();

        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);
        when(user.getResetTokenHash()).thenReturn(tokenHash);
        when(user.getResetTokenExpiresAt()).thenReturn(Instant.now().plus(Duration.ofMinutes(10)));

        when(users.findByResetTokenHash(tokenHash)).thenReturn(Optional.of(user));
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(users.consumeResetToken(eq(tokenHash), any(Instant.class))).thenReturn(1);

        authService.resetPassword(rawToken, "newSecurePassword123");

        verify(revocationService).revokeAllForUser(userId);
    }

    @Test
    void loginAfterPasswordResetWorksWithNewPassword() {
        String email = "owner@example.com";
        String newPassword = "newSecurePassword123";
        UUID restaurantId = UUID.randomUUID();

        User user = createUser(Role.OWNER, restaurantId, true, true);

        Restaurant restaurant = mock(Restaurant.class);
        when(restaurant.getStatus()).thenReturn(RestaurantStatus.ACTIVE);

        when(users.findByEmail(email)).thenReturn(Optional.of(user));
        when(encoder.matches(newPassword, "hashed-password")).thenReturn(true);
        when(restaurants.findById(restaurantId))
                .thenReturn(Optional.of(restaurant));

        mockTokenGeneration(user);

        AuthResponse response = authService.login(
                new LoginRequest(email, newPassword)
        );

        assertEquals("access-token", response.accessToken());
        assertEquals("refresh-token", response.refreshToken());
    }

    @Test
    void requestPasswordResetRateLimitedByIp() {
        String clientIp = "192.168.1.100";

        // Use different emails to avoid hitting email rate limit (3 per hour)
        // Use up all IP attempts (5)
        for (int i = 0; i < 5; i++) {
            String email = "user" + i + "@example.com";
            when(users.findByEmail(email)).thenReturn(Optional.empty());
            assertDoesNotThrow(() -> authService.requestPasswordReset(email, clientIp));
        }

        // 6th attempt from same IP should be rate limited
        String email = "user5@example.com";
        when(users.findByEmail(email)).thenReturn(Optional.empty());
        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.requestPasswordReset(email, clientIp)
        );

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, exception.getStatus());
        assertEquals("Too many requests. Try again later.", exception.getMessage());
    }

    @Test
    void requestPasswordResetRateLimitedByEmail() {
        String email = "owner@example.com";
        String clientIp = "192.168.1.1";

        User user = createUser(Role.OWNER, UUID.randomUUID(), true, true);

        when(users.findByEmail(email)).thenReturn(Optional.of(user));

        // Use up all attempts (3)
        for (int i = 0; i < 3; i++) {
            assertDoesNotThrow(() -> authService.requestPasswordReset(email, clientIp));
        }

        // 4th attempt for same email should be rate limited
        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.requestPasswordReset(email, clientIp)
        );

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, exception.getStatus());
        assertEquals("Too many requests. Try again later.", exception.getMessage());
    }

    @Test
    void concurrentResetRequestsInvalidatePreviousToken() {
        String email = "owner@example.com";
        String clientIp = "192.168.1.1";

        User user = mock(User.class);
        when(user.getRole()).thenReturn(Role.OWNER);
        when(user.isEmailVerified()).thenReturn(true);
        when(user.getName()).thenReturn("Test User");
        when(user.getEmail()).thenReturn(email);

        when(users.findByEmail(email)).thenReturn(Optional.of(user));

        // First request
        authService.requestPasswordReset(email, clientIp);

        // Second request (simulating concurrent) - should invalidate first token
        authService.requestPasswordReset(email, clientIp);

        // Both requests should have stored tokens (second invalidates first)
        verify(user, times(2)).setResetTokenHash(anyString());
        verify(user, times(2)).setResetTokenExpiresAt(any(Instant.class));
    }
}