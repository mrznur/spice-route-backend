package com.spiceroute.feedback.auth;

import com.icegreen.greenmail.util.GreenMail;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.config.BaseEmailIntegrationTest;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.repository.UserRepository;
import com.spiceroute.feedback.security.JwtService;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.MessagingException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class EmailIntegrationTest extends BaseEmailIntegrationTest {

    @Autowired
    private AuthService authService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private static final Pattern TOKEN_PATTERN = Pattern.compile("[?&]token=([^&\\s\"']+)");

    private String testEmail;
    private String testPassword = "TestPassword123!";
    private UUID restaurantId;
    private String clientIp;

    @BeforeEach
    void setUp() throws Exception {
        testEmail = "integration-test-" + UUID.randomUUID() + "@example.com";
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

    @Test
    void registerOwnerCreatesUnverifiedAccountAndSendsVerificationEmail() throws Exception {
        // Given
        RegisterRequest request = new RegisterRequest(
                "Test Owner",
                testEmail,
                testPassword,
                "Test Restaurant"
        );

        // When
        AuthResponse response = authService.registerOwner(request, clientIp);

        // Then
        assertNull(response.accessToken());
        assertNull(response.refreshToken());
        assertNotNull(response.user());
        assertEquals(testEmail, response.user().email());
        assertEquals(Role.OWNER, response.user().role());

        // Verify account is unverified in database
        User savedUser = userRepository.findByEmail(testEmail).orElseThrow();
        assertFalse(savedUser.isEmailVerified());
        assertNotNull(savedUser.getVerificationTokenHash());
        assertNotNull(savedUser.getVerificationTokenExpiresAt());

        // Verify email was sent
        MimeMessage[] messages = greenMail().getReceivedMessages();
        assertEquals(1, messages.length);
        String subject = messages[0].getSubject();
        String body = getMessageBody(messages[0]);
        assertTrue(subject.contains("Verify your Spice Route account"));
        assertTrue(body.contains("Verification Link:"));
    }

    @Test
    void successfulEmailVerificationAllowsLogin() throws Exception {
        // Given: Register an unverified owner
        RegisterRequest request = new RegisterRequest(
                "Test Owner",
                testEmail,
                testPassword,
                "Test Restaurant"
        );
        authService.registerOwner(request, clientIp);

        // Extract verification token from email
        String token = extractTokenFromEmail("Verify your Spice Route account");
        assertNotNull(token);

        // When: Verify email
        assertDoesNotThrow(() -> authService.verifyEmail(token));

        // Then: Account should be verified
        User verifiedUser = userRepository.findByEmail(testEmail).orElseThrow();
        assertTrue(verifiedUser.isEmailVerified());
        assertNotNull(verifiedUser.getVerificationTokenHash());
        assertNotNull(verifiedUser.getVerificationTokenExpiresAt());

        // And: Owner can now log in
        AuthResponse loginResponse = authService.login(new LoginRequest(testEmail, testPassword));
        assertNotNull(loginResponse.accessToken());
        assertNotNull(loginResponse.refreshToken());
        assertEquals(testEmail, loginResponse.user().email());
    }

    @Test
    void expiredVerificationTokenRejected() throws Exception {
        // Given: Register an unverified owner
        RegisterRequest request = new RegisterRequest(
                "Test Owner",
                testEmail,
                testPassword,
                "Test Restaurant"
        );
        authService.registerOwner(request, clientIp);

        // Extract token and manually expire it in database
        String token = extractTokenFromEmail("Verify your Spice Route account");
        String tokenHash = JwtService.hash(token);

        // Manually expire the token
        User user = userRepository.findByVerificationTokenHash(tokenHash).orElseThrow();
        user.setVerificationTokenExpiresAt(java.time.Instant.now().minusSeconds(1));
        userRepository.save(user);

        // When/Then: Verification should fail
        ApiException exception = assertThrows(ApiException.class,
                () -> authService.verifyEmail(token));
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Verification token has expired", exception.getMessage());
    }

    @Test
    void invalidVerificationTokenRejected() {
        // When/Then: Invalid token should be rejected
        ApiException exception = assertThrows(ApiException.class,
                () -> authService.verifyEmail("invalid-token-123"));
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Invalid or expired verification token", exception.getMessage());
    }

    @Test
    void consumedVerificationTokenCannotBeReused() throws Exception {
        // Given: Register and verify
        RegisterRequest request = new RegisterRequest(
                "Test Owner",
                testEmail,
                testPassword,
                "Test Restaurant"
        );
        authService.registerOwner(request, clientIp);
        String token = extractTokenFromEmail("Verify your Spice Route account");

        // First verification succeeds
        authService.verifyEmail(token);

        // Second attempt with same token returns "already verified" (idempotent)
        ApiException exception = assertThrows(ApiException.class,
                () -> authService.verifyEmail(token));
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Email is already verified", exception.getMessage());
    }

    @Test
    void alreadyVerifiedEmailRejected() throws Exception {
        // Given: Register and verify
        RegisterRequest request = new RegisterRequest(
                "Test Owner",
                testEmail,
                testPassword,
                "Test Restaurant"
        );
        authService.registerOwner(request, clientIp);
        String token = extractTokenFromEmail("Verify your Spice Route account");
        authService.verifyEmail(token);

        // Second verification attempt should fail
        ApiException exception = assertThrows(ApiException.class,
                () -> authService.verifyEmail(token));
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Email is already verified", exception.getMessage());
    }
}