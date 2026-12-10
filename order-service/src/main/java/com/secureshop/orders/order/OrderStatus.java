package com.secureshop.orders.order;

public enum OrderStatus {
    PENDING, CONFIRMED, COMPLETED, CANCELLED;

    boolean allows(OrderStatus next) {
        return switch (this) {
            case PENDING -> next == CONFIRMED || next == CANCELLED;
            case CONFIRMED -> next == COMPLETED || next == CANCELLED;
            case COMPLETED, CANCELLED -> false;
        };
    }
}
