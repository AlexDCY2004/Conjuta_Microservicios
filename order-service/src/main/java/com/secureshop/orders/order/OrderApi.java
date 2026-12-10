package com.secureshop.orders.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Page;

final class OrderApi {
    static final int MAX_QUANTITY = 100;

    private OrderApi() {}

    record CreateOrder(@NotEmpty @Size(max = 50) List<@NotNull @Valid ItemRequest> items,
                       @Size(max = 500) String observations) {}

    record ItemRequest(@NotNull UUID productId, @NotNull @Min(1) @Max(MAX_QUANTITY) Integer quantity) {}

    record ChangeStatus(@NotNull OrderStatus status) {}

    record Summary(UUID id, UUID userId, OrderStatus status, InventoryStatus inventoryStatus,
                   BigDecimal total, Instant createdAt, Instant updatedAt) {
        static Summary from(Order order) {
            return new Summary(order.id(), order.userId(), order.status(), order.inventoryStatus(), order.total(),
                    order.createdAt().toInstant(ZoneOffset.UTC), order.updatedAt().toInstant(ZoneOffset.UTC));
        }
    }

    record Detail(UUID id, UUID userId, OrderStatus status, InventoryStatus inventoryStatus,
                  BigDecimal total, String observations,
                  Instant createdAt, Instant updatedAt, List<Item> items) {
        static Detail from(Order order) {
            var items = order.items().stream()
                    .sorted(Comparator.comparing(OrderItem::productId))
                    .map(item -> new Item(item.productId(), item.productName(), item.sku(),
                            item.quantity(), item.unitPrice(), item.subtotal()))
                    .toList();
            return new Detail(order.id(), order.userId(), order.status(), order.inventoryStatus(), order.total(), order.observations(),
                    order.createdAt().toInstant(ZoneOffset.UTC), order.updatedAt().toInstant(ZoneOffset.UTC), items);
        }
    }

    record Item(UUID productId, String name, String sku, int quantity, BigDecimal unitPrice, BigDecimal subtotal) {}

    record Listing(List<Summary> content, int page, int size, long totalElements, int totalPages) {
        static Listing from(Page<Order> orders) {
            return new Listing(orders.map(Summary::from).getContent(), orders.getNumber(), orders.getSize(),
                    orders.getTotalElements(), orders.getTotalPages());
        }
    }
}
