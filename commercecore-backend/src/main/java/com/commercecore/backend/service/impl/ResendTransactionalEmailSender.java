package com.commercecore.backend.service.impl;

import com.commercecore.backend.service.TransactionalEmailSender;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;

@Component
@ConditionalOnProperty(prefix = "app.email", name = "provider", havingValue = "resend")
public class ResendTransactionalEmailSender implements TransactionalEmailSender {

    private final RestClient restClient;
    private final String apiKey;
    private final String fromAddress;

    public ResendTransactionalEmailSender(
            RestClient.Builder restClientBuilder,
            @Value("${RESEND_API_KEY}") String apiKey,
            @Value("${app.email.from}") String fromAddress) {
        this.restClient = restClientBuilder.baseUrl("https://api.resend.com").build();
        this.apiKey = apiKey;
        this.fromAddress = fromAddress;
    }

    @Override
    public void send(String from, String to, String subject, String html) {
        restClient.post()
                .uri("/emails")
                .header("Authorization", "Bearer " + apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ResendEmailRequest(
                        from != null && !from.isBlank() ? from : fromAddress,
                        List.of(to),
                        subject,
                        html))
                .retrieve()
                .toBodilessEntity();
    }

    private record ResendEmailRequest(String from, List<String> to, String subject, String html) {
    }
}
