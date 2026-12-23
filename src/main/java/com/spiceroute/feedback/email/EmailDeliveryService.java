package com.spiceroute.feedback.email;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

final class EmailDeliveryService {
    private static final Logger log = LoggerFactory.getLogger(EmailDeliveryService.class);
    private static final Duration EMAIL_API_TIMEOUT = Duration.ofSeconds(30);
    private final JavaMailSender mailSender;
    private final String fromEmail;
    private final String emailApiUrl;
    private final String emailApiSecret;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    EmailDeliveryService(JavaMailSender mailSender, String fromEmail, String emailApiUrl, String emailApiSecret) {
        this.mailSender = mailSender;
        this.fromEmail = fromEmail;
        this.emailApiUrl = emailApiUrl == null ? "" : emailApiUrl.trim();
        this.emailApiSecret = emailApiSecret == null ? "" : emailApiSecret;
        if (this.emailApiUrl.isBlank() != this.emailApiSecret.isBlank()) {
            throw new IllegalStateException("Both EMAIL_API_URL and EMAIL_API_SECRET must be configured together.");
        }
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        this.objectMapper = new ObjectMapper();
    }

    void sendEmail(String to, String subject, String htmlBody, String textBody) {
        if (!emailApiUrl.isBlank()) {
            sendViaEmailApi(to, subject, htmlBody, textBody);
            return;
        }
        sendViaSmtp(to, subject, htmlBody, textBody);
    }

    private void sendViaEmailApi(String to, String subject, String htmlBody, String textBody) {
        try {
            Map<String, String> payload = new LinkedHashMap<>();
            payload.put("secret", emailApiSecret);
            payload.put("to", to);
            payload.put("subject", subject);
            payload.put("textBody", textBody);
            payload.put("htmlBody", htmlBody);

            HttpRequest request = HttpRequest.newBuilder(URI.create(emailApiUrl))
                    .timeout(EMAIL_API_TIMEOUT)
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload)))
                    .build();

            HttpResponse<String> response = httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofString()
            );

            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new EmailService.EmailSendException("Email API returned HTTP " + response.statusCode(), null);
            }

            JsonNode result = objectMapper.readTree(response.body());
            if (!result.path("success").asBoolean(false)) {
                throw new EmailService.EmailSendException("Email API rejected the email request", null);
            }

            log.info("Email sent via HTTPS email bridge to {}", maskEmail(to));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.error("HTTPS email bridge was interrupted for {}", maskEmail(to));
            throw new EmailService.EmailSendException("Failed to send email", ex);
        } catch (IOException | IllegalArgumentException ex) {
            log.error("HTTPS email bridge failed for {}", maskEmail(to), ex);
            throw new EmailService.EmailSendException("Failed to send email", ex);
        }
    }

    private void sendViaSmtp(String to, String subject, String htmlBody, String textBody) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(fromEmail);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(textBody, htmlBody);
            mailSender.send(message);
            log.info("Email sent via SMTP to {}", maskEmail(to));
        } catch (MailException | MessagingException ex) {
            log.error("Failed to send email to {}. Check SMTP configuration and provider restrictions.", maskEmail(to), ex);
            throw new EmailService.EmailSendException("Failed to send email", ex);
        }
    }


    private String maskEmail(String email) {
        int atIndex = email.indexOf('@');
        if (atIndex <= 2) return "***@" + email.substring(atIndex + 1);
        return email.substring(0, 2) + "***" + email.substring(atIndex);
    }
}
