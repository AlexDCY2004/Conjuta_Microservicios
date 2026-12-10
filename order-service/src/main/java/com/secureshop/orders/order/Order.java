package com.secureshop.orders.order;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "orders")
public class Order {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 36)
    private UUID id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "user_id", length = 36, nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 16, nullable = false)
    private OrderStatus status;

    @Column(precision = 14, scale = 2, nullable = false, updatable = false)
    private BigDecimal total;

    @Column(length = 500, updatable = false)
    private String observations;

    @Version
    private Long version;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 16, nullable = false)
    private InventoryStatus inventoryStatus;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 36)
    private UUID inventoryActorId;

    @Column(length = 64)
    private String inventoryRequestId;

    private LocalDateTime inventoryRetryAt;

    @OneToMany(mappedBy = "order", cascade = CascadeType.PERSIST)
    private List<OrderItem> items = new ArrayList<>();

    protected Order() {}

    Order(UUID userId, String observations, List<OrderItem> items, LocalDateTime now) {
        this.userId = userId;
        this.observations = observations;
        this.status = OrderStatus.PENDING;
        this.createdAt = now;
        this.updatedAt = now;
        this.total = items.stream().map(OrderItem::subtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        for (var item : items) {
            item.attachTo(this);
            this.items.add(item);
        }
    }

    void enqueueInventory(InventoryStatus next, UUID actorId, String requestId, LocalDateTime now) {
        inventoryStatus = next;
        inventoryActorId = actorId;
        inventoryRequestId = requestId;
        inventoryRetryAt = now;
    }

    void deferInventory(LocalDateTime retryAt) {
        inventoryRetryAt = retryAt;
    }

    void finishInventory(InventoryStatus result) {
        inventoryStatus = result;
        inventoryRetryAt = null;
    }

    void changeStatus(OrderStatus next, LocalDateTime now) {
        this.status = next;
        this.updatedAt = now;
    }

    UUID id() { return id; }
    UUID userId() { return userId; }
    OrderStatus status() { return status; }
    BigDecimal total() { return total; }
    String observations() { return observations; }
    LocalDateTime createdAt() { return createdAt; }
    LocalDateTime updatedAt() { return updatedAt; }
    InventoryStatus inventoryStatus() { return inventoryStatus; }
    UUID inventoryActorId() { return inventoryActorId; }
    String inventoryRequestId() { return inventoryRequestId; }
    LocalDateTime inventoryRetryAt() { return inventoryRetryAt; }
    List<OrderItem> items() { return items; }
}
