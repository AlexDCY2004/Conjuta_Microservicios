package com.secureshop.orders.order;

import java.util.UUID;

import com.secureshop.orders.http.UpstreamClients;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class InventoryWorkflow {
    private static final Logger LOG = LoggerFactory.getLogger(InventoryWorkflow.class);
    private final OrderService orders;
    private final UpstreamClients products;

    InventoryWorkflow(OrderService orders, UpstreamClients products) {
        this.orders = orders;
        this.products = products;
    }

    void reconcile(UUID orderId) {
        var claimed = orders.claimInventory(orderId);
        if (claimed.isEmpty()) {
            return;
        }

        var task = claimed.get();
        InventoryStatus result;
        try {
            if (task.status() == InventoryStatus.RESERVING) {
                boolean reserved = products.reserveInventory(orderId, task.actorId(), task.requestId(), task.items());
                result = reserved ? InventoryStatus.RESERVED : InventoryStatus.REJECTED;
            } else {
                products.releaseInventory(orderId, task.actorId(), task.requestId());
                result = InventoryStatus.RELEASED;
            }
        } catch (ResponseStatusException exception) {
            LOG.warn("Inventario pendiente para pedido {} (petición {})", orderId, task.requestId());
            return;
        }
        orders.finishInventory(task, result);
    }

    @Scheduled(fixedDelayString = "${inventory.retry-scan-delay-ms:5000}",
            initialDelayString = "${inventory.retry-scan-delay-ms:5000}")
    public void retryPending() {
        for (UUID id : orders.dueInventoryOrders()) {
            try {
                reconcile(id);
            } catch (RuntimeException exception) {
                LOG.error("No se pudo conciliar el inventario del pedido {}", id, exception);
            }
        }
    }
}
