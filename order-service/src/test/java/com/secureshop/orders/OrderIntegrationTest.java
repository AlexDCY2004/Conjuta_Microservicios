package com.secureshop.orders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.secureshop.orders.order.InventoryWorkflow;
import com.secureshop.orders.http.UpstreamClients;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:orders_test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.locations=classpath:db/migration",
        "integrations.inventory-token=integration-test-only-0000000000",
        "inventory.retry-scan-delay-ms=3600000"
})
@AutoConfigureMockMvc
class OrderIntegrationTest {
    private static final String ORDERS = "/api/v1/orders";
    private static final String REQUEST_ID = "X-Request-Id";
    private static final String CUSTOMER = "11111111-1111-4111-8111-111111111111";
    private static final String OTHER = "22222222-2222-4222-8222-222222222222";
    private static final String OPERATOR = "33333333-3333-4333-8333-333333333333";
    private static final String PRODUCT = "44444444-4444-4444-8444-444444444444";
    private static final String INACTIVE = "55555555-5555-4555-8555-555555555555";
    private static final String MISSING = "66666666-6666-4666-8666-666666666666";
    private static final ConcurrentLinkedQueue<String> PRODUCT_CALLS = new ConcurrentLinkedQueue<>();
    private static final Map<String, String> RESERVATIONS = new ConcurrentHashMap<>();
    private static final AtomicInteger LOST_RESERVE_CALLS = new AtomicInteger();
    private static final AtomicInteger LOST_RELEASE_CALLS = new AtomicInteger();
    private static final HttpServer UPSTREAM = startUpstream();

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired InventoryWorkflow inventory;
    @Autowired ApplicationContext context;
    @Autowired UpstreamClients upstreamClients;

    @BeforeEach
    void resetRateLimits() {
        var cache = (Cache<?, ?>) ReflectionTestUtils.getField(context.getBean("checkoutRateLimit"), "users");
        cache.invalidateAll();
        ((CircuitBreaker) ReflectionTestUtils.getField(upstreamClients, "userCircuit")).reset();
    }

    @DynamicPropertySource
    static void integrations(DynamicPropertyRegistry registry) {
        String baseUrl = "http://127.0.0.1:" + UPSTREAM.getAddress().getPort();
        registry.add("integrations.users-url", () -> baseUrl);
        registry.add("integrations.products-url", () -> baseUrl);
    }

    @AfterAll
    static void stopUpstream() {
        UPSTREAM.stop(0);
    }

    @Test
    void calculatesTotalsEnforcesOwnershipAndAuditsTransitions() throws Exception {
        String body = """
                {"items":[{"productId":"%s","quantity":2},{"productId":"%s","quantity":3}]}
                """.formatted(PRODUCT, PRODUCT);
        var created = mvc.perform(withToken(post(ORDERS), "customer-one")
                        .header(REQUEST_ID, "order-create-1")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string(REQUEST_ID, "order-create-1"))
                .andExpect(jsonPath("$.userId").value(CUSTOMER))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.inventoryStatus").value("RESERVED"))
                .andExpect(jsonPath("$.total").value(63.75))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].quantity").value(5))
                .andExpect(jsonPath("$.items[0].name").value("Producto de prueba"))
                .andReturn();
        String id = json.readTree(created.getResponse().getContentAsByteArray()).get("id").asText();
        String detail = ORDERS + "/" + id;
        assertThat(PRODUCT_CALLS).contains("Bearer customer-one/order-create-1");

        mvc.perform(withToken(get(detail), "customer-two")).andExpect(status().isNotFound());
        mvc.perform(withToken(post(detail + "/cancel"), "customer-two")).andExpect(status().isNotFound());
        mvc.perform(withToken(get(ORDERS), "customer-two")).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(withToken(get(detail), "operator")).andExpect(status().isOk());
        mvc.perform(changeStatus(detail, "customer-one", "CONFIRMED")).andExpect(status().isForbidden());
        mvc.perform(changeStatus(detail, "operator", "COMPLETED")).andExpect(status().isConflict());
        mvc.perform(changeStatus(detail, "operator", "CONFIRMED").header(REQUEST_ID, "order-confirm-1"))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
        mvc.perform(withToken(post(detail + "/cancel"), "customer-one").header(REQUEST_ID, "order-cancel-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.inventoryStatus").value("RELEASED"));
        mvc.perform(changeStatus(detail, "operator", "COMPLETED")).andExpect(status().isConflict());

        assertThat(db.queryForList("""
                SELECT request_id FROM order_audit WHERE order_id = ? ORDER BY created_at
                """, String.class, id)).containsExactly("order-create-1", "order-confirm-1", "order-cancel-1");
        assertThat(db.queryForObject("SELECT actor_id FROM order_audit WHERE request_id = ?",
                String.class, "order-confirm-1")).isEqualTo(OPERATOR);
    }

    @Test
    void reconcilesStockAfterAnInterruptedReservationAndRelease() throws Exception {
        var created = mvc.perform(orderRequest(items(PRODUCT, 3)).header(REQUEST_ID, "lost-reserve"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.inventoryStatus").value("RESERVING"))
                .andReturn();
        String id = json.readTree(created.getResponse().getContentAsByteArray()).get("id").asText();
        assertThat(RESERVATIONS.get(id)).isEqualTo("RESERVED");
        String detail = ORDERS + "/" + id;
        mvc.perform(changeStatus(detail, "operator", "CONFIRMED")).andExpect(status().isConflict());
        makeRetryDue(id);
        inventory.retryPending();
        mvc.perform(withToken(get(detail), "customer-one"))
                .andExpect(jsonPath("$.inventoryStatus").value("RESERVED"));
        assertThat(LOST_RESERVE_CALLS.get()).isEqualTo(2);

        mvc.perform(withToken(post(detail + "/cancel"), "customer-one").header(REQUEST_ID, "lost-release"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.inventoryStatus").value("RELEASING"));
        assertThat(RESERVATIONS.get(id)).isEqualTo("RELEASED");
        makeRetryDue(id);
        inventory.retryPending();
        mvc.perform(withToken(get(detail), "customer-one"))
                .andExpect(jsonPath("$.inventoryStatus").value("RELEASED"));
        assertThat(LOST_RELEASE_CALLS.get()).isEqualTo(2);
    }

    @Test
    void recordsAnOrderCancelledWhenTheCatalogRejectsTheReservation() throws Exception {
        var result = mvc.perform(orderRequest(items(PRODUCT, 1)).header(REQUEST_ID, "no-stock-at-reserve"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.inventoryStatus").value("REJECTED"))
                .andReturn();
        String id = json.readTree(result.getResponse().getContentAsByteArray()).get("id").asText();
        assertThat(db.queryForList("SELECT event FROM order_audit WHERE order_id = ? ORDER BY created_at",
                String.class, id)).containsExactly("ORDER_CREATED", "ORDER_CANCELLED");
    }

    private void makeRetryDue(String orderId) {
        db.update("UPDATE orders SET inventory_retry_at = ? WHERE id = ?",
                LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1), orderId);
    }

    @Test
    void limitsCheckoutAttemptsPerAccount() throws Exception {
        for (int attempt = 0; attempt < 5; attempt++) {
            mvc.perform(orderRequest(items(MISSING, 1))).andExpect(status().isUnprocessableEntity());
        }
        mvc.perform(orderRequest(items(MISSING, 1)))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
        mvc.perform(withToken(post(ORDERS), "customer-two").contentType(MediaType.APPLICATION_JSON)
                        .content(items(MISSING, 1)))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void opensTheAuthenticationCircuitAfterRepeatedUpstreamFailures() throws Exception {
        for (int attempt = 0; attempt < 5; attempt++) {
            mvc.perform(withToken(get(ORDERS), "upstream-down"))
                    .andExpect(status().isServiceUnavailable());
        }
        var circuit = (CircuitBreaker) ReflectionTestUtils.getField(upstreamClients, "userCircuit");
        assertThat(circuit.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        mvc.perform(withToken(get(ORDERS), "customer-one")).andExpect(status().isServiceUnavailable());
        assertThat(circuit.getMetrics().getNumberOfNotPermittedCalls()).isEqualTo(1);
    }

    @Test
    void rejectsInvalidTokensClientSuppliedFieldsAndUnavailableProducts() throws Exception {
        mvc.perform(get(ORDERS)).andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
        mvc.perform(withToken(get(ORDERS), "expired")).andExpect(status().isUnauthorized());
        mvc.perform(withToken(get(ORDERS), "upstream-down")).andExpect(status().isServiceUnavailable());
        mvc.perform(withToken(get(ORDERS).param("size", "51"), "customer-one")).andExpect(status().isBadRequest());
        mvc.perform(withToken(get(ORDERS).param("page", "2147483647"), "customer-one"))
                .andExpect(status().isBadRequest());

        String fakePrice = """
                {"items":[{"productId":"%s","quantity":2,"unitPrice":0.01}],"userId":"%s"}
                """.formatted(PRODUCT, OTHER);
        mvc.perform(orderRequest(fakePrice)).andExpect(status().isBadRequest());
        mvc.perform(orderRequest("""
                {"items":[{"productId":"%s","quantity":1.5}]}
                """.formatted(PRODUCT))).andExpect(status().isBadRequest());
        mvc.perform(orderRequest("""
                {"items":[{"productId":"%s","quantity":99},{"productId":"%s","quantity":2}]}
                """.formatted(PRODUCT, PRODUCT))).andExpect(status().isBadRequest());
        mvc.perform(orderRequest(items(INACTIVE, 1))).andExpect(status().isUnprocessableEntity());
        mvc.perform(orderRequest(items(MISSING, 1))).andExpect(status().isUnprocessableEntity());
        mvc.perform(orderRequest(items(PRODUCT, 11))).andExpect(status().isConflict());
        mvc.perform(withToken(get(ORDERS), "customer-one").header(REQUEST_ID, "invalid value"))
                .andExpect(header().exists(REQUEST_ID))
                .andExpect(result -> assertThat(result.getResponse().getHeader(REQUEST_ID))
                        .matches("[0-9a-f-]{36}"));
    }

    @Test
    void rollsBackOrderAndItemsWhenAuditCannotBeInserted() {
        int ordersBefore = count("orders");
        int itemsBefore = count("order_items");
        db.execute("""
                ALTER TABLE order_audit ADD CONSTRAINT ck_test_reject_audit CHECK (request_id <> 'force-audit-abort')
                """);
        try {
            assertThatThrownBy(() -> mvc.perform(orderRequest(items(PRODUCT, 1)).header(REQUEST_ID, "force-audit-abort")))
                    .hasRootCauseInstanceOf(SQLException.class)
                    .hasStackTraceContaining("CK_TEST_REJECT_AUDIT");
            assertThat(count("orders")).isEqualTo(ordersBefore);
            assertThat(count("order_items")).isEqualTo(itemsBefore);
        } finally {
            db.execute("ALTER TABLE order_audit DROP CONSTRAINT ck_test_reject_audit");
        }
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private static MockHttpServletRequestBuilder changeStatus(String detail, String token, String value) {
        return withToken(patch(detail + "/status"), token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"" + value + "\"}");
    }

    private static MockHttpServletRequestBuilder orderRequest(String body) {
        return withToken(post(ORDERS), "customer-one").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder request, String token) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private static String items(String product, int quantity) {
        return "{\"items\":[{\"productId\":\"%s\",\"quantity\":%d}]}".formatted(product, quantity);
    }

    private static HttpServer startUpstream() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api/v1/auth/me", exchange -> {
                String token = exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION);
                switch (token) {
                    case "Bearer customer-one" -> profile(exchange, CUSTOMER, "cliente");
                    case "Bearer customer-two" -> profile(exchange, OTHER, "cliente");
                    case "Bearer operator" -> profile(exchange, OPERATOR, "operador");
                    case "Bearer upstream-down" -> respond(exchange, 503, "{}");
                    default -> respond(exchange, 401, "{}");
                }
            });
            server.createContext("/api/v1/products/", exchange -> {
                String token = exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION);
                if (!List.of("Bearer customer-one", "Bearer customer-two").contains(token)) {
                    respond(exchange, 401, "{}");
                    return;
                }
                PRODUCT_CALLS.add(token + "/" + exchange.getRequestHeaders().getFirst(REQUEST_ID));
                String id = exchange.getRequestURI().getPath().substring("/api/v1/products/".length());
                if (id.equals(MISSING)) {
                    respond(exchange, 404, "{}");
                } else {
                    respond(exchange, 200, """
                            {"id":"%s","sku":"TEST","nombre":"Producto de prueba","precio_venta":"12.75","stock":10,"estado":%s}
                            """.formatted(id, !id.equals(INACTIVE)));
                }
            });
            server.createContext("/api/v1/internal/stock-reservations/", exchange -> {
                if (!"integration-test-only-0000000000".equals(
                        exchange.getRequestHeaders().getFirst("X-Order-Inventory-Token"))) {
                    respond(exchange, 403, "{}");
                    return;
                }
                String requestId = exchange.getRequestHeaders().getFirst(REQUEST_ID);
                String[] path = exchange.getRequestURI().getPath().split("/");
                String id = path[5];
                if (exchange.getRequestMethod().equals("PUT")) {
                    if ("no-stock-at-reserve".equals(requestId)) {
                        respond(exchange, 409, "{}");
                        return;
                    }
                    RESERVATIONS.putIfAbsent(id, "RESERVED");
                    if ("lost-reserve".equals(requestId) && LOST_RESERVE_CALLS.incrementAndGet() == 1) {
                        respond(exchange, 503, "{}");
                        return;
                    }
                } else {
                    RESERVATIONS.put(id, "RELEASED");
                    if ("lost-release".equals(requestId) && LOST_RELEASE_CALLS.incrementAndGet() == 1) {
                        respond(exchange, 503, "{}");
                        return;
                    }
                }
                exchange.sendResponseHeaders(204, -1);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private static void profile(HttpExchange exchange, String id, String role) throws IOException {
        respond(exchange, 200, """
                {"userId":"%s","roles":["%s"],"email":"fixture@example.test"}
                """.formatted(id, role));
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var response = exchange.getResponseBody()) {
            response.write(bytes);
        }
    }
}
