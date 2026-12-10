package com.secureshop.orders.order;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.secureshop.orders.http.Actor;
import jakarta.persistence.EntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OrderService {
    private final OrderRepository orders;
    private final EntityManager entities;

    OrderService(OrderRepository orders, EntityManager entities) {
        this.orders = orders;
        this.entities = entities;
    }

    @Transactional
    public OrderApi.Detail create(Actor actor, String observations, List<OrderItem> items, OrderRequestEvidence evidence) {
        var now = nowUtc();
        Order order = orders.save(new Order(actor.userId(), observations, items, now));
        entities.persist(new OrderAudit(order, actor.userId(), null, evidence, now));
        return OrderApi.Detail.from(order);
    }

    @Transactional(readOnly = true)
    public OrderApi.Listing list(Actor actor, int page, int size) {
        var pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        if (pageable.getOffset() > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Página fuera de rango");
        }
        var result = actor.isStaff() ? orders.findAll(pageable) : orders.findByUserId(actor.userId(), pageable);
        return OrderApi.Listing.from(result);
    }

    @Transactional(readOnly = true)
    public OrderApi.Detail get(Actor actor, UUID id) {
        return OrderApi.Detail.from(find(id, actor, !actor.isStaff()));
    }

    @Transactional
    public OrderApi.Detail cancel(Actor actor, UUID id, OrderRequestEvidence evidence) {
        return transition(find(id, actor, true), actor, OrderStatus.CANCELLED, evidence);
    }

    @Transactional
    public OrderApi.Detail updateStatus(Actor actor, UUID id, OrderStatus status, OrderRequestEvidence evidence) {
        return transition(find(id, actor, false), actor, status, evidence);
    }

    private Order find(UUID id, Actor actor, boolean onlyOwner) {
        var result = onlyOwner ? orders.findByIdAndUserId(id, actor.userId()) : orders.findById(id);
        return result.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Pedido no encontrado"));
    }

    private OrderApi.Detail transition(Order order, Actor actor, OrderStatus next, OrderRequestEvidence evidence) {
        var previous = order.status();
        if (!previous.allows(next)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Transición de estado no permitida");
        }

        var now = nowUtc();
        order.changeStatus(next, now);
        entities.persist(new OrderAudit(order, actor.userId(), previous, evidence, now));
        return OrderApi.Detail.from(order);
    }

    private static LocalDateTime nowUtc() {
        return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
    }
}
