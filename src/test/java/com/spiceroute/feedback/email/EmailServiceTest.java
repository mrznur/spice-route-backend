
package com.spiceroute.feedback.email;

import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailServiceTest {

    @Mock
    private JavaMailSender mailSender;

    private MimeMessage mimeMessage;
    private EmailService emailService;

    @BeforeEach
    void setUp() throws Exception {
        mimeMessage = new MimeMessage(Session.getInstance(new Properties()));

        emailService = new EmailService(
                mailSender,
                "noreply@spiceroute.com",
                "https://spice-route-frontend-peach.vercel.app",
                24L,
                30L
        );

        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);
    }

    @Test
    void verificationEmailEscapesHtmlInUserName() throws Exception {
        String maliciousName = "<script>alert('xss')</script> & \"test\"";

        emailService.sendVerificationEmail(
                "owner@example.com",
                maliciousName,
                "verification-token"
        );

        String html = getBody("text/html");

        assertTrue(html.contains("&lt;script&gt;"));
        assertTrue(html.contains("&#39;xss&#39;"));
        assertTrue(html.contains("&amp;"));
        assertTrue(html.contains("&quot;test&quot;"));
        assertFalse(html.contains("<script>"));
    }

    @Test
    void passwordResetEmailEscapesHtmlInUserName() throws Exception {
        String maliciousName = "<img src=x onerror=alert(1)>";

        emailService.sendPasswordResetEmail(
                "owner@example.com",
                maliciousName,
                "reset-token"
        );

        String html = getBody("text/html");

        assertTrue(html.contains("&lt;img"));
        assertTrue(html.contains("onerror=alert(1)"));
        assertFalse(html.contains("<img"));
    }

    @Test
    void verificationEmailUsesConfiguredExpiryAndCorrectLink() throws Exception {
        emailService.sendVerificationEmail(
                "owner@example.com",
                "Miraz",
                "verification-token"
        );

        String html = getBody("text/html");
        String text = getBody("text/plain");

        assertTrue(html.contains("expire in 24 hours"));
        assertTrue(text.contains("expire in 24 hours"));

        String expectedUrl =
                "https://spice-route-frontend-peach.vercel.app/verify-email?token=verification-token";

        assertTrue(html.contains(expectedUrl));
        assertTrue(text.contains(expectedUrl));
    }

    @Test
    void passwordResetEmailUsesConfiguredExpiryAndCorrectLink() throws Exception {
        emailService.sendPasswordResetEmail(
                "owner@example.com",
                "Miraz",
                "reset-token"
        );

        String html = getBody("text/html");
        String text = getBody("text/plain");

        assertTrue(html.contains("expire in 30 minutes"));
        assertTrue(text.contains("expire in 30 minutes"));

        String expectedUrl =
                "https://spice-route-frontend-peach.vercel.app/reset-password?token=reset-token";

        assertTrue(html.contains(expectedUrl));
        assertTrue(text.contains(expectedUrl));
    }

    @Test
    void verificationEmailPreservesPlainTextName() throws Exception {
        String name = "<b>Restaurant Owner</b>";

        emailService.sendVerificationEmail(
                "owner@example.com",
                name,
                "verification-token"
        );

        String text = getBody("text/plain");
        String html = getBody("text/html");

        assertTrue(text.contains("Welcome to Spice Route, " + name + "!"));
        assertTrue(html.contains("&lt;b&gt;Restaurant Owner&lt;/b&gt;"));
        assertFalse(html.contains("<b>Restaurant Owner</b>"));
    }

    @Test
    void successfulEmailIsSentOnce() {
        emailService.sendVerificationEmail(
                "owner@example.com",
                "Miraz",
                "verification-token"
        );

        verify(mailSender, times(1)).createMimeMessage();
        verify(mailSender, times(1)).send(mimeMessage);
    }

    @Test
    void mailDeliveryFailureThrowsEmailSendException() {
        doThrow(new MailException("SMTP unavailable") {})
                .when(mailSender)
                .send(mimeMessage);

        EmailService.EmailSendException exception = assertThrows(
                EmailService.EmailSendException.class,
                () -> emailService.sendVerificationEmail(
                        "owner@example.com",
                        "Miraz",
                        "verification-token"
                )
        );

        assertEquals("Failed to send email", exception.getMessage());
        assertNotNull(exception.getCause());
    }

    private String getBody(String mimeType) throws Exception {
        mimeMessage.saveChanges();
        return extractBody(mimeMessage, mimeType);
    }

    private String extractBody(Part part, String mimeType) throws Exception {
        if (part.isMimeType(mimeType)) {
            Object content = part.getContent();

            if (content instanceof String text) {
                return text;
            }
        }

        if (part.isMimeType("multipart/*")) {
            Object content = part.getContent();

            if (content instanceof Multipart multipart) {
                for (int i = 0; i < multipart.getCount(); i++) {
                    BodyPart bodyPart = multipart.getBodyPart(i);

                    try {
                        String result = extractBody(bodyPart, mimeType);
                        if (result != null) {
                            return result;
                        }
                    } catch (Exception ignored) {
                        // Continue searching other MIME parts.
                    }
                }
            }
        }

        return null;
    }
}
