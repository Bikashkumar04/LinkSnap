package com.bikash.LinkSnap.services;

import jakarta.mail.MessagingException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.UnsupportedEncodingException;

@Slf4j
@Service
public class EmailService {

    private final JavaMailSender mailSender;
    private final String backendUrl;
    private final String frontendUrl;
    private final String fromEmail;
    private final BrevoEmailClient brevo;

    @Autowired
    public EmailService(JavaMailSender mailSender,
                        @Value("${backend.url}") String backendUrl,
                        @Value("${frontend.url}") String frontendUrl,
                        @Value("${mail.from}") String fromEmail,
                        @Value("${mail.transport}") String transport,
                        @Value("${mail.brevo-api-key}") String apiKey) {
        this(mailSender, backendUrl, frontendUrl, fromEmail, switch (transport) {
            case "smtp" -> null;
            case "brevo" -> {
                if (fromEmail.isBlank()) {
                    throw new IllegalArgumentException("MAIL_FROM is required when MAIL_TRANSPORT is brevo.");
                }
                yield new BrevoEmailClient(apiKey);
            }
            default -> throw new IllegalArgumentException("MAIL_TRANSPORT must be smtp or brevo.");
        });
    }

    EmailService(JavaMailSender mailSender, String backendUrl, String frontendUrl,
                 String fromEmail, BrevoEmailClient brevo) {
        this.mailSender = mailSender;
        this.backendUrl = backendUrl;
        this.frontendUrl = frontendUrl;
        this.fromEmail = fromEmail;
        this.brevo = brevo;
    }

    public void sendVerificationEmail(String email, String token) {
        String verificationUrl = HtmlUtils.htmlEscape(UriComponentsBuilder.fromUriString(backendUrl)
                .pathSegment("auth", "verify").queryParam("token", "{token}")
                .encode().buildAndExpand(token).toUriString());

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
        send(email, "Verify Your LinkSnap Account", html, true);
    }

    public void sendPasswordResetEmail(String email, String token) {
        String resetUrl = UriComponentsBuilder.fromUriString(frontendUrl)
                .pathSegment("reset-password").fragment("token={token}")
                .encode().buildAndExpand(token).toUriString();
        String text = """
                A password reset was requested for your LinkSnap account.

                Open this link within 30 minutes to choose a new password:
                %s

                If you did not request a password reset, you can ignore this email.
                """.formatted(resetUrl);
        send(email, "Reset your LinkSnap password", text, false);
    }

    private void send(String email, String subject, String content, boolean html) {
        if (brevo != null) {
            brevo.send(fromEmail, email, subject, content, html);
            return;
        }

        try {
            var message = mailSender.createMimeMessage();
            var helper = new MimeMessageHelper(message, html, "UTF-8");
            helper.setFrom(fromEmail, "LinkSnap");
            helper.setTo(email);
            helper.setSubject(subject);
            helper.setText(content, html);
            mailSender.send(message);
        } catch (MessagingException | MailException | UnsupportedEncodingException e) {
            log.warn("SMTP email delivery failed ({})", e.getClass().getSimpleName());
            throw new IllegalStateException("Email delivery failed.");
        }
    }
}
