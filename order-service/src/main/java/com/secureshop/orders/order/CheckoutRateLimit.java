package com.secureshop.orders.order;

import java.time.Duration;
import java.util.UUID;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class CheckoutRateLimit {
    private final Cache<UUID, Bucket> users = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(2))
            .maximumSize(50_000)
            .build();

    void check(UUID userId) {
        var bucket = users.get(userId, ignored -> Bucket.builder()
                .addLimit(limit -> limit.capacity(5).refillIntervally(5, Duration.ofMinutes(1)))
                .build());
        var result = bucket.tryConsumeAndReturnRemaining(1);
        if (!result.isConsumed()) {
            var headers = new HttpHeaders();
            headers.set(HttpHeaders.RETRY_AFTER, Long.toString((result.getNanosToWaitForRefill() + 999_999_999) / 1_000_000_000));
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Límite de pedidos por minuto superado") {
                @Override
                public HttpHeaders getHeaders() {
                    return headers;
                }
            };
        }
    }
}
