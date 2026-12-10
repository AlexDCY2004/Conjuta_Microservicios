package com.secureshop.orders.http;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@Component
public class UpstreamClients {
    private static final BigDecimal MAX_PRICE_EXCLUSIVE = new BigDecimal("100000000");
    private final RestClient users;
    private final RestClient products;
    private final String inventoryToken;
    private final CircuitBreaker userCircuit = circuit("users");
    private final CircuitBreaker productCircuit = circuit("products");

    UpstreamClients(RestClient.Builder builder,
                    @Value("${integrations.users-url}") String usersUrl,
                    @Value("${integrations.products-url}") String productsUrl,
                    @Value("${integrations.inventory-token}") String inventoryToken) {
        if (!inventoryToken.matches("[A-Za-z0-9._-]{32,128}")) {
            throw new IllegalArgumentException("ORDER_INVENTORY_TOKEN debe tener entre 32 y 128 caracteres seguros");
        }
        this.inventoryToken = inventoryToken;
        var http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(3));
        users = builder.clone().requestFactory(factory).baseUrl(usersUrl).build();
        products = builder.clone().requestFactory(factory).baseUrl(productsUrl).build();
    }

    Actor authenticate(String authorization) {
        Profile profile = protectedCall(userCircuit, () -> get(users, "/api/v1/auth/me", authorization, Profile.class));
        if (profile.userId() == null || profile.roles() == null || profile.roles().stream().anyMatch(Objects::isNull)) {
            throw unavailable();
        }
        Set<String> roles = profile.roles().stream()
                .map(role -> role.strip().toUpperCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
        return new Actor(profile.userId(), roles);
    }

    public Product product(UUID id, String authorization) {
        Product product = protectedCall(productCircuit,
                () -> get(products, "/api/v1/products/{id}", authorization, Product.class, id));
        if (!id.equals(product.id()) || product.active() == null || product.stock() == null
                || product.stock() < 0 || product.name() == null || product.name().length() > 150
                || product.sku() == null || product.sku().length() > 50
                || product.price() == null || product.price().signum() < 0
                || product.price().compareTo(MAX_PRICE_EXCLUSIVE) >= 0
                || product.price().stripTrailingZeros().scale() > 2) {
            throw unavailable();
        }
        return product;
    }

    public boolean reserveInventory(UUID orderId, UUID actorId, String requestId, List<StockItem> items) {
        return protectedCall(productCircuit, () -> sendInventory(HttpMethod.PUT,
                "/api/v1/internal/stock-reservations/{id}", orderId, requestId, new ReserveStock(actorId, items)));
    }

    public void releaseInventory(UUID orderId, UUID actorId, String requestId) {
        protectedCall(productCircuit, () -> sendInventory(HttpMethod.POST,
                "/api/v1/internal/stock-reservations/{id}/release", orderId, requestId, new ReleaseStock(actorId)));
    }

    private static CircuitBreaker circuit(String name) {
        return CircuitBreaker.of(name, CircuitBreakerConfig.custom()
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(10))
                .ignoreException(error -> error instanceof ResponseStatusException status
                        && status.getStatusCode().is4xxClientError())
                .build());
    }

    private static <T> T protectedCall(CircuitBreaker circuit, Supplier<T> call) {
        try {
            return circuit.executeSupplier(call);
        } catch (CallNotPermittedException exception) {
            throw unavailable();
        }
    }

    private boolean sendInventory(HttpMethod method, String path, UUID id, String requestId, Object body) {
        try {
            var response = products.method(method).uri(path, id)
                    .header("X-Order-Inventory-Token", inventoryToken)
                    .header(RequestIds.HEADER, requestId)
                    .body(body)
                    .retrieve().toBodilessEntity();
            if (response.getStatusCode().value() != 204) {
                throw unavailable();
            }
            return true;
        } catch (RestClientResponseException exception) {
            if (method == HttpMethod.PUT && exception.getStatusCode().value() == HttpStatus.CONFLICT.value()) {
                return false;
            }
            throw unavailable();
        } catch (RestClientException exception) {
            throw unavailable();
        }
    }

    private <T> T get(RestClient client, String path, String authorization, Class<T> type, Object... parameters) {
        try {
            T body = client.get().uri(path, parameters)
                    .header(HttpHeaders.AUTHORIZATION, authorization)
                    .header(RequestIds.HEADER, RequestIds.current())
                    .retrieve()
                    .onStatus(status -> !status.is2xxSuccessful(), (request, response) -> {
                        int status = response.getStatusCode().value();
                        throw switch (status) {
                            case 401 -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Token inválido o expirado");
                            case 403 -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acceso denegado");
                            case 404 -> type == Product.class
                                    ? new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Producto inexistente")
                                    : unavailable();
                            default -> unavailable();
                        };
                    })
                    .body(type);
            if (body == null) {
                throw unavailable();
            }
            return body;
        } catch (RestClientException exception) {
            throw unavailable();
        }
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Servicio dependiente no disponible");
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Profile(UUID userId, List<String> roles) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Product(UUID id, String sku, @JsonProperty("nombre") String name,
                          @JsonProperty("precio_venta") BigDecimal price, Integer stock,
                          @JsonProperty("estado") Boolean active) {}

    public record StockItem(UUID productId, int quantity) {}
    record ReserveStock(UUID actorId, List<StockItem> items) {}
    record ReleaseStock(UUID actorId) {}
}
