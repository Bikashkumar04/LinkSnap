package com.bikash.LinkSnap.services;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.io.UnsupportedEncodingException;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {

    private final JavaMailSender mailSender;

    @Value("${backend.url}")
    private String backendUrl;

    @Value("${frontend.url}")
    private String frontendUrl;

    @Value("${mail.from}")
    private String fromEmail;

    public void sendVerificationEmail(
            String email,
            String token) {

        String verificationUrl =
                backendUrl + "/auth/verify?token=" + token;

        try {

            MimeMessage mimeMessage =
                    mailSender.createMimeMessage();

            MimeMessageHelper helper =
                    new MimeMessageHelper(
                            mimeMessage, true, "UTF-8"
                    );

            helper.setFrom(fromEmail, "LinkSnap");
            helper.setTo(email);
            helper.setSubject("Verify Your LinkSnap Account");

            String html = """
                    <!DOCTYPE html>
                    <html>
                    <body style="margin:0;padding:40px;background:#f4f6f8;font-family:Arial,sans-serif;">

                    <table align="center"
                           width="600"
                           cellpadding="0"
                           cellspacing="0"
                           style="background:white;border-radius:10px;padding:40px;">

                        <tr>
                            <td align="center">
                                <h1 style="color:#2563eb;">
                                    LinkSnap 🚀
                                </h1>
                            </td>
                        </tr>

                        <tr>
                            <td>

                                <h2>Hello,</h2>

                                <p>
                                    Welcome to <b>LinkSnap</b>.
                                </p>

                                <p>
                                    Thank you for creating your account.
                                    Click the button below to verify your email.
                                </p>

                                <div style="text-align:center;margin:40px 0;">

                                    <a href="%s"
                                       style="
                                       background:#2563eb;
                                       color:white;
                                       padding:14px 28px;
                                       border-radius:8px;
                                       text-decoration:none;
                                       font-size:16px;
                                       font-weight:bold;">

                                        Verify Email

                                    </a>

                                </div>

                                <p>
                                    If the button doesn't work,
                                    copy and paste the following link into your browser:
                                </p>

                                <p>
                                    <a href="%s">%s</a>
                                </p>

                                <hr>

                                <p>
                                    This verification link will expire in
                                    <b>24 hours</b>.
                                </p>

                                <p>
                                    If you didn't create this account,
                                    simply ignore this email.
                                </p>

                                <br>

                                <p>
                                    Regards,<br>
                                    <b>Team LinkSnap</b>
                                </p>

                            </td>
                        </tr>

                    </table>

                    </body>
                    </html>
                    """.formatted(
                    verificationUrl,
                    verificationUrl,
                    verificationUrl
            );

            helper.setText(html, true);

            mailSender.send(mimeMessage);

            log.info("Verification email sent successfully.");

        } catch (MessagingException |
                 MailException |
                 UnsupportedEncodingException e) {

            log.warn("Verification email delivery failed ({})", e.getClass().getSimpleName());

            throw new IllegalStateException(
                    "Failed to send verification email.", e
            );
        }
    }
    public void sendPasswordResetEmail(String email, String token) {
        String resetUrl = frontendUrl + "/reset-password#token=" + token;
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(fromEmail, "LinkSnap");
            helper.setTo(email);
            helper.setSubject("Reset your LinkSnap password");
            helper.setText("""
                    A password reset was requested for your LinkSnap account.

                    Open this link within 30 minutes to choose a new password:
                    %s

                    If you did not request a password reset, you can ignore this email.
                    """.formatted(resetUrl));
            mailSender.send(message);
        } catch (MessagingException | MailException | UnsupportedEncodingException e) {
            log.warn("Password reset email delivery failed ({})", e.getClass().getSimpleName());
            throw new IllegalStateException("Failed to send password reset email", e);
        }
    }
}
