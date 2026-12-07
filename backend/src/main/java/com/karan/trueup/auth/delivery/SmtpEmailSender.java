package com.karan.trueup.auth.delivery;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import java.nio.charset.StandardCharsets;

/** Sends the code through any SMTP server (Amazon SES, Zoho, Gmail, Postmark and so on). */
public class SmtpEmailSender implements EmailSender {

    private final JavaMailSender mailSender;
    private final String from;

    public SmtpEmailSender(JavaMailSender mailSender, String from) {
        this.mailSender = mailSender;
        this.from = from;
    }

    @Override
    public void sendCode(String email, String code, int validMinutes) {
        // The code is the only thing in this message that changes, and it is digits only, so nothing
        // a person typed can end up inside the HTML.
        String text = "Your TrueUp code is " + code + "\n\nIt is valid for " + validMinutes + " minutes. "
                + "If you didn't ask for it, you can ignore this email: nobody can get in without the code.\n\n"
                + "TrueUp will never ask you to share this code.";
        String html = "<div style=\"font-family:system-ui,Segoe UI,Arial,sans-serif;max-width:440px;margin:0 auto;"
                + "padding:24px;color:#14171f\">"
                + "<p style=\"font-size:15px;margin:0 0 16px\">Your TrueUp code is</p>"
                + "<p style=\"font-size:34px;font-weight:700;letter-spacing:8px;margin:0 0 16px\">" + code + "</p>"
                + "<p style=\"font-size:14px;color:#5b6472;margin:0 0 8px\">It is valid for " + validMinutes
                + " minutes. If you didn't ask for it, you can ignore this email: nobody can get in without"
                + " the code.</p>"
                + "<p style=\"font-size:14px;color:#5b6472;margin:0\">TrueUp will never ask you to share this"
                + " code.</p></div>";
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(from);
            helper.setTo(email);
            helper.setSubject(code + " is your TrueUp code");
            helper.setText(text, html);
            mailSender.send(message);
        } catch (MessagingException | MailException ex) {
            throw new DeliveryException("The email could not be sent", ex);
        }
    }
}
