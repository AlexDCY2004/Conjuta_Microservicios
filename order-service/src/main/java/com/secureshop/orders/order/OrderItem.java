package com.secureshop.orders.order;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "order_items")
class OrderItem {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 36)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, updatable = false)
    private Order order;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 36, nullable = false, updatable = false)
    private UUID productId;

    @Column(length = 150, nullable = false, updatable = false)
    private String productName;

    @Column(length = 50, nullable = false, updatable = false)
    private String sku;

    @Column(nullable = false, updatable = false)
    private int quantity;

    @Column(precision = 14, scale = 2, nullable = false, updatable = false)
    private BigDecimal unitPrice;

    @Column(precision = 14, scale = 2, nullable = false, updatable = false)
    private BigDecimal subtotal;

    protected OrderItem() {}

    OrderItem(UUID productId, String productName, String sku, int quantity, BigDecimal unitPrice) {
        this.productId = productId;
        this.productName = productName;
        this.sku = sku;
        this.quantity = quantity;
        this.unitPrice = unitPrice;
        this.subtotal = unitPrice.multiply(BigDecimal.valueOf(quantity));
    }

    void attachTo(Order order) { this.order = order; }

    UUID productId() { return productId; }
    String productName() { return productName; }
    String sku() { return sku; }
    int quantity() { return quantity; }
    BigDecimal unitPrice() { return unitPrice; }
    BigDecimal subtotal() { return subtotal; }
}
