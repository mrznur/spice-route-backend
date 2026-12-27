package com.spiceroute.feedback.auth;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.common.SlidingWindowRateLimiter;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.email.EmailService;
import com.spiceroute.feedback.security.JwtService;

/**
 * Owns password-reset request and token-consumption workflows.
 *
 * Constructed by AuthService so the existing Spring wiring and public
 * AuthService constructor remain unchanged. Calls are made inside the
 * AuthService transactional entry points.
 */
final class PasswordResetService {

    private static final int RESET_TOKEN_BYTES = 32;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final SlidingWindowRateLimiter limiter;
    private final RefreshTokenRevocationService revocationService;
    private final EmailService emailService;
    private final int requestIpMaxAttempts;
    private final Duration requestIpWindow;
    private final long resetTokenExpiryMinutes;
    private final int resetMaxAttempts;
    private final Duration resetWindow;

    PasswordResetService(
            UserRepository users,
            PasswordEncoder encoder,
            SlidingWindowRateLimiter limiter,
            RefreshTokenRevocationService revocationService,
            EmailService emailService,
            int requestIpMaxAttempts,
            Duration requestIpWindow,
            long resetTokenExpiryMinutes,
            int resetMaxAttempts,
            long resetWindowHours
    ) {
        this.users = users;
        this.encoder = encoder;
        this.limiter = limiter;
        this.revocationService = revocationService;
        this.emailService = emailService;
        this.requestIpMaxAttempts = requestIpMaxAttempts;
        this.requestIpWindow = requestIpWindow;
        this.resetTokenExpiryMinutes = resetTokenExpiryMinutes;
        this.resetMaxAttempts = resetMaxAttempts;
        this.resetWindow = Duration.ofHours(resetWindowHours);
    }

    public void requestPasswordReset(String email, String clientIp) {
        String normalizedEmail = email.trim().toLowerCase();

        // Rate limit by IP
        String ip = clientIp == null || clientIp.isBlank()
                ? "unknown"
                : clientIp;
        String ipRateLimitKey = "password-reset-ip:" + ip;
        if (!limiter.tryAcquire(ipRateLimitKey, requestIpMaxAttempts, requestIpWindow)) {
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Too many requests. Try again later."
            );
        }

        // Rate limit by email (always apply, even for non-existent emails)
        String emailRateLimitKey = "password-reset-email:" + normalizedEmail;
        if (!limiter.tryAcquire(emailRateLimitKey, resetMaxAttempts, resetWindow)) {
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Too many requests. Try again later."
            );
        }

        // Find user (but don't reveal if exists)
        Optional<User> userOpt = users.findByEmail(normalizedEmail);

        if (userOpt.isPresent()) {
            User user = userOpt.get();
            // Invalidate previous token by generating a new one
            String rawToken = generateResetToken();
            storeResetToken(user, rawToken);
            sendPasswordResetEmail(user, rawToken);
        }
        // Always return success (generic response)
    }

    public void resetPassword(String token, String newPassword) {
        String tokenHash = JwtService.hash(token);
        Instant now = Instant.now();

        // First, validate token exists and isn't expired (for proper error messages)
        User user = users.findByResetTokenHash(tokenHash)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "Invalid or expired reset token"
                ));

        UUID userId = user.getId();

        if (user.getResetTokenExpiresAt() == null
                || user.getResetTokenExpiresAt().isBefore(now)) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "Reset token has expired"
            );
        }

        // Validate password policy (same as registration: 8-72 chars, printable ASCII)
        if (newPassword == null || newPassword.isBlank()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "Password is required"
            );
        }
        if (newPassword.length() < 8 || newPassword.length() > 72) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "Password must be 8-72 characters"
            );
        }
        if (!newPassword.matches("^[\\x20-\\x7E]+$")) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "Password must contain printable ASCII characters only"
            );
        }

        // Atomically consume the token - only succeeds if token matches, not expired, and not already consumed
        int consumed = users.consumeResetToken(tokenHash, now);

        if (consumed == 0) {
            // Race condition: token was consumed by another request between validation and now
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid or expired reset token"
            );
        }

        // Token consumed successfully. The persistence context was cleared by consumeResetToken().
        // Reload the user to get a managed entity, then update the password.
        user = users.findById(userId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "User not found after token consumption"
                ));

        user.setPasswordHash(encoder.encode(newPassword));
        user.setMustChangePassword(false);

        // Revoke all refresh tokens for this user
        revocationService.revokeAllForUser(userId);

        // Do NOT log the user in - they must sign in with new password
    }

    private void sendPasswordResetEmail(User user, String rawToken) {
        try {
            emailService.sendPasswordResetEmail(user.getEmail(), user.getName(), rawToken);
        } catch (EmailService.EmailSendException ex) {
            // Log but don't fail - user can request again
            // The token is already stored, so they can retry
        }
    }

    private String generateResetToken() {
        byte[] bytes = new byte[RESET_TOKEN_BYTES];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private void storeResetToken(User user, String rawToken) {
        String tokenHash = JwtService.hash(rawToken);
        Instant expiresAt = Instant.now().plus(resetTokenExpiryMinutes, ChronoUnit.MINUTES);

        user.setResetTokenHash(tokenHash);
        user.setResetTokenExpiresAt(expiresAt);
    }
}
