package com.karan.trueup.auth.delivery;

import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * MSG91, the usual choice for India. Indian operators only deliver text that matches a template
 * registered on the DLT platform, so the message itself lives in MSG91 (the "flow" template)
 * and this class sends only the code that fills it in.
 */
public class Msg91SmsSender implements SmsSender {

    private static final URI FLOW_URL = URI.create("https://control.msg91.com/api/v5/flow");
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final String authKey;
    private final String templateId;
    private final String codeVariable;
    private final JsonMapper jsonMapper;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();

    public Msg91SmsSender(String authKey, String templateId, String codeVariable, JsonMapper jsonMapper) {
        this.authKey = authKey;
        this.templateId = templateId;
        this.codeVariable = codeVariable;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public void sendCode(String phone, String code, int validMinutes) {
        // MSG91 wants the number with its country code and no plus sign.
        Map<String, Object> body = Map.of(
                "template_id", templateId,
                "short_url", "0",
                "recipients", List.of(Map.of("mobiles", phone.substring(1), codeVariable, code)));
        try {
            HttpRequest request = HttpRequest.newBuilder(FLOW_URL)
                    .timeout(TIMEOUT)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("authkey", authKey)
                    .POST(HttpRequest.BodyPublishers.ofString(jsonMapper.writeValueAsString(body)))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            // MSG91 can answer 200 with {"type":"error"}, so both are checked. The body is not logged.
            if (response.statusCode() / 100 != 2 || response.body().contains("\"error\"")) {
                throw new DeliveryException("MSG91 refused the message (status " + response.statusCode() + ")");
            }
        } catch (IOException ex) {
            throw new DeliveryException("MSG91 could not be reached", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new DeliveryException("Interrupted while sending the SMS", ex);
        }
    }
}
