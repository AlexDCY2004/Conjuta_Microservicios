package com.secureshop.orders.http;

import java.util.Set;
import java.util.UUID;

public record Actor(UUID userId, Set<String> roles) {
    public boolean isStaff() {
        return roles.contains("ADMIN") || roles.contains("OPERADOR");
    }
}
