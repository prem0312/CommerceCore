package com.commercecore.backend.service;

import com.commercecore.backend.service.impl.ResendTransactionalEmailSender;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.http.HttpStatus.CREATED;

class ResendTransactionalEmailSenderTest {

    @Test
    void sendsHtmlEmailThroughResendApi() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        ResendTransactionalEmailSender sender = new ResendTransactionalEmailSender(
                builder, "test-api-key", "Commerce Core <noreply@example.test>");

        server.expect(requestTo("https://api.resend.com/emails"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer test-api-key"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                        {
                          "from": "Commerce Core <noreply@example.test>",
                          "to": ["customer@example.test"],
                          "subject": "Verify account",
                          "html": "<p>Verify</p>"
                        }
                        """))
                .andRespond(withStatus(CREATED));

        sender.send(null, "customer@example.test", "Verify account", "<p>Verify</p>");

        server.verify();
    }
}
