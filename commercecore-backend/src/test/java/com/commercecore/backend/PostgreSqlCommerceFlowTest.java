package com.commercecore.backend;

import com.commercecore.backend.config.DemoCatalogSeeder;
import com.commercecore.backend.repository.ProductRepository;
import com.commercecore.backend.service.TransactionalEmailSender;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=${TEST_DB_URL}",
        "spring.datasource.username=${TEST_DB_USERNAME}",
        "spring.datasource.password=${TEST_DB_PASSWORD}",
        "app.jwt.secret=dGVzdC1vbmx5LWtleS1mb3ItY29tbWVyY2Vjb3JlLWp3dA==",
        "app.admin.email=admin@example.test",
        "app.admin.password=FixturePass123",
        "app.email.from=sender@example.test",
        "app.frontend.base-url=https://shop.example.test",
        "app.cors.allowed-origins=https://shop.example.test",
        "app.demo-catalog.enabled=true"
})
@ActiveProfiles("prod")
class PostgreSqlCommerceFlowTest {
    private static final String CUSTOMER = "buyer@example.test";
    private static final String PASSWORD = "FixturePass123";

    @LocalServerPort private int port;
    @Autowired private TestRestTemplate http;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ProductRepository products;
    @Autowired private DemoCatalogSeeder demoCatalogSeeder;
    @MockBean private TransactionalEmailSender emailSender;

    @Test
    void productionCatalogAndCustomerOrderLifecycle() throws Exception {
        HttpClient browser = HttpClient.newHttpClient();
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory(browser));
        assertThat(call(GET, "/actuator/health", null, null, 200).path("status").asText()).isEqualTo("UP");
        call(GET, "/v3/api-docs", null, null, 404);
        assertThat(count("SELECT count(*) FROM products WHERE sku LIKE 'DEMO-%'")).isEqualTo(4);
        demoCatalogSeeder.run();
        assertThat(count("SELECT count(*) FROM products WHERE sku LIKE 'DEMO-%'")).isEqualTo(4);
        assertThat(call(GET, "/categories", null, null, 200).path("data").isArray()).isTrue();
        JsonNode product = call(GET, "/products/slug/studio-wireless-headphones", null, null, 200).path("data");
        long productId = product.path("id").asLong();
        long stock = stock(productId);
        assertThat(products.existsBySkuIgnoreCase("demo-aud-001")).isTrue();

        call(GET, "/cart", null, null, 401);
        Map<String, String> credentials = Map.of("email", CUSTOMER, "password", PASSWORD);
        call(POST, "/auth/register", null,
                Map.of("email", CUSTOMER, "password", PASSWORD, "firstName", "Test", "lastName", "Buyer"), 201);
        call(POST, "/auth/register", null,
                Map.of("email", "BUYER@example.test", "password", PASSWORD, "firstName", "Test", "lastName", "Buyer"), 409);
        call(POST, "/auth/login", null, credentials, 403);
        String verification = jdbc.queryForObject(
                "SELECT email_verification_token FROM users WHERE email = ?", String.class, CUSTOMER);
        verify(emailSender, timeout(5000)).send(anyString(), eq(CUSTOMER), anyString(),
                contains("https://shop.example.test/verify-email?token=" + verification));
        call(POST, "/auth/verify-email?token=" + verification, null, null, 200);
        JsonNode login = call(POST, "/auth/login", null, credentials, 200).path("data");
        String customerToken = login.path("accessToken").asText();
        String refreshToken = login.path("refreshToken").asText();
        String adminToken = call(POST, "/auth/login", null,
                Map.of("email", "admin@example.test", "password", PASSWORD), 200).path("data").path("accessToken").asText();
        call(GET, "/admin/orders", customerToken, null, 403);

        var allowed = browser.send(preflight("https://shop.example.test"), HttpResponse.BodyHandlers.discarding());
        assertThat(allowed.statusCode()).isEqualTo(200);
        assertThat(allowed.headers().firstValue("Access-Control-Allow-Origin")).contains("https://shop.example.test");
        var rejected = browser.send(preflight("https://unlisted.example.test"), HttpResponse.BodyHandlers.discarding());
        assertThat(rejected.statusCode()).isEqualTo(403);

        assertThat(call(POST, "/wishlist/items", customerToken, Map.of("productId", productId), 200)
                .path("data").path("items").size()).isEqualTo(1);
        addToCart(customerToken, productId);
        long address = call(POST, "/addresses", customerToken, Map.of(
                "fullName", "Test Buyer", "phoneNumber", "9876543210", "addressLine1", "1 Test Road",
                "city", "Pune", "state", "Maharashtra", "postalCode", "411001", "country", "India",
                "addressType", "SHIPPING"), 201).path("data").path("id").asLong();

        long ordersBefore = count("SELECT count(*) FROM orders");
        long paymentsBefore = count("SELECT count(*) FROM payments");
        checkout(customerToken, address, "INVALID", 400);
        assertThat(stock(productId)).isEqualTo(stock);
        assertThat(count("SELECT count(*) FROM orders")).isEqualTo(ordersBefore);
        assertThat(count("SELECT count(*) FROM payments")).isEqualTo(paymentsBefore);
        assertThat(call(GET, "/cart", customerToken, null, 200)
                .path("data").path("totalItems").asInt()).isEqualTo(1);

        JsonNode paid = checkout(customerToken, address, "UPI", 201);
        assertThat(paid.path("payment").path("status").asText()).isEqualTo("SUCCESS");
        assertThat(paid.path("payment").path("amount").decimalValue())
                .isEqualByComparingTo(paid.path("grandTotal").decimalValue());
        assertThat(stock(productId)).isEqualTo(stock - 1);
        assertThat(call(GET, "/orders", customerToken, null, 200)
                .path("data").path("content").size()).isEqualTo(1);
        call(GET, "/admin/analytics/dashboard", adminToken, null, 200);
        String cancel = "/orders/" + paid.path("id").asLong() + "/cancel";
        for (int repeat = 0; repeat < 2; repeat++) {
            JsonNode cancelled = call(POST, cancel, customerToken, Map.of("reason", "Test cancellation"), 200).path("data");
            assertThat(cancelled.path("status").asText()).isEqualTo("CANCELLED");
            assertThat(cancelled.path("payment").path("status").asText()).isEqualTo("REFUNDED");
            assertThat(stock(productId)).isEqualTo(stock);
        }

        addToCart(customerToken, productId);
        JsonNode cod = checkout(customerToken, address, "COD", 201);
        assertThat(cod.path("payment").path("status").asText()).isEqualTo("PENDING");
        String status = "/admin/orders/" + cod.path("id").asLong() + "/status";
        call(PUT, status, adminToken, Map.of("status", "DELIVERED"), 400);
        for (String next : new String[]{"CONFIRMED", "PACKED", "SHIPPED", "DELIVERED"}) {
            JsonNode order = call(PUT, status, adminToken, Map.of("status", next), 200).path("data");
            assertThat(order.path("status").asText()).isEqualTo(next);
        }
        assertThat(count("SELECT count(*) FROM payments WHERE order_id = ? AND status = 'SUCCESS'",
                cod.path("id").asLong())).isEqualTo(1);

        call(POST, "/auth/forgot-password", null, Map.of("email", CUSTOMER), 200);
        String reset = jdbc.queryForObject("SELECT reset_password_token FROM users WHERE email = ?", String.class, CUSTOMER);
        verify(emailSender, timeout(5000)).send(anyString(), eq(CUSTOMER), anyString(),
                contains("https://shop.example.test/reset-password?token=" + reset));
        call(POST, "/auth/reset-password", null, Map.of("token", reset, "newPassword", "NewFixture456"), 200);
        call(POST, "/auth/refresh-token", null, Map.of("refreshToken", refreshToken), 401);
        call(POST, "/auth/login", null, Map.of("email", CUSTOMER, "password", "NewFixture456"), 200);
    }

    private JsonNode checkout(String token, long address, String paymentMethod, int status) {
        return call(POST, "/orders/checkout", token, Map.of(
                "shippingAddressId", address, "billingAddressId", address, "paymentMethod", paymentMethod), status)
                .path("data");
    }

    private void addToCart(String token, long productId) {
        call(POST, "/cart/items", token, Map.of("productId", productId, "quantity", 1), 200);
    }

    private long stock(long productId) {
        return count("SELECT stock_quantity FROM products WHERE id = ?", productId);
    }

    private long count(String query, Object... args) {
        return jdbc.queryForObject(query, Long.class, args);
    }

    private HttpRequest preflight(String origin) {
        return HttpRequest.newBuilder(URI.create(url("/cart")))
                .header("Origin", origin)
                .header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers", "Authorization")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .build();
    }

    private String url(String path) {
        return "http://127.0.0.1:" + port + "/api" + path;
    }

    private JsonNode call(HttpMethod method, String path, String token, Object data, int status) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        var result = http.exchange(url(path), method, new HttpEntity<>(data, headers), JsonNode.class);
        assertThat(result.getStatusCode().value()).as("%s %s", method, path).isEqualTo(status);
        return result.getBody();
    }
}
