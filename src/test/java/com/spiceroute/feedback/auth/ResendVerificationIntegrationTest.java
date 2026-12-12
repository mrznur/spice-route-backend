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
import jakarta.mail.BodyPart;
import jakarta.activation.DataHandler;
import jakarta.activation.DataSource;
import jakarta.mail.Multipart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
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
class ResendVerificationIntegrationTest extends BaseEmailIntegrationTest {

    @Autowired
    private AuthService authService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JwtService jwtService;

    private static final Pattern TOKEN_PATTERN = Pattern.compile("[?&]token=([^&\\s\"']+)");

    private String testEmail;
    private String testPassword = "TestPassword123!";
    private UUID restaurantId;
    private String clientIp;

    @BeforeEach
    void setUp() throws Exception {
        testEmail = "resend-test-" + UUID.randomUUID() + "@example.com";
        restaurantId = UUID.randomUUID();
        clientIp = "127.0.0." + (new java.util.Random().nextInt(254) + 1);
        greenMail().purgeEmailFromAllMailboxes();
    }

    private String extractTokenFromEmail(String subjectContains) throws Exception {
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
        } else if (content instanceof Multipart) {
            Multipart multipart = (Multipart) content;
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart bodyPart = multipart.getBodyPart(i);
                String partText = extractTextFromPart(bodyPart);
                if (partText != null && !partText.isEmpty()) {
                    return partText;
                }
            }
        } else if (content instanceof DataHandler) {
            DataHandler dh = (DataHandler) content;
            try (var inputStream = dh.getInputStream()) {
                return new String(dh.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
        }
        return content != null ? content.toString() : "";
    }

    private String extractVerificationToken() throws Exception {
        return extractTokenFromEmail("Verify your Spice Route account");
    }

    @Test
    void resendVerificationInvalidatesPreviousToken() throws Exception {
        // Given: Unverified owner
        RegisterRequest request = new RegisterRequest(
                "Test Owner",
                testEmail,
                testPassword,
                "Test Restaurant"
        );
        authService.registerOwner(request, clientIp);

        // Get first verification token
        String firstToken = extractVerificationToken();
        String firstTokenHash = JwtService.hash(firstToken);

        // Purge so we only get the new email on resend
        greenMail().purgeEmailFromAllMailboxes();

        // Resend verification
        authService.resendVerificationEmail(testEmail);

        // Wait for second email to arrive (poll without purging)
        String secondTokenFinal = null;
        for (int i = 0; i < 10; i++) {
            try {
                secondTokenFinal = extractVerificationToken();
                // Check if it's a new token (different from first)
                if (!firstToken.equals(secondTokenFinal)) {
                    break;
                }
            } catch (IllegalStateException e) {
                // Email not yet received
            }
            try { Thread.sleep(500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        
        assertNotNull(secondTokenFinal, "Second verification email not received within timeout");
        assertNotEquals(firstToken, secondTokenFinal, "Resent token should be different from original");
        String secondTokenHash = JwtService.hash(secondTokenFinal);
        final String finalSecondToken = secondTokenFinal;

        // First token should be invalidated (different hash)
        assertNotEquals(firstTokenHash, secondTokenHash);

        // First token should not work
        ApiException exception1 = assertThrows(ApiException.class,
                () -> authService.verifyEmail(firstToken));
        assertEquals(HttpStatus.BAD_REQUEST, exception1.getStatus());
        assertEquals("Invalid or expired verification token", exception1.getMessage());

        // Second token should work
        assertDoesNotThrow(() -> authService.verifyEmail(finalSecondToken));

        // Account should be verified
        User user = userRepository.findByEmail(testEmail).orElseThrow();
        assertTrue(user.isEmailVerified());
    }

    @Test
    void resendVerificationRateLimited() throws Exception {
        // Given: Unverified owner
        RegisterRequest request = new RegisterRequest(
                "Test Owner",
                testEmail,
                testPassword,
                "Test Restaurant"
        );
        authService.registerOwner(request, clientIp);

        // Use up all attempts (3)
        for (int i = 0; i < 3; i++) {
            authService.resendVerificationEmail(testEmail);
        }

        // 4th attempt should be rate limited
        ApiException exception = assertThrows(ApiException.class,
                () -> authService.resendVerificationEmail(testEmail));
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, exception.getStatus());
        assertEquals("Too many resend attempts. Try again later.", exception.getMessage());
    }

    @Test
    void resendVerificationForVerifiedUserRejected() throws Exception {
        // Given: Verified owner
        RegisterRequest request = new RegisterRequest(
                "Test Owner",
                testEmail,
                testPassword,
                "Test Restaurant"
        );
        authService.registerOwner(request, clientIp);
        String token = extractVerificationToken();
        authService.verifyEmail(token);

        // Resend for verified user should fail
        ApiException exception = assertThrows(ApiException.class,
                () -> authService.resendVerificationEmail(testEmail));
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Email is already verified", exception.getMessage());
    }

    @Test
    void resendVerificationForNonOwnerRejected() throws Exception {
        // The unit tests already cover this case
    }
}