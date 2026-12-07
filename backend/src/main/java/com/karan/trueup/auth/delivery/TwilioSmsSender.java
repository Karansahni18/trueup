package com.karan.trueup.auth.delivery;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

/** Twilio, for numbers outside India. */
public class TwilioSmsSender implements SmsSender {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final URI messagesUrl;
    private final String authorization;
    private final String from;
    private final String appHost;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();

    public TwilioSmsSender(String accountSid, String authToken, String from, String appHost) {
        this.messagesUrl = URI.create("https://api.twilio.com/2010-04-01/Accounts/"
                + URLEncoder.encode(accountSid, StandardCharsets.UTF_8) + "/Messages.json");
        this.authorization = "Basic " + Base64.getEncoder()
                .encodeToString((accountSid + ":" + authToken).getBytes(StandardCharsets.UTF_8));
        this.from = from;
        this.appHost = appHost;
    }

    @Override
    public void sendCode(String phone, String code, int validMinutes) {
        // The last line lets phones offer to fill the code in for this site only (the WebOTP format).
        String text = "Your TrueUp code is " + code + ". It is valid for " + validMinutes
                + " minutes. Never share it with anyone.\n\n@" + appHost + " #" + code;
        // A sender starting with MG is a Twilio Messaging Service, anything else is a phone number.
        String sender = from.startsWith("MG") ? "MessagingServiceSid" : "From";
        String form = "To=" + encode(phone) + "&" + sender + "=" + encode(from) + "&Body=" + encode(text);
        try {
            HttpRequest request = HttpRequest.newBuilder(messagesUrl)
                    .timeout(TIMEOUT)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .header("Authorization", authorization)
                    .POST(HttpRequest.BodyPublishers.ofString(form))
                    .build();
            HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() / 100 != 2) {
                throw new DeliveryException("Twilio refused the message (status " + response.statusCode() + ")");
            }
        } catch (IOException ex) {
            throw new DeliveryException("Twilio could not be reached", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new DeliveryException("Interrupted while sending the SMS", ex);
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
