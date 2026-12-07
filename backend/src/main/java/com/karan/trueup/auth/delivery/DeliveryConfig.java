package com.karan.trueup.auth.delivery;

import com.karan.trueup.auth.support.AuthProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import tools.jackson.databind.json.JsonMapper;

/** Picks how codes are sent from the configuration. With nothing configured, they go to the server log. */
@Configuration
public class DeliveryConfig {

    private static final Logger log = LoggerFactory.getLogger(DeliveryConfig.class);

    @Bean
    SmsSender smsSender(@Value("${trueup.sms.provider:log}") String provider,
                        @Value("${trueup.sms.msg91.auth-key:}") String msg91Key,
                        @Value("${trueup.sms.msg91.template-id:}") String msg91Template,
                        @Value("${trueup.sms.msg91.code-variable:otp}") String msg91Variable,
                        @Value("${trueup.sms.twilio.account-sid:}") String twilioSid,
                        @Value("${trueup.sms.twilio.auth-token:}") String twilioToken,
                        @Value("${trueup.sms.twilio.from:}") String twilioFrom,
                        AuthProperties properties,
                        JsonMapper jsonMapper) {
        boolean hasMsg91 = !msg91Key.isBlank() && !msg91Template.isBlank();
        boolean hasTwilio = !twilioSid.isBlank() && !twilioToken.isBlank() && !twilioFrom.isBlank();
        SmsSender msg91 = hasMsg91 ? new Msg91SmsSender(msg91Key, msg91Template, msg91Variable, jsonMapper) : null;
        SmsSender twilio = hasTwilio
                ? new TwilioSmsSender(twilioSid, twilioToken, twilioFrom, properties.host()) : null;

        SmsSender chosen = switch (provider.trim().toLowerCase()) {
            case "msg91" -> msg91;
            case "twilio" -> twilio;
            // India through MSG91, the rest of the world through Twilio.
            case "auto" -> msg91 != null && twilio != null ? new RoutingSmsSender(msg91, twilio)
                    : msg91 != null ? msg91 : twilio;
            default -> null;
        };
        if (chosen == null) {
            log.warn("No SMS provider is configured: phone codes are written to this log, not sent.");
            return new LogSmsSender();
        }
        return chosen;
    }

    @Bean
    EmailSender emailSender(@Value("${spring.mail.host:}") String host,
                            @Value("${trueup.mail.from:}") String from,
                            ObjectProvider<JavaMailSender> mailSender) {
        JavaMailSender sender = mailSender.getIfAvailable();
        if (host.isBlank() || from.isBlank() || sender == null) {
            log.warn("No email server is configured: email codes are written to this log, not sent.");
            return new LogEmailSender();
        }
        return new SmtpEmailSender(sender, from);
    }
}
