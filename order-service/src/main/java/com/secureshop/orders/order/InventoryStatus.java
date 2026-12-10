package com.secureshop.orders.order;

public enum InventoryStatus {
    UNTRACKED, RESERVING, RESERVED, REJECTED, RELEASING, RELEASED;

    boolean pending() {
        return this == RESERVING || this == RELEASING;
    }
}
