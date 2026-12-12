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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class AuthServiceRegistrationRateLimitTest {

    @Test
    void registrationIsLimitedAfterFiveAttemptsFromSameIp() {

        UserRepository users = mock(UserRepository.class);

        when(users.existsByEmail(anyString()))
                .thenReturn(true);

        AuthService authService = new AuthService(
                users,
                mock(RestaurantRepository.class),
                mock(RefreshTokenRepository.class),
                mock(PasswordEncoder.class),
                mock(JwtService.class),
                new SlidingWindowRateLimiter(),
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

        String clientIp = "192.168.1.100";

        // Five attempts with different email addresses should reach
        // the existing-email check and return 409.
        for (int i = 1; i <= 5; i++) {

            RegisterRequest request = new RegisterRequest(
                    "Test Owner",
                    "owner" + i + "@example.com",
                    "password123",
                    "Test Restaurant"
            );

            ApiException exception = assertThrows(
                    ApiException.class,
                    () -> authService.registerOwner(request, clientIp)
            );

            assertEquals(
                    HttpStatus.CONFLICT,
                    exception.getStatus()
            );
        }

        // The sixth attempt from the same IP should return 429.
        RegisterRequest sixthRequest = new RegisterRequest(
                "Another Owner",
                "owner6@example.com",
                "password123",
                "Another Restaurant"
        );

        ApiException lockedException = assertThrows(
                ApiException.class,
                () -> authService.registerOwner(sixthRequest, clientIp)
        );

        assertEquals(
                HttpStatus.TOO_MANY_REQUESTS,
                lockedException.getStatus()
        );

        // The sixth attempt must not reach the database.
        verify(users, times(5)).existsByEmail(anyString());
    }
}