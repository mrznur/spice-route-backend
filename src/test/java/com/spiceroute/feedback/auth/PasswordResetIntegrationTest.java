package com.spiceroute.feedback.auth;

import com.icegreen.greenmail.util.GreenMail;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.config.BaseEmailIntegrationTest;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.repository.RefreshTokenRepository;
import com.spiceroute.feedback.repository.UserRepository;
import com.spiceroute.feedback.security.JwtService;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.MessagingException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class PasswordResetIntegrationTest extends BaseEmailIntegrationTest {

    @Autowired
    private AuthService authService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @PersistenceContext
    private EntityManager entityManager;

    private static final Pattern TOKEN_PATTERN = Pattern.compile("[?&]token=([^&\\s\"']+)");

    private String testEmail;
    private String testPassword = "TestPassword123!";
    private String newPassword = "NewPassword456!";
    private UUID restaurantId;
    private String clientIp;

    @BeforeEach
    void setUp() throws Exception {
        testEmail = "pwreset-test-" + UUID.randomUUID() + "@example.com";
        restaurantId = UUID.randomUUID();
        clientIp = "127.0.0." + (new java.util.Random().nextInt(254) + 1);
        greenMail().purgeEmailFromAllMailboxes();
    }

    private String extractTokenFromEmail(String subjectContains) throws IOException, MessagingException {
        MimeMessage[] messages = greenMail().getReceivedMessages();
        for (MimeMessage message : messages) {
            if (message.getSubject().contains(subjectContains)) {
                String body = getMessageBody(message);
                Matcher matcher = TOKEN_PATTERN.matcher(body);
                if (matcher.find()) {
                    return matcher.group(1);
                }
            }
        }
        throw new IllegalStateException("No email found containing: " + subjectContains);
    }

    private String getMessageBody(MimeMessage message) throws IOException, MessagingException {
        return extractTextFromPart(message);
    }

    private String extractTextFromPart(jakarta.mail.Part part) throws IOException, MessagingException {
        Object content = part.getContent();
        if (content instanceof String) {
            return (String) content;
        } else if (content instanceof jakarta.mail.Multipart) {
            jakarta.mail.Multipart multipart = (jakarta.mail.Multipart) content;
            for (int i = 0; i < multipart.getCount(); i++) {
                jakarta.mail.BodyPart bodyPart = multipart.getBodyPart(i);
                String partText = extractTextFromPart(bodyPart);
                if (partText != null && !partText.isEmpty()) {
                    return partText;
                }
            }
        } else if (content instanceof jakarta.activation.DataHandler) {
            jakarta.activation.DataHandler dh = (jakarta.activation.DataHandler) content;
            try (var inputStream = dh.getInputStream()) {
                return new String(inputStream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
        }
        return content != null ? content.toString() : "";
    }

    private String extractVerificationToken() throws IOException, MessagingException {
        return extractTokenFromEmail("Verify your Spice Route account");
    }

    private String extractResetToken() throws Exception {
        return extractTokenFromEmail("Reset your Spice Route password");
    }

    @Test
    void successfulPasswordReset() throws Exception {
        // Given: A verified owner
        RegisterRequest request = new RegisterRequest(
                "Test Owner",
                testEmail,
                testPassword,
                "Test Restaurant"
        );
        authService.registerOwner(request, clientIp);

        // Get verification token and verify
        String verifyToken = extractVerificationToken();
        authService.verifyEmail(verifyToken);

        // Now request password reset
        authService.requestPasswordReset(testEmail, clientIp);

        // Extract reset token from email
        String resetToken = extractResetToken();

        // When: Reset password
        assertDoesNotThrow(() -> authService.resetPassword(resetToken, "NewPassword123!"));

        // Then: Old password should fail
        ApiException oldPwdException = assertThrows(ApiException.class,
                () -> authService.login(new LoginRequest(testEmail, testPassword)));
        assertEquals(401, oldPwdException.getStatus().value());

        // And new password should work
        AuthResponse loginResponse = authService.login(new LoginRequest(testEmail, "NewPassword123!"));
        assertNotNull(loginResponse.accessToken());
        assertNotNull(loginResponse.refreshToken());

        // And reset token should be consumed
        String tokenHash = JwtService.hash(resetToken);
        assertTrue(userRepository.findByResetTokenHash(tokenHash).isEmpty());
    }

    @Test
    void expiredResetTokenRejected() throws Exception {
        // Given: Verified owner with expired reset token
        RegisterRequest request = new RegisterRequest(
                "Test Owner",
                testEmail,
                testPassword,
                "Test Restaurant"
        );
        authService.registerOwner(request, clientIp);
        String verifyToken = extractVerificationToken();
        authService.verifyEmail(verifyToken);

        authService.requestPasswordReset(testEmail, clientIp);
        String resetToken = extractResetToken();

        // Manually expire the token
        String tokenHash = JwtService.hash(resetToken);
        var user = userRepository.findByResetTokenHash(tokenHash).orElseThrow();
        user.setResetTokenExpiresAt(java.time.Instant.now().minusSeconds(1));
        userRepository.save(user);

        // When/Then: Reset with expired token should fail
        ApiException exception = assertThrows(ApiException.class,
                () -> authService.resetPassword(resetToken, "NewPassword123!"));
        assertEquals(400, exception.getStatus().value());
        assertEquals("Reset token has expired", exception.getMessage());
    }

    @Test
    void invalidResetTokenRejected() {
        ApiException exception = assertThrows(ApiException.class,
                () -> authService.resetPassword("invalid-token-123", "NewPassword123!"));
        assertEquals(400, exception.getStatus().value());
        assertEquals("Invalid or expired reset token", exception.getMessage());
    }

    @Test
    void consumedResetTokenCannotBeReused() throws Exception {
        // Given: Verified owner
        RegisterRequest request = new RegisterRequest(
                "Test Owner",
                testEmail,
                testPassword,
                "Test Restaurant"
        );
        authService.registerOwner(request, clientIp);
        String verifyToken = extractVerificationToken();
        authService.verifyEmail(verifyToken);

        authService.requestPasswordReset(testEmail, clientIp);
        String resetToken = extractResetToken();

        // First reset succeeds
        authService.resetPassword(resetToken, "NewPassword123!");

        // Second attempt with same token fails
        ApiException exception = assertThrows(ApiException.class,
                () -> authService.resetPassword(resetToken, "AnotherPassword123!"));
        assertEquals(400, exception.getStatus().value());
        assertEquals("Invalid or expired reset token", exception.getMessage());
    }

    @Test
    void successfulPasswordResetRevokesAllRefreshTokens() throws Exception {
        // Given: Verified owner with refresh tokens
        RegisterRequest request = new RegisterRequest(
                "Test Owner",
                testEmail,
                testPassword,
                "Test Restaurant"
        );
        authService.registerOwner(request, clientIp);
        String verifyToken = extractVerificationToken();
        authService.verifyEmail(verifyToken);

        // Login to get refresh tokens
        AuthResponse loginResponse = authService.login(new LoginRequest(testEmail, testPassword));
        String refreshToken = loginResponse.refreshToken();

        // Verify refresh token exists and is unused
        String refreshHash = JwtService.hash(refreshToken);
        var refreshTokenOpt = refreshTokenRepository.findByTokenHash(refreshHash);
        assertTrue(refreshTokenOpt.isPresent());
        assertFalse(refreshTokenOpt.get().isUsed());

        // Request password reset
        authService.requestPasswordReset(testEmail, clientIp);
        String resetToken = extractResetToken();

        // Reset password
        authService.resetPassword(resetToken, "NewPassword123!");

        // Flush and clear persistence context to see the changes from revokeAllForUser
        entityManager.flush();
        entityManager.clear();

        // All refresh tokens should be revoked (marked as used)
        var revokedTokenOpt = refreshTokenRepository.findByTokenHash(refreshHash);
        assertTrue(revokedTokenOpt.isPresent());
        assertTrue(revokedTokenOpt.get().isUsed());
    }

    @Test
    void newPasswordWorksAfterReset() throws Exception {
        // Given: Verified owner
        RegisterRequest request = new RegisterRequest(
                "Test Owner",
                testEmail,
                testPassword,
                "Test Restaurant"
        );
        authService.registerOwner(request, clientIp);
        String verifyToken = extractVerificationToken();
        authService.verifyEmail(verifyToken);

        authService.requestPasswordReset(testEmail, clientIp);
        String resetToken = extractResetToken();

        // Reset password
        authService.resetPassword(resetToken, "NewPassword123!");

        // New password should work
        AuthResponse loginResponse = authService.login(new LoginRequest(testEmail, "NewPassword123!"));
        assertNotNull(loginResponse.accessToken());
        assertNotNull(loginResponse.refreshToken());

        // Old password should fail
        ApiException exception = assertThrows(ApiException.class,
                () -> authService.login(new LoginRequest(testEmail, testPassword)));
        assertEquals(401, exception.getStatus().value());
    }

    @Test
    void resetTokenConsumedInDatabase() throws Exception {
        // Given
        RegisterRequest request = new RegisterRequest(
                "Test Owner",
                testEmail,
                testPassword,
                "Test Restaurant"
        );
        authService.registerOwner(request, clientIp);
        String verifyToken = extractVerificationToken();
        authService.verifyEmail(verifyToken);

        authService.requestPasswordReset(testEmail, clientIp);
        String resetToken = extractResetToken();

        // When
        authService.resetPassword(resetToken, "NewPassword123!");

        // Then: Token columns should be NULL
        String tokenHash = JwtService.hash(resetToken);
        Optional<User> userOpt = userRepository.findByResetTokenHash(tokenHash);
        assertTrue(userOpt.isEmpty(), "Reset token should be consumed (NULL in DB)");
    }
}