package com.spiceroute.feedback.auth;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.common.SlidingWindowRateLimiter;
import com.spiceroute.feedback.email.EmailService;
import com.spiceroute.feedback.repository.RefreshTokenRepository;
import com.spiceroute.feedback.repository.RestaurantRepository;
import com.spiceroute.feedback.repository.UserRepository;
import com.spiceroute.feedback.security.JwtService;
import com.spiceroute.feedback.subscription.SubscriptionService;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class AuthServiceLoginRateLimitTest {

    @Test
    void unknownEmailIsLockedAfterTenFailedAttempts() {
        UserRepository users = mock(UserRepository.class);

        when(users.findByEmail("unknown@example.com"))
                .thenReturn(Optional.empty());

        SlidingWindowRateLimiter limiter =
                new SlidingWindowRateLimiter();

        AuthService authService = new AuthService(
                users,
                mock(RestaurantRepository.class),
                mock(RefreshTokenRepository.class),
                mock(PasswordEncoder.class),
                mock(JwtService.class),
                limiter,
                mock(RefreshTokenRevocationService.class),
                mock(SubscriptionService.class),
                mock(EmailService.class),
                24L,   // verificationTokenExpiryHours
                3,     // resendMaxAttempts
                1L,    // resendWindowHours
                30L,   // resetTokenExpiryMinutes
                3,     // resetMaxAttempts
                1L     // resetWindowHours
        );

        LoginRequest request = new LoginRequest(
                "unknown@example.com",
                "wrong-password"
        );

        for (int i = 0; i < 10; i++) {
            ApiException exception = assertThrows(
                    ApiException.class,
                    () -> authService.login(request)
            );

            assertEquals(
                    HttpStatus.UNAUTHORIZED,
                    exception.getStatus()
            );
        }

        ApiException lockedException = assertThrows(
                ApiException.class,
                () -> authService.login(request)
        );

        assertEquals(
                HttpStatus.TOO_MANY_REQUESTS,
                lockedException.getStatus()
        );

        verify(users, times(10))
                .findByEmail("unknown@example.com");
    }
}