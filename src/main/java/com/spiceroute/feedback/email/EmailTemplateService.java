package com.spiceroute.feedback.email;

final class EmailTemplateService {
    private final long verificationTokenExpiryHours;
    private final long resetTokenExpiryMinutes;

    EmailTemplateService(long verificationTokenExpiryHours, long resetTokenExpiryMinutes) {
        this.verificationTokenExpiryHours = verificationTokenExpiryHours;
        this.resetTokenExpiryMinutes = resetTokenExpiryMinutes;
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

    String buildBrandedEmailHtml(
            String eyebrow,
            String heading,
            String greeting,
            String message,
            String buttonLabel,
            String actionUrl,
            String actionCode,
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
                                                <div style="margin:0 0 18px;padding:16px;background-color:#F5F8F3;border:1px solid #E7EEE3;border-radius:10px;text-align:center;">
                                                    <p style="margin:0 0 8px;color:#344334;font-size:13px;line-height:1.6;">Enter this one-time code on the SpiceRoute page:</p>
                                                    <div style="color:#171717;font-family:Consolas,Monaco,monospace;font-size:18px;font-weight:700;letter-spacing:1px;line-height:1.5;word-break:break-all;">%s</div>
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
                escapeHtml(actionCode),
                escapeHtml(expiryMessage),
                escapeHtml(safetyMessage),
                escapeHtml(actionUrl),
                escapeHtml(actionUrl),
                java.time.Year.now().getValue()
        );
    }

    String buildVerificationEmailHtml(String userName, String verificationUrl, String verificationCode) {
        return buildBrandedEmailHtml(
                "Email verification",
                "Welcome to SpiceRoute",
                "Hello " + (userName == null || userName.isBlank() ? "there" : userName) + ",",
                "Thanks for creating your restaurant account. Verify your email address to finish setting up your SpiceRoute workspace.",
                "Verify email address",
                verificationUrl,
                verificationCode,
                "This verification code will expire in " + verificationTokenExpiryHours + " hours.",
                "If you did not create a SpiceRoute account, you can safely ignore this email."
        );
    }

    String buildVerificationEmailText(String userName, String verificationUrl, String verificationCode) {
        return """
                Welcome to SpiceRoute, %s!

                Thank you for creating your restaurant account. To complete your registration, open the verification page and enter this one-time code:

                Verification code: %s
                Verification page: %s

                This code will expire in %d hours. If you didn't create this account, you can safely ignore this email.

                &copy; %d Spice Route. All rights reserved.
                """.formatted(
                userName == null || userName.isBlank() ? "there" : userName,
                verificationCode,
                verificationUrl,
                verificationTokenExpiryHours,
                java.time.Year.now().getValue()
        );
    }

    String buildPasswordResetEmailHtml(String userName, String resetUrl, String resetCode) {
        return buildBrandedEmailHtml(
                "Password reset",
                "Reset your password",
                "Hello " + (userName == null || userName.isBlank() ? "there" : userName) + ",",
                "We received a request to reset the password for your SpiceRoute account. Open the reset page and enter the one-time code below to choose a new password.",
                "Reset password",
                resetUrl,
                resetCode,
                "This password reset code will expire in " + resetTokenExpiryMinutes + " minutes.",
                "If you did not request this change, you can ignore this email. Your current password will remain unchanged."
        );
    }

    String buildPasswordResetEmailText(String userName, String resetUrl, String resetCode) {
        return """
                Reset your password, %s

                You requested to reset your password. Open the reset page and enter this one-time code to continue:

                Reset code: %s
                Reset page: %s

                This code will expire in %d minutes. If you didn't request a password reset, you can safely ignore this email.

                &copy; %d Spice Route. All rights reserved.
                """.formatted(
                userName == null || userName.isBlank() ? "there" : userName,
                resetCode,
                resetUrl,
                resetTokenExpiryMinutes,
                java.time.Year.now().getValue()
        );
    }


}
