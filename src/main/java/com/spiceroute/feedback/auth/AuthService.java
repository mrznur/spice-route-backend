package com.spiceroute.feedback.auth;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.common.SlidingWindowRateLimiter;
import com.spiceroute.feedback.domain.RefreshToken;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.email.EmailService;
import com.spiceroute.feedback.repository.RefreshTokenRepository;
import com.spiceroute.feedback.repository.RestaurantRepository;
import com.spiceroute.feedback.repository.UserRepository;
import com.spiceroute.feedback.security.JwtService;
import com.spiceroute.feedback.security.CurrentUser;
import com.spiceroute.feedback.subscription.SubscriptionService;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;

@Service
public class AuthService {

    private static final int REGISTRATION_MAX_ATTEMPTS = 5;
    private static final Duration REGISTRATION_WINDOW = Duration.ofHours(1);

    private static final int VERIFICATION_TOKEN_BYTES = 32;
    private static final int RESET_TOKEN_BYTES = 32;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository users;
    private final RestaurantRepository restaurants;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final SlidingWindowRateLimiter limiter;
    private final RefreshTokenRevocationService revocationService;
    private final SubscriptionService subscriptionService;
    private final EmailService emailService;

    private final long verificationTokenExpiryHours;
    private final int resendMaxAttempts;
    private final Duration resendWindow;
    private final long resetTokenExpiryMinutes;
    private final int resetMaxAttempts;
    private final Duration resetWindow;

    public AuthService(
            UserRepository users,
            RestaurantRepository restaurants,
            RefreshTokenRepository refreshTokens,
            PasswordEncoder encoder,
            JwtService jwt,
            SlidingWindowRateLimiter limiter,
            RefreshTokenRevocationService revocationService,
            SubscriptionService subscriptionService,
            EmailService emailService,
            @org.springframework.beans.factory.annotation.Value("${app.email.verification-token-expiry-hours:24}") long verificationTokenExpiryHours,
            @org.springframework.beans.factory.annotation.Value("${app.email.resend-rate-limit-attempts:3}") int resendMaxAttempts,
            @org.springframework.beans.factory.annotation.Value("${app.email.resend-rate-limit-window-hours:1}") long resendWindowHours,
            @org.springframework.beans.factory.annotation.Value("${app.email.reset-token-expiry-minutes:30}") long resetTokenExpiryMinutes,
            @org.springframework.beans.factory.annotation.Value("${app.email.reset-rate-limit-attempts:3}") int resetMaxAttempts,
            @org.springframework.beans.factory.annotation.Value("${app.email.reset-rate-limit-window-hours:1}") long resetWindowHours
    ) {
        this.users = users;
        this.restaurants = restaurants;
        this.refreshTokens = refreshTokens;
        this.encoder = encoder;
        this.jwt = jwt;
        this.limiter = limiter;
        this.revocationService = revocationService;
        this.subscriptionService = subscriptionService;
        this.emailService = emailService;
        this.verificationTokenExpiryHours = verificationTokenExpiryHours;
        this.resendMaxAttempts = resendMaxAttempts;
        this.resendWindow = Duration.ofHours(resendWindowHours);
        this.resetTokenExpiryMinutes = resetTokenExpiryMinutes;
        this.resetMaxAttempts = resetMaxAttempts;
        this.resetWindow = Duration.ofHours(resetWindowHours);
    }

    @Transactional
    public AuthResponse registerOwner(RegisterRequest req, String clientIp) {

        String ip = clientIp == null || clientIp.isBlank()
                ? "unknown"
                : clientIp;

        String rateLimitKey = "register-owner:" + ip;

        if (!limiter.tryAcquire(
                rateLimitKey,
                REGISTRATION_MAX_ATTEMPTS,
                REGISTRATION_WINDOW
        )) {
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Too many registration attempts. Try again later."
            );
        }

        String email = req.email().trim().toLowerCase();

        if (users.existsByEmail(email)) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Email already registered"
            );
        }

        Restaurant restaurant = new Restaurant();
        restaurant.setName(req.restaurantName().trim());
        restaurant.setSlug(uniqueSlug(req.restaurantName()));
        restaurant = restaurants.save(restaurant);
        subscriptionService.createStarterSubscription(restaurant.getId());

        User owner = new User();
        owner.setName(req.name().trim());
        owner.setEmail(email);
        owner.setPasswordHash(encoder.encode(req.password()));
        owner.setRole(Role.OWNER);
        owner.setRestaurantId(restaurant.getId());
        owner.setEmailVerified(false);

        // Generate and store verification token before first save
        String rawToken = generateVerificationToken();
        storeVerificationToken(owner, rawToken);

        owner = users.save(owner);

        restaurant.setOwnerId(owner.getId());
        sendVerificationEmail(owner, rawToken);

        // Return user info without tokens (account not verified yet)
        return new AuthResponse(
                null,
                null,
                new AuthResponse.UserInfo(
                        owner.getId(),
                        owner.getName(),
                        owner.getEmail(),
                        owner.getRole(),
                        owner.getRestaurantId()
                )
        );
    }

    @Transactional
    public AuthResponse login(LoginRequest req) {
        String email = req.email().trim().toLowerCase();
        String lockKey = "login:" + email;

        if (limiter.isLockedOut(lockKey)) {
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Too many failed login attempts. Try again in 15 minutes."
            );
        }

        User user = users.findByEmail(email)
                .orElseThrow(() -> {
                    limiter.recordFailure(lockKey);
                    return new ApiException(
                            HttpStatus.UNAUTHORIZED,
                            "Invalid email or password"
                    );
                });

        if (!encoder.matches(req.password(), user.getPasswordHash())) {
            limiter.recordFailure(lockKey);
            throw new ApiException(
                    HttpStatus.UNAUTHORIZED,
                    "Invalid email or password"
            );
        }

        limiter.reset(lockKey);
        assertCanSignIn(user);

        return respond(user);
    }

    @Transactional
    public void verifyEmail(String token) {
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

        // Mark as verified while retaining the token hash until expiry.
        // This allows subsequent attempts with the same token to return
        // the explicit "Email is already verified" response.
        user.setEmailVerified(true);
    }

    @Transactional
public void resendVerificationEmail(String email) {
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

    String rawToken = generateVerificationToken();
    storeVerificationToken(user, rawToken);
    sendVerificationEmail(user, rawToken);
}
    @Transactional
    public void requestPasswordReset(String email, String clientIp) {
        String normalizedEmail = email.trim().toLowerCase();

        // Rate limit by IP
        String ip = clientIp == null || clientIp.isBlank()
                ? "unknown"
                : clientIp;
        String ipRateLimitKey = "password-reset-ip:" + ip;
        if (!limiter.tryAcquire(ipRateLimitKey, REGISTRATION_MAX_ATTEMPTS, REGISTRATION_WINDOW)) {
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

    @Transactional
    public void changePassword(String currentPassword, String newPassword) {
        UUID userId = CurrentUser.get().userId();

        User user = users.findById(userId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.UNAUTHORIZED,
                        "User not found"
                ));

        if (currentPassword == null || currentPassword.isBlank()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "Current password is required"
            );
        }

        if (!encoder.matches(currentPassword, user.getPasswordHash())) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "Current password is incorrect"
            );
        }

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

        if (encoder.matches(newPassword, user.getPasswordHash())) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "New password must be different from current password"
            );
        }

        user.setPasswordHash(encoder.encode(newPassword));

        // Invalidate every existing refresh-token session.
        revocationService.revokeAllForUser(userId);
    }

    @Transactional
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

        // Revoke all refresh tokens for this user
        revocationService.revokeAllForUser(userId);

        // Do NOT log the user in - they must sign in with new password
    }

    @Transactional
    public AuthResponse refresh(RefreshRequest req) {
        String raw = req.refreshToken();

        Claims claims;
        try {
            claims = jwt.parse(raw);
        } catch (JwtException | IllegalArgumentException ex) {
            throw new ApiException(
                    HttpStatus.UNAUTHORIZED,
                    "Invalid or expired refresh token"
            );
        }

        if (!"refresh".equals(claims.get("typ", String.class))) {
            throw new ApiException(
                    HttpStatus.UNAUTHORIZED,
                    "Invalid refresh token"
            );
        }

        String hash = JwtService.hash(raw);

        RefreshToken stored = refreshTokens.findByTokenHash(hash)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.UNAUTHORIZED,
                        "Refresh token not recognised"
                ));

        if (stored.isUsed()) {
            revocationService.revokeAllForUserSecurity(stored.getUserId());

            throw new ApiException(
                    HttpStatus.UNAUTHORIZED,
                    "Refresh token already used. All sessions have been invalidated for security."
            );
        }

        if (stored.getExpiresAt().isBefore(Instant.now())) {
            throw new ApiException(
                    HttpStatus.UNAUTHORIZED,
                    "Refresh token expired"
            );
        }

        int consumed = refreshTokens.consumeIfUnused(stored.getId());

        if (consumed == 0) {
            revocationService.revokeAllForUserSecurity(stored.getUserId());

            throw new ApiException(
                    HttpStatus.UNAUTHORIZED,
                    "Refresh token already used. All sessions have been invalidated for security."
            );
        }

        User user = users.findById(stored.getUserId())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.UNAUTHORIZED,
                        "User not found"
                ));

        assertCanSignIn(user);

        return respond(user);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }

        try {
            Claims claims = jwt.parse(rawRefreshToken);

            if (!"refresh".equals(claims.get("typ", String.class))) {
                return;
            }

            String hash = JwtService.hash(rawRefreshToken);

            refreshTokens.findByTokenHash(hash).ifPresent(stored -> {
                if (!stored.isUsed()
                        && stored.getExpiresAt().isAfter(Instant.now())) {
                    refreshTokens.consumeIfUnused(stored.getId());
                }
            });

        } catch (JwtException | IllegalArgumentException ex) {
            // Invalid or expired tokens cannot maintain a session.
        }
    }

    /**
     * Return active refresh-token sessions for the authenticated user.
     */
    @Transactional(readOnly = true)
    public List<SessionInfo> getActiveSessions(String rawRefreshToken) {
        UUID userId = CurrentUser.get().userId();
        RefreshToken current = requireCurrentRefreshToken(rawRefreshToken);
        Instant now = Instant.now();

        return refreshTokens.findActiveSessionsByUserId(userId, now)
                .stream()
                .map(token -> new SessionInfo(
                        token.getId(),
                        token.getCreatedAt(),
                        token.getExpiresAt(),
                        token.getId().equals(current.getId())
                ))
                .toList();
    }

    /**
     * Revoke all active refresh-token sessions except the current browser.
     */
    @Transactional
    public int revokeOtherSessions(String rawRefreshToken) {
        UUID userId = CurrentUser.get().userId();
        RefreshToken current = requireCurrentRefreshToken(rawRefreshToken);

        return refreshTokens.revokeOtherSessions(
                userId,
                current.getTokenHash(),
                Instant.now()
        );
    }

    private RefreshToken requireCurrentRefreshToken(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new ApiException(
                    HttpStatus.UNAUTHORIZED,
                    "Current refresh session is missing"
            );
        }

        try {
            Claims claims = jwt.parse(rawRefreshToken);

            if (!"refresh".equals(claims.get("typ", String.class))) {
                throw new ApiException(
                        HttpStatus.UNAUTHORIZED,
                        "Invalid refresh session"
                );
            }
        } catch (JwtException | IllegalArgumentException ex) {
            throw new ApiException(
                    HttpStatus.UNAUTHORIZED,
                    "Invalid or expired refresh session"
            );
        }

        String hash = JwtService.hash(rawRefreshToken);

        RefreshToken stored = refreshTokens.findByTokenHash(hash)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.UNAUTHORIZED,
                        "Refresh session not recognised"
                ));

        if (!stored.getUserId().equals(CurrentUser.get().userId())
                || stored.isUsed()
                || !stored.getExpiresAt().isAfter(Instant.now())) {
            throw new ApiException(
                    HttpStatus.UNAUTHORIZED,
                    "Current refresh session is no longer active"
            );
        }

        return stored;
    }

    public record SessionInfo(
            UUID id,
            Instant createdAt,
            Instant expiresAt,
            boolean current
    ) {}

    private void assertCanSignIn(User user) {
        if (!user.isActive()) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "Account is disabled"
            );
        }

        // OWNER accounts must have verified email to sign in
        if (user.getRole() == Role.OWNER && !user.isEmailVerified()) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "Email not verified. Please check your inbox for the verification link."
            );
        }

        if (user.getRestaurantId() != null) {
            Restaurant restaurant = restaurants.findById(user.getRestaurantId())
                    .orElseThrow(() -> new ApiException(
                            HttpStatus.FORBIDDEN,
                            "Restaurant not found"
                    ));

            if (restaurant.getStatus() == RestaurantStatus.SUSPENDED) {
                throw new ApiException(
                        HttpStatus.FORBIDDEN,
                        "Restaurant is suspended"
                );
            }
        }
    }

    private AuthResponse respond(User user) {
        String accessToken = jwt.createAccessToken(user);
        String refreshToken = jwt.createRefreshToken(user);

        RefreshToken stored = new RefreshToken();
        stored.setTokenHash(JwtService.hash(refreshToken));
        stored.setUserId(user.getId());
        stored.setExpiresAt(
                Instant.now().plus(jwt.getRefreshDays(), ChronoUnit.DAYS)
        );

        refreshTokens.save(stored);

        return new AuthResponse(
                accessToken,
                refreshToken,
                new AuthResponse.UserInfo(
                        user.getId(),
                        user.getName(),
                        user.getEmail(),
                        user.getRole(),
                        user.getRestaurantId()
                )
        );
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

    private void sendVerificationEmail(User user, String rawToken) {
        // Do not report registration/resend as successful when delivery fails.
        // The enclosing transaction rolls back, preserving the previous token
        // on resend and preventing an unusable account from being created.
        emailService.sendVerificationEmail(user.getEmail(), user.getName(), rawToken);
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

    private String uniqueSlug(String name) {
        String base = name.toLowerCase()
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");

        if (base.isEmpty()) {
            base = "restaurant";
        }

        String slug = base;

        while (restaurants.existsBySlug(slug)) {
            slug = base + "-" + UUID.randomUUID()
                    .toString().substring(0, 4);
        }

        return slug;
    }
}