package com.spiceroute.feedback.email;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
public class EmailService {
    private final String frontendBaseUrl;
    private final EmailDeliveryService deliveryService;
    private final EmailTemplateService templateService;

    public EmailService(
            JavaMailSender mailSender,
            @Value("${spring.mail.username:}") String fromEmail,
            @Value("${app.frontend-base-url}") String frontendBaseUrl,
            @Value("${app.email.verification-token-expiry-hours:24}") long verificationTokenExpiryHours,
            @Value("${app.email.reset-token-expiry-minutes:30}") long resetTokenExpiryMinutes,
            @Value("${app.email.api-url:}") String emailApiUrl,
            @Value("${app.email.api-secret:}") String emailApiSecret
    ) {
        this.frontendBaseUrl = frontendBaseUrl;
        this.deliveryService = new EmailDeliveryService(mailSender, fromEmail, emailApiUrl, emailApiSecret);
        this.templateService = new EmailTemplateService(verificationTokenExpiryHours, resetTokenExpiryMinutes);
    }

    public void sendVerificationEmail(String toEmail, String userName, String verificationToken) {
        String verificationUrl = frontendBaseUrl + "/verify-email";
        deliveryService.sendEmail(toEmail, "Verify your Spice Route account",
                templateService.buildVerificationEmailHtml(userName, verificationUrl, verificationToken),
                templateService.buildVerificationEmailText(userName, verificationUrl, verificationToken));
    }

    public void sendPasswordResetEmail(String toEmail, String userName, String resetToken) {
        String resetUrl = frontendBaseUrl + "/reset-password";
        deliveryService.sendEmail(toEmail, "Reset your Spice Route password",
                templateService.buildPasswordResetEmailHtml(userName, resetUrl, resetToken),
                templateService.buildPasswordResetEmailText(userName, resetUrl, resetToken));
    }

    public static class EmailSendException extends RuntimeException {
        public EmailSendException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
