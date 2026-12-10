package com.secureshop.orders.order;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

import com.secureshop.orders.http.UpstreamClients;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class OrderCheckout {
    private final UpstreamClients upstream;

    OrderCheckout(UpstreamClients upstream) {
        this.upstream = upstream;
    }

    List<OrderItem> loadItems(OrderApi.CreateOrder request, String authorization) {
        var quantities = new LinkedHashMap<UUID, Integer>();
        for (var item : request.items()) {
            int quantity = quantities.merge(item.productId(), item.quantity(), Integer::sum);
            if (quantity > OrderApi.MAX_QUANTITY) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Se permiten hasta 100 unidades por producto");
            }
        }

        var items = new ArrayList<OrderItem>(quantities.size());
        for (var line : quantities.entrySet()) {
            var product = upstream.product(line.getKey(), authorization);
            if (!product.active()) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Producto inactivo");
            }
            if (product.stock() < line.getValue()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Stock insuficiente");
            }
            items.add(new OrderItem(product.id(), product.name(), product.sku(), line.getValue(), product.price().setScale(2)));
        }
        return items;
    }
}
