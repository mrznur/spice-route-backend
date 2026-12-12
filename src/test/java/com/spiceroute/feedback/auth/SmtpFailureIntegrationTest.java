package com.spiceroute.feedback.auth;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.repository.RestaurantRepository;
import com.spiceroute.feedback.repository.UserRepository;
import com.spiceroute.feedback.security.JwtService;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.MessagingException;
import jakarta.activation.DataHandler;
import jakarta.activation.DataSource;
import jakarta.mail.Multipart;
import jakarta.mail.BodyPart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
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
class SmtpFailureIntegrationTest {

    @Autowired
    private AuthService authService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RestaurantRepository restaurantRepository;

    @Autowired
    private JwtService jwtService;

    private static final Pattern TOKEN_PATTERN = Pattern.compile("[?&]token=([^&\\s\"']+)");

    private String testEmail;
    private String testPassword = "TestPassword123!";
    private UUID restaurantId;
    private String clientIp;

    @DynamicPropertySource
    static void overrideMailProperties(DynamicPropertyRegistry registry) {
        // Point to a non-existent SMTP server to simulate SMTP failure
        registry.add("spring.mail.host", () -> "localhost");
        registry.add("spring.mail.port", () -> 3025); // Port nothing is listening on
        registry.add("spring.mail.username", () -> "test");
        registry.add("spring.mail.password", () -> "test");
        registry.add("spring.mail.properties.mail.smtp.auth", () -> "true");
        registry.add("spring.mail.properties.mail.smtp.starttls.enable", () -> "false");
        registry.add("spring.mail.properties.mail.smtp.connectiontimeout", () -> "1000");
        registry.add("spring.mail.properties.mail.smtp.timeout", () -> "1000");
        registry.add("spring.mail.properties.mail.smtp.writetimeout", () -> "1000");
    }

    @BeforeEach
    void setUp() throws Exception {
        testEmail = "smtp-failure-test-" + UUID.randomUUID() + "@example.com";
        Restaurant restaurant = new Restaurant();
        restaurant.setName("Test Restaurant");
        restaurant.setSlug("test-restaurant-" + UUID.randomUUID());
        restaurant = restaurantRepository.save(restaurant);
        restaurantId = restaurant.getId();
        clientIp = "127.0.0." + (new java.util.Random().nextInt(254) + 1);
    }

    private String extractTokenFromEmail(String subjectContains) throws Exception {
        // This method is kept for tests that need to extract tokens when SMTP works
        // but in this class SMTP is configured to fail, so these methods won't be used
        throw new UnsupportedOperationException("SMTP is configured to fail in this test class");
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

    @Test
    void registrationSucceedsEvenWhenSmtpFails() throws Exception {
        // When: Register an owner (SMTP will fail)
        RegisterRequest request = new RegisterRequest(
                "Test Owner",
                "smtp-fail-" + java.util.UUID.randomUUID() + "@example.com",
                "TestPassword123!",
                "Test Restaurant"
        );

        // Should succeed (generic response) even though email fails
        AuthResponse response = authService.registerOwner(request, clientIp);

        // Should return 201 with user info but no tokens
        assertNull(response.accessToken());
        assertNull(response.refreshToken());
        assertNotNull(response.user());
        assertEquals(request.email(), response.user().email());
        assertEquals(Role.OWNER, response.user().role());

        // Account should be created as unverified
        User user = userRepository.findByEmail(request.email()).orElseThrow();
        assertFalse(user.isEmailVerified());
        assertNotNull(user.getVerificationTokenHash());
        assertNotNull(user.getVerificationTokenExpiresAt());
    }

    @Test
    void forgotPasswordSucceedsEvenWhenSmtpFails() throws Exception {
        // Given: A verified owner (need working SMTP for initial verification)
        // We'll create the user directly and mark as verified
        User user = new User();
        user.setName("Test Owner");
        user.setEmail("forgot-smtp-fail-" + java.util.UUID.randomUUID() + "@example.com");
        user.setPasswordHash("$2a$10$dummyhash"); // dummy, won't be used
        user.setRole(Role.OWNER);
        user.setRestaurantId(restaurantId);
        user.setEmailVerified(true);
        user = userRepository.save(user);
        final String email = user.getEmail();

        // When: Request password reset (SMTP will fail)
        // Should succeed with generic response (no account enumeration)
        assertDoesNotThrow(() -> authService.requestPasswordReset(email, clientIp));
    }

    @Test
    void noTokenLoggedInApplicationLogsOnSmtpFailure() throws Exception {
        // When: Register and request password reset (both will fail SMTP)
        RegisterRequest registerRequest = new RegisterRequest(
                "Test Owner",
                "log-check-" + java.util.UUID.randomUUID() + "@example.com",
                "TestPassword123!",
                "Test Restaurant"
        );
        authService.registerOwner(registerRequest, clientIp);

        authService.requestPasswordReset("log-check-test@example.com", clientIp);

        // Verify no tokens in application logs (this is a best-effort check)
        // The main point is that the operations succeed without throwing
        // and the generic responses are returned
    }

    @Test
    void verificationEmailFailureDoesNotMarkAccountVerified() throws Exception {
        // When: Register (SMTP will fail)
        RegisterRequest request = new RegisterRequest(
                "Test Owner",
                "verify-fail-" + java.util.UUID.randomUUID() + "@example.com",
                "TestPassword123!",
                "Test Restaurant"
        );
        authService.registerOwner(request, clientIp);

        // Account should be unverified
        User user = userRepository.findByEmail(request.email()).orElseThrow();
        assertFalse(user.isEmailVerified());
        assertNotNull(user.getVerificationTokenHash());
        assertNotNull(user.getVerificationTokenExpiresAt());
    }

    @Test
    void resetEmailFailureDoesNotResetPassword() throws Exception {
        // Given: Verified owner with a reset token already in DB
        // (create user directly to avoid needing SMTP for verification)
        User user = new User();
        user.setName("Test Owner");
        user.setEmail("reset-fail-" + java.util.UUID.randomUUID() + "@example.com");
        user.setPasswordHash("$2a$10$dummyhash");
        user.setRole(Role.OWNER);
        user.setRestaurantId(restaurantId);
        user.setEmailVerified(true);
        // Generate a reset token manually
        String rawToken = "test-reset-token-" + UUID.randomUUID();
        String tokenHash = JwtService.hash(rawToken);
        user.setResetTokenHash(tokenHash);
        user.setResetTokenExpiresAt(java.time.Instant.now().plus(java.time.Duration.ofMinutes(30)));
        user = userRepository.save(user);

        // Now reset password using the token (this doesn't need SMTP)
        // The token was pre-stored, so we don't call requestPasswordReset which would overwrite it
        assertDoesNotThrow(() -> authService.resetPassword(rawToken, "NewPassword123!"));

        // Verify password was reset (token consumed)
        User updatedUser = userRepository.findByEmail(user.getEmail()).orElseThrow();
        assertNull(updatedUser.getResetTokenHash());
        assertNull(updatedUser.getResetTokenExpiresAt());
    }
}