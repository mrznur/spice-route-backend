package com.spiceroute.feedback.auth;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.RefreshToken;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.email.EmailService;
import com.spiceroute.feedback.repository.RefreshTokenRepository;
import com.spiceroute.feedback.repository.RestaurantRepository;
import com.spiceroute.feedback.repository.UserRepository;
import com.spiceroute.feedback.security.AuthPrincipal;
import com.spiceroute.feedback.security.CurrentUser;
import com.spiceroute.feedback.security.JwtService;
import com.spiceroute.feedback.subscription.SubscriptionService;
import com.spiceroute.feedback.common.SlidingWindowRateLimiter;

import io.jsonwebtoken.Claims;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuthSessionTest {

    private UserRepository users;
    private RestaurantRepository restaurants;
    private RefreshTokenRepository refreshTokens;
    private PasswordEncoder encoder;
    private JwtService jwt;
    private SubscriptionService subscriptionService;
    private EmailService emailService;
    private AuthService authService;

    private final UUID userId = UUID.randomUUID();
    private final UUID restaurantId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        restaurants = mock(RestaurantRepository.class);
        refreshTokens = mock(RefreshTokenRepository.class);
        encoder = mock(PasswordEncoder.class);
        jwt = mock(JwtService.class);
        subscriptionService = mock(SubscriptionService.class);
        emailService = mock(EmailService.class);

        authService = new AuthService(
                users,
                restaurants,
                refreshTokens,
                encoder,
                jwt,
                new SlidingWindowRateLimiter(),
                mock(RefreshTokenRevocationService.class),
                subscriptionService,
                emailService,
                24L,
                3,
                1L,
                30L,
                3,
                1L
        );

        AuthPrincipal principal = new AuthPrincipal(
                userId,
                "owner@example.com",
                Role.OWNER,
                restaurantId
        );

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        principal,
                        null,
                        List.of()
                )
        );
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void getActiveSessionsReturnsOnlyRepositoryActiveSessions() {
        String rawToken = "current-refresh-token";
        Instant now = Instant.now();

        UUID currentId = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();

        RefreshToken current = activeToken(
                currentId,
                userId,
                JwtService.hash(rawToken),
                now.minusSeconds(60),
                now.plusSeconds(86400)
        );

        RefreshToken other = activeToken(
                otherId,
                userId,
                "another-token-hash",
                now.minusSeconds(120),
                now.plusSeconds(86400)
        );

        mockValidRefreshToken(rawToken, current);

        when(refreshTokens.findActiveSessionsByUserId(eq(userId), any(Instant.class)))
                .thenReturn(List.of(current, other));

        List<AuthService.SessionInfo> sessions =
                authService.getActiveSessions(rawToken);

        assertEquals(2, sessions.size());
        assertEquals(currentId, sessions.get(0).id());
        assertTrue(sessions.get(0).current());
        assertEquals(otherId, sessions.get(1).id());
        assertFalse(sessions.get(1).current());

        verify(refreshTokens).findActiveSessionsByUserId(
                eq(userId),
                any(Instant.class)
        );
    }

    @Test
    void revokeOtherSessionsKeepsCurrentTokenAndReturnsRevokedCount() {
        String rawToken = "current-refresh-token";
        Instant now = Instant.now();

        RefreshToken current = activeToken(
                UUID.randomUUID(),
                userId,
                JwtService.hash(rawToken),
                now.minusSeconds(60),
                now.plusSeconds(86400)
        );

        mockValidRefreshToken(rawToken, current);

        when(refreshTokens.revokeOtherSessions(
                eq(userId),
                eq(JwtService.hash(rawToken)),
                any(Instant.class)
        )).thenReturn(2);

        int revoked = authService.revokeOtherSessions(rawToken);

        assertEquals(2, revoked);

        verify(refreshTokens).revokeOtherSessions(
                eq(userId),
                eq(JwtService.hash(rawToken)),
                any(Instant.class)
        );
    }

    @Test
    void getActiveSessionsRejectsMissingRefreshToken() {
        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.getActiveSessions(null)
        );

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatus());
        verifyNoInteractions(jwt, refreshTokens);
    }

    @Test
    void revokeOtherSessionsRejectsMissingRefreshToken() {
        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.revokeOtherSessions(" ")
        );

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatus());
        verifyNoInteractions(jwt, refreshTokens);
    }

    @Test
    void getActiveSessionsRejectsRefreshTokenNotOwnedByCurrentUser() {
        String rawToken = "another-users-token";
        Instant now = Instant.now();

        RefreshToken token = activeToken(
                UUID.randomUUID(),
                UUID.randomUUID(),
                JwtService.hash(rawToken),
                now.minusSeconds(60),
                now.plusSeconds(86400)
        );

        mockValidRefreshToken(rawToken, token);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.getActiveSessions(rawToken)
        );

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatus());

        verify(refreshTokens, never())
                .findActiveSessionsByUserId(any(), any());
    }

    @Test
    void getActiveSessionsRejectsAlreadyUsedRefreshToken() {
        String rawToken = "used-refresh-token";
        Instant now = Instant.now();

        RefreshToken token = activeToken(
                UUID.randomUUID(),
                userId,
                JwtService.hash(rawToken),
                now.minusSeconds(60),
                now.plusSeconds(86400)
        );

        when(token.isUsed()).thenReturn(true);
        mockValidRefreshToken(rawToken, token);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.getActiveSessions(rawToken)
        );

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatus());

        verify(refreshTokens, never())
                .findActiveSessionsByUserId(any(), any());
    }

    private void mockValidRefreshToken(
            String rawToken,
            RefreshToken storedToken
    ) {
        Claims claims = mock(Claims.class);

        when(jwt.parse(rawToken)).thenReturn(claims);
        when(claims.get("typ", String.class)).thenReturn("refresh");

        when(refreshTokens.findByTokenHash(JwtService.hash(rawToken)))
                .thenReturn(Optional.of(storedToken));
    }

    private RefreshToken activeToken(
            UUID id,
            UUID tokenUserId,
            String tokenHash,
            Instant createdAt,
            Instant expiresAt
    ) {
        RefreshToken token = mock(RefreshToken.class);

        when(token.getId()).thenReturn(id);
        when(token.getUserId()).thenReturn(tokenUserId);
        when(token.getTokenHash()).thenReturn(tokenHash);
        when(token.getCreatedAt()).thenReturn(createdAt);
        when(token.getExpiresAt()).thenReturn(expiresAt);
        when(token.isUsed()).thenReturn(false);

        return token;
    }
}
