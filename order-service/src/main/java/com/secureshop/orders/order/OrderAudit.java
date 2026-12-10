package com.secureshop.orders.order;

import java.time.LocalDateTime;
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
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Immutable
@Table(name = "order_audit")
class OrderAudit {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 36)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 36, nullable = false)
    private UUID actorId;

    @Column(length = 32, nullable = false)
    private String event;

    @Column(length = 16)
    private String previousStatus;

    @Column(length = 16, nullable = false)
    private String newStatus;

    @Column(length = 64, nullable = false)
    private String requestId;

    @Column(length = 45, nullable = false)
    private String clientIp;

    @Column(length = 255)
    private String userAgent;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    protected OrderAudit() {}

    OrderAudit(Order order, UUID actorId, OrderStatus previous, OrderRequestEvidence evidence, LocalDateTime now) {
        this.order = order;
        this.actorId = actorId;
        this.event = previous == null ? "ORDER_CREATED"
                : order.status() == OrderStatus.CANCELLED ? "ORDER_CANCELLED" : "STATUS_CHANGED";
        this.previousStatus = previous == null ? null : previous.name();
        this.newStatus = order.status().name();
        this.requestId = evidence.requestId();
        this.clientIp = evidence.clientIp();
        this.userAgent = evidence.userAgent();
        this.createdAt = now;
    }

    OrderRequestEvidence evidence() {
        return new OrderRequestEvidence(requestId, clientIp, userAgent);
    }
}
