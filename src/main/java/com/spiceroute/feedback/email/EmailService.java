
package com.spiceroute.feedback.email;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;

@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final JavaMailSender mailSender;
    private final String fromEmail;
    private final String frontendBaseUrl;
    private final long verificationTokenExpiryHours;
    private final long resetTokenExpiryMinutes;

    public EmailService(
            JavaMailSender mailSender,
            @Value("${spring.mail.username}") String fromEmail,
            @Value("${app.frontend-base-url}") String frontendBaseUrl,
            @Value("${app.email.verification-token-expiry-hours:24}") long verificationTokenExpiryHours,
            @Value("${app.email.reset-token-expiry-minutes:30}") long resetTokenExpiryMinutes
    ) {
        this.mailSender = mailSender;
        this.fromEmail = fromEmail;
        this.frontendBaseUrl = frontendBaseUrl;
        this.verificationTokenExpiryHours = verificationTokenExpiryHours;
        this.resetTokenExpiryMinutes = resetTokenExpiryMinutes;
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
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(fromEmail);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(textBody, htmlBody);
            mailSender.send(message);
            log.info("Email sent to {}", maskEmail(to));
        } catch (MailException | MessagingException ex) {
            log.error("Failed to send email to {}. Check SMTP host, port, username, password, and provider restrictions.", maskEmail(to), ex);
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

    private String buildVerificationEmailHtml(String userName, String verificationUrl) {
        return """
                <!DOCTYPE html>
                <html>
                <head>
                    <meta charset="utf-8">
                    <meta name="viewport" content="width=device-width, initial-scale=1.0">
                </head>
                <body style="font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; line-height: 1.6; color: #333; max-width: 600px; margin: 0 auto; padding: 20px;">
                    <div style="background: linear-gradient(135deg, #7A0E22 0%%, #A01530 100%%); padding: 30px; border-radius: 12px 12px 0 0; text-align: center;">
                        <h1 style="color: white; margin: 0; font-size: 28px;">Spice Route</h1>
                        <p style="color: #F5EDE8; margin: 10px 0 0; font-size: 14px;">Restaurant Feedback Platform</p>
                    </div>
                    <div style="background: #F5EDE8; padding: 30px; border-radius: 0 0 12px 12px; border: 1px solid #E8D5C4; border-top: none;">
                        <h2 style="color: #7A0E22; margin-top: 0;">Welcome to Spice Route, %s!</h2>
                        <p style="font-size: 16px;">Thank you for creating your restaurant account. To complete your registration and start collecting guest feedback, please verify your email address.</p>
                        <div style="text-align: center; margin: 30px 0;">
                            <a href="%s" style="background: #7A0E22; color: white; padding: 14px 28px; text-decoration: none; border-radius: 8px; font-weight: 600; display: inline-block; font-size: 16px;">Verify Email Address</a>
                        </div>
                        <p style="font-size: 14px; color: #666;">This link will expire in %d hours. If you didn't create this account, you can safely ignore this email.</p>
                        <hr style="border: none; border-top: 1px solid #E8D5C4; margin: 25px 0;">
                        <p style="font-size: 12px; color: #999; text-align: center;">If the button doesn't work, copy and paste this link into your browser:<br><span style="word-break: break-all;">%s</span></p>
                    </div>
                    <p style="font-size: 11px; color: #999; text-align: center; margin-top: 20px;">&copy; %d Spice Route. All rights reserved.</p>
                </body>
                </html>
                """.formatted(
                escapeHtml(userName),
                verificationUrl,
                verificationTokenExpiryHours,
                verificationUrl,
                java.time.Year.now().getValue()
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
        return """
                <!DOCTYPE html>
                <html>
                <head>
                    <meta charset="utf-8">
                    <meta name="viewport" content="width=device-width, initial-scale=1.0">
                </head>
                <body style="font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; line-height: 1.6; color: #333; max-width: 600px; margin: 0 auto; padding: 20px;">
                    <div style="background: linear-gradient(135deg, #7A0E22 0%%, #A01530 100%%); padding: 30px; border-radius: 12px 12px 0 0; text-align: center;">
                        <h1 style="color: white; margin: 0; font-size: 28px;">Spice Route</h1>
                        <p style="color: #F5EDE8; margin: 10px 0 0; font-size: 14px;">Restaurant Feedback Platform</p>
                    </div>
                    <div style="background: #F5EDE8; padding: 30px; border-radius: 0 0 12px 12px; border: 1px solid #E8D5C4; border-top: none;">
                        <h2 style="color: #7A0E22; margin-top: 0;">Reset your password, %s</h2>
                        <p style="font-size: 16px;">You requested to reset your password. Click the button below to create a new password.</p>
                        <div style="text-align: center; margin: 30px 0;">
                            <a href="%s" style="background: #7A0E22; color: white; padding: 14px 28px; text-decoration: none; border-radius: 8px; font-weight: 600; display: inline-block; font-size: 16px;">Reset Password</a>
                        </div>
                        <p style="font-size: 14px; color: #666;">This link will expire in %d minutes. If you didn't request a password reset, you can safely ignore this email.</p>
                        <hr style="border: none; border-top: 1px solid #E8D5C4; margin: 25px 0;">
                        <p style="font-size: 12px; color: #999; text-align: center;">If the button doesn't work, copy and paste this link into your browser:<br><span style="word-break: break-all;">%s</span></p>
                    </div>
                    <p style="font-size: 11px; color: #999; text-align: center; margin-top: 20px;">&copy; %d Spice Route. All rights reserved.</p>
                </body>
                </html>
                """.formatted(
                escapeHtml(userName),
                resetUrl,
                resetTokenExpiryMinutes,
                resetUrl,
                java.time.Year.now().getValue()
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
