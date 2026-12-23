package com.spiceroute.feedback.auth;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Optional;

import org.springframework.http.HttpStatus;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.common.SlidingWindowRateLimiter;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.email.EmailService;
import com.spiceroute.feedback.security.JwtService;

/**
 * Owns owner email-verification token issuance, verification and resend workflows.
 *
 * Constructed by AuthService to preserve its existing Spring wiring and public
 * constructor. Calls run inside the existing AuthService transactional entry points.
 */
final class EmailVerificationService {

    private static final int VERIFICATION_TOKEN_BYTES = 32;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository users;
    private final SlidingWindowRateLimiter limiter;
    private final EmailService emailService;
    private final long verificationTokenExpiryHours;
    private final int resendMaxAttempts;
    private final Duration resendWindow;

    EmailVerificationService(
            UserRepository users,
            SlidingWindowRateLimiter limiter,
            EmailService emailService,
            long verificationTokenExpiryHours,
            int resendMaxAttempts,
            long resendWindowHours
    ) {
        this.users = users;
        this.limiter = limiter;
        this.emailService = emailService;
        this.verificationTokenExpiryHours = verificationTokenExpiryHours;
        this.resendMaxAttempts = resendMaxAttempts;
        this.resendWindow = Duration.ofHours(resendWindowHours);
    }

    String createAndStoreVerificationToken(User user) {
        String rawToken = generateVerificationToken();
        storeVerificationToken(user, rawToken);
        return rawToken;
    }

    void sendVerificationEmail(User user, String rawToken) {
        // Do not report registration/resend as successful when delivery fails.
        // The enclosing transaction rolls back, preserving the previous token
        // on resend and preventing an unusable account from being created.
        emailService.sendVerificationEmail(user.getEmail(), user.getName(), rawToken);
    }

    void verifyEmail(String token) {
        String tokenHash = JwtService.hash(token);

        User user = users.findByVerificationTokenHash(tokenHash)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "Invalid or expired verification token"
                ));

        // Email providers may pre-open verification links, and users may
        // revisit them. Repeating verification with the same valid token is safe.
        if (user.isEmailVerified()) {
            return;
        }

        if (user.getVerificationTokenExpiresAt() == null
                || user.getVerificationTokenExpiresAt().isBefore(Instant.now())) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "Verification token has expired"
            );
        }

        // Retain the token hash until expiry so repeat verification remains idempotent.
        user.setEmailVerified(true);
    }

    void resendVerificationEmail(String email) {
        String normalizedEmail = email.trim().toLowerCase();

        String rateLimitKey = "resend-verification:" + normalizedEmail;

        if (!limiter.tryAcquire(rateLimitKey, resendMaxAttempts, resendWindow)) {
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Too many resend attempts. Try again later."
            );
        }

        Optional<User> userOptional = users.findByEmail(normalizedEmail);

        if (userOptional.isEmpty()) {
            return;
        }

        User user = userOptional.get();

        if (user.getRole() != Role.OWNER) {
            return;
        }

        if (user.isEmailVerified()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "Email is already verified"
            );
        }

        String rawToken = createAndStoreVerificationToken(user);
        sendVerificationEmail(user, rawToken);
    }

    private String generateVerificationToken() {
        byte[] bytes = new byte[VERIFICATION_TOKEN_BYTES];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private void storeVerificationToken(User user, String rawToken) {
        String tokenHash = JwtService.hash(rawToken);
        Instant expiresAt = Instant.now().plus(verificationTokenExpiryHours, ChronoUnit.HOURS);

        user.setVerificationTokenHash(tokenHash);
        user.setVerificationTokenExpiresAt(expiresAt);
    }
}
