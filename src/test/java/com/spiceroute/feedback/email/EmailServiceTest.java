package com.spiceroute.feedback.email;

import com.sun.net.httpserver.HttpServer;
import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailServiceTest {

    @Mock
    private JavaMailSender mailSender;

    private MimeMessage mimeMessage;
    private EmailService emailService;
    private HttpServer emailApiServer;

    @BeforeEach
    void setUp() throws Exception {
        mimeMessage = new MimeMessage(Session.getInstance(new Properties()));

        emailService = new EmailService(
                mailSender,
                "noreply@spiceroute.com",
                "https://spice-route-frontend-peach.vercel.app",
                24L,
                30L,
                "",
                ""
        );

    }


    private void stubMimeMessageCreation() {
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);
    }

    @AfterEach
    void tearDown() {
        if (emailApiServer != null) {
            emailApiServer.stop(0);
        }
    }

    @Test
    void verificationEmailEscapesHtmlInUserName() throws Exception {
        stubMimeMessageCreation();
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
        stubMimeMessageCreation();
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
        stubMimeMessageCreation();
        emailService.sendVerificationEmail(
                "owner@example.com",
                "Miraz",
                "verification-token"
        );

        String html = getBody("text/html");
        String text = getBody("text/plain");

        assertTrue(html.contains("expire in 24 hours"));
        assertTrue(text.contains("expire in 24 hours"));
        assertTrue(html.contains("#53A548"));
        assertTrue(html.contains("SpiceRoute"));
        assertFalse(html.contains("#7A0E22"));

        String expectedUrl =
                "https://spice-route-frontend-peach.vercel.app/verify-email";

        assertTrue(html.contains(expectedUrl));
        assertTrue(text.contains(expectedUrl));
        assertTrue(html.contains("verification-token"));
        assertTrue(text.contains("verification-token"));
        assertFalse(html.contains("?token="));
    }

    @Test
    void passwordResetEmailUsesConfiguredExpiryAndCorrectLink() throws Exception {
        stubMimeMessageCreation();
        emailService.sendPasswordResetEmail(
                "owner@example.com",
                "Miraz",
                "reset-token"
        );

        String html = getBody("text/html");
        String text = getBody("text/plain");

        assertTrue(html.contains("expire in 30 minutes"));
        assertTrue(text.contains("expire in 30 minutes"));
        assertTrue(html.contains("#53A548"));
        assertTrue(html.contains("Reset your password"));
        assertFalse(html.contains("#7A0E22"));

        String expectedUrl =
                "https://spice-route-frontend-peach.vercel.app/reset-password";

        assertTrue(html.contains(expectedUrl));
        assertTrue(text.contains(expectedUrl));
        assertTrue(html.contains("reset-token"));
        assertTrue(text.contains("reset-token"));
        assertFalse(html.contains("?token="));
    }

    @Test
    void verificationEmailPreservesPlainTextName() throws Exception {
        stubMimeMessageCreation();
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
        stubMimeMessageCreation();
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
        stubMimeMessageCreation();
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

    @Test
    void emailBridgeSendsBothEmailBodiesWithoutUsingSmtp() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        startEmailApiServer(exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = "{\"success\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });

        EmailService bridgeService = createBridgeService();

        bridgeService.sendVerificationEmail("owner@example.com", "Miraz", "verification-token");

        String payload = requestBody.get();
        assertNotNull(payload);
        assertTrue(payload.contains("\"secret\":\"test-bridge-secret\""));
        assertTrue(payload.contains("\"to\":\"owner@example.com\""));
        assertTrue(payload.contains("\"subject\":\"Verify your Spice Route account\""));
        assertTrue(payload.contains("\"htmlBody\""));
        assertTrue(payload.contains("\"textBody\""));
        verifyNoInteractions(mailSender);
    }

    @Test
    void passwordResetEmailUsesHttpsBridgeAndUpdatedTemplate() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        startEmailApiServer(exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = "{\"success\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });

        EmailService bridgeService = createBridgeService();
        bridgeService.sendPasswordResetEmail("owner@example.com", "Miraz", "reset-token");

        String payload = requestBody.get();
        assertNotNull(payload);
        assertTrue(payload.contains("\"subject\":\"Reset your Spice Route password\""));
        assertTrue(payload.contains("/reset-password"));
        assertTrue(payload.contains("reset-token"));
        assertFalse(payload.contains("?token="));
        assertTrue(payload.contains("#53A548"));
        verifyNoInteractions(mailSender);
    }

    @Test
    void emailBridgeRejectingRequestThrowsEmailSendException() throws Exception {
        startEmailApiServer(exchange -> {
            byte[] response = "{\"success\":false}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });

        EmailService bridgeService = createBridgeService();

        assertThrows(
                EmailService.EmailSendException.class,
                () -> bridgeService.sendPasswordResetEmail("owner@example.com", "Miraz", "reset-token")
        );
        verifyNoInteractions(mailSender);
    }

    @Test
    void configuringOnlyOneBridgeSettingFailsFast() {
        assertThrows(
                IllegalStateException.class,
                () -> new EmailService(
                        mailSender,
                        "",
                        "https://example.com",
                        24L,
                        30L,
                        "https://example.com/exec",
                        ""
                )
        );
    }

    private EmailService createBridgeService() {
        return new EmailService(
                mailSender,
                "",
                "https://spice-route-frontend-peach.vercel.app",
                24L,
                30L,
                "http://localhost:" + emailApiServer.getAddress().getPort() + "/send",
                "test-bridge-secret"
        );
    }

    private void startEmailApiServer(com.sun.net.httpserver.HttpHandler handler) throws Exception {
        emailApiServer = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        emailApiServer.createContext("/send", handler);
        emailApiServer.start();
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
