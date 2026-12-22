package com.spiceroute.feedback.email;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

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

@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);
    private static final Duration EMAIL_API_TIMEOUT = Duration.ofSeconds(30);

    private final JavaMailSender mailSender;
    private final String fromEmail;
    private final String frontendBaseUrl;
    private final long verificationTokenExpiryHours;
    private final long resetTokenExpiryMinutes;
    private final String emailApiUrl;
    private final String emailApiSecret;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public EmailService(
            JavaMailSender mailSender,
            @Value("${spring.mail.username:}") String fromEmail,
            @Value("${app.frontend-base-url}") String frontendBaseUrl,
            @Value("${app.email.verification-token-expiry-hours:24}") long verificationTokenExpiryHours,
            @Value("${app.email.reset-token-expiry-minutes:30}") long resetTokenExpiryMinutes,
            @Value("${app.email.api-url:}") String emailApiUrl,
            @Value("${app.email.api-secret:}") String emailApiSecret
    ) {
        this.mailSender = mailSender;
        this.fromEmail = fromEmail;
        this.frontendBaseUrl = frontendBaseUrl;
        this.verificationTokenExpiryHours = verificationTokenExpiryHours;
        this.resetTokenExpiryMinutes = resetTokenExpiryMinutes;
        this.emailApiUrl = emailApiUrl == null ? "" : emailApiUrl.trim();
        this.emailApiSecret = emailApiSecret == null ? "" : emailApiSecret;
        if (this.emailApiUrl.isBlank() != this.emailApiSecret.isBlank()) {
            throw new IllegalStateException("Both EMAIL_API_URL and EMAIL_API_SECRET must be configured together.");
        }
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.objectMapper = new ObjectMapper();
    }

    public void sendVerificationEmail(String toEmail, String userName, String verificationToken) {
        String verificationUrl = frontendBaseUrl + "/verify-email?token=" + verificationToken;

        String subject = "Verify your Spice Route account";
        String htmlBody = buildVerificationEmailHtml(userName, verificationUrl);
        String textBody = buildVerificationEmailText(userName, verificationUrl);

        sendEmail(toEmail, subject, htmlBody, textBody);
    }

    public void sendPasswordResetEmail(String toEmail, String userName, String resetToken) {
        String resetUrl = frontendBaseUrl + "/reset-password?token=" + resetToken;

        String subject = "Reset your Spice Route password";
        String htmlBody = buildPasswordResetEmailHtml(userName, resetUrl);
        String textBody = buildPasswordResetEmailText(userName, resetUrl);

        sendEmail(toEmail, subject, htmlBody, textBody);
    }

    private void sendEmail(String to, String subject, String htmlBody, String textBody) {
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
                throw new EmailSendException("Email API returned HTTP " + response.statusCode(), null);
            }

            JsonNode result = objectMapper.readTree(response.body());
            if (!result.path("success").asBoolean(false)) {
                throw new EmailSendException("Email API rejected the email request", null);
            }

            log.info("Email sent via HTTPS email bridge to {}", maskEmail(to));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.error("HTTPS email bridge was interrupted for {}", maskEmail(to));
            throw new EmailSendException("Failed to send email", ex);
        } catch (IOException | IllegalArgumentException ex) {
            log.error("HTTPS email bridge failed for {}", maskEmail(to), ex);
            throw new EmailSendException("Failed to send email", ex);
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
            throw new EmailSendException("Failed to send email", ex);
        }
    }

    private String escapeHtml(String value) {
        if (value == null) {
            return "";
        }

        return value
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    private String buildBrandedEmailHtml(
            String eyebrow,
            String heading,
            String greeting,
            String message,
            String buttonLabel,
            String actionUrl,
            String expiryMessage,
            String safetyMessage
    ) {
        return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                    <meta charset="UTF-8">
                    <meta name="viewport" content="width=device-width, initial-scale=1.0">
                    <meta name="color-scheme" content="light">
                    <title>%s</title>
                </head>
                <body style="margin:0;padding:0;background-color:#F3F6F1;font-family:Arial,Helvetica,sans-serif;color:#243124;">
                    <div style="display:none;max-height:0;overflow:hidden;opacity:0;">%s</div>
                    <table role="presentation" cellpadding="0" cellspacing="0" border="0" width="100%%" style="background-color:#F3F6F1;">
                        <tr>
                            <td align="center" style="padding:36px 16px;">
                                <table role="presentation" cellpadding="0" cellspacing="0" border="0" width="600" style="width:100%%;max-width:600px;">
                                    <tr>
                                        <td style="padding:0 0 18px;text-align:center;">
                                            <div style="display:inline-block;background-color:#53A548;border-radius:12px;padding:10px 16px;color:#ffffff;font-size:19px;font-weight:700;letter-spacing:-0.4px;">SpiceRoute</div>
                                            <div style="padding-top:9px;color:#718071;font-size:12px;letter-spacing:1.4px;text-transform:uppercase;">Restaurant feedback &amp; management</div>
                                        </td>
                                    </tr>
                                    <tr>
                                        <td style="background-color:#ffffff;border:1px solid #E2E9DE;border-radius:16px;overflow:hidden;">
                                            <div style="height:5px;background-color:#53A548;font-size:0;line-height:0;">&nbsp;</div>
                                            <div style="padding:38px 38px 32px;">
                                                <div style="color:#438A3B;font-size:11px;font-weight:700;letter-spacing:1.5px;text-transform:uppercase;">%s</div>
                                                <h1 style="margin:12px 0 14px;color:#1F2D1F;font-size:26px;line-height:1.25;font-weight:700;">%s</h1>
                                                <p style="margin:0 0 12px;color:#344334;font-size:15px;line-height:1.7;">%s</p>
                                                <p style="margin:0;color:#526252;font-size:15px;line-height:1.7;">%s</p>
                                                <div style="padding:28px 0 22px;text-align:center;">
                                                    <a href="%s" style="display:inline-block;background-color:#53A548;border:1px solid #53A548;border-radius:8px;padding:14px 25px;color:#ffffff;text-decoration:none;font-size:15px;font-weight:700;">%s</a>
                                                </div>
                                                <div style="background-color:#F5F8F3;border:1px solid #E7EEE3;border-radius:10px;padding:14px 16px;">
                                                    <p style="margin:0;color:#526252;font-size:13px;line-height:1.6;">%s</p>
                                                </div>
                                                <p style="margin:18px 0 0;color:#718071;font-size:13px;line-height:1.6;">%s</p>
                                                <hr style="border:0;border-top:1px solid #E8EDE5;margin:25px 0 18px;">
                                                <p style="margin:0;color:#829082;font-size:12px;line-height:1.6;">If the button doesn't work, copy and paste this link into your browser:</p>
                                                <p style="margin:7px 0 0;font-size:12px;line-height:1.6;word-break:break-all;"><a href="%s" style="color:#438A3B;">%s</a></p>
                                            </div>
                                        </td>
                                    </tr>
                                    <tr>
                                        <td style="padding:20px 12px 0;text-align:center;color:#879387;font-size:11px;line-height:1.6;">
                                            &copy; %d SpiceRoute. All rights reserved.<br>
                                            This is an automated account-security message.
                                        </td>
                                    </tr>
                                </table>
                            </td>
                        </tr>
                    </table>
                </body>
                </html>
                """.formatted(
                escapeHtml(eyebrow),
                escapeHtml(eyebrow),
                escapeHtml(eyebrow),
                escapeHtml(heading),
                escapeHtml(greeting),
                escapeHtml(message),
                escapeHtml(actionUrl),
                escapeHtml(buttonLabel),
                escapeHtml(expiryMessage),
                escapeHtml(safetyMessage),
                escapeHtml(actionUrl),
                escapeHtml(actionUrl),
                java.time.Year.now().getValue()
        );
    }

    private String buildVerificationEmailHtml(String userName, String verificationUrl) {
        return buildBrandedEmailHtml(
                "Email verification",
                "Welcome to SpiceRoute",
                "Hello " + (userName == null || userName.isBlank() ? "there" : userName) + ",",
                "Thanks for creating your restaurant account. Verify your email address to finish setting up your SpiceRoute workspace.",
                "Verify email address",
                verificationUrl,
                "This verification link will expire in " + verificationTokenExpiryHours + " hours.",
                "If you did not create a SpiceRoute account, you can safely ignore this email."
        );
    }

    private String buildVerificationEmailText(String userName, String verificationUrl) {
        return """
                Welcome to Spice Route, %s!

                Thank you for creating your restaurant account. To complete your registration and start collecting guest feedback, please verify your email address.

                Verification Link: %s

                This link will expire in %d hours. If you didn't create this account, you can safely ignore this email.

                &copy; %d Spice Route. All rights reserved.
                """.formatted(
                userName,
                verificationUrl,
                verificationTokenExpiryHours,
                java.time.Year.now().getValue()
        );
    }

    private String buildPasswordResetEmailHtml(String userName, String resetUrl) {
        return buildBrandedEmailHtml(
                "Password reset",
                "Reset your password",
                "Hello " + (userName == null || userName.isBlank() ? "there" : userName) + ",",
                "We received a request to reset the password for your SpiceRoute account. Use the secure button below to choose a new password.",
                "Reset password",
                resetUrl,
                "This password reset link will expire in " + resetTokenExpiryMinutes + " minutes.",
                "If you did not request this change, you can ignore this email. Your current password will remain unchanged."
        );
    }

    private String buildPasswordResetEmailText(String userName, String resetUrl) {
        return """
                Reset your password, %s

                You requested to reset your password. Click the link below to create a new password.

                Reset Link: %s

                This link will expire in %d minutes. If you didn't request a password reset, you can safely ignore this email.

                &copy; %d Spice Route. All rights reserved.
                """.formatted(
                userName,
                resetUrl,
                resetTokenExpiryMinutes,
                java.time.Year.now().getValue()
        );
    }

    private String maskEmail(String email) {
        int atIndex = email.indexOf('@');
        if (atIndex <= 2) return "***@" + email.substring(atIndex + 1);
        return email.substring(0, 2) + "***" + email.substring(atIndex);
    }

    public static class EmailSendException extends RuntimeException {
        public EmailSendException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
