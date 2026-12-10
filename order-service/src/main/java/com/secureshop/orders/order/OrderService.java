package com.secureshop.orders.order;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.secureshop.orders.http.Actor;
import com.secureshop.orders.http.UpstreamClients.StockItem;
import jakarta.persistence.EntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OrderService {
    private static final List<InventoryStatus> PENDING_INVENTORY = List.of(
            InventoryStatus.RESERVING, InventoryStatus.RELEASING
    );

    private final OrderRepository orders;
    private final EntityManager entities;

    OrderService(OrderRepository orders, EntityManager entities) {
        this.orders = orders;
        this.entities = entities;
    }

    @Transactional
    public OrderApi.Detail create(Actor actor, String observations, List<OrderItem> items, OrderRequestEvidence evidence) {
        var now = nowUtc();
        var order = new Order(actor.userId(), observations, items, now);
        order.enqueueInventory(InventoryStatus.RESERVING, actor.userId(), evidence.requestId(), now);
        orders.save(order);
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
        return transition(required(orders.findLockedByIdAndUserId(id, actor.userId())), actor, OrderStatus.CANCELLED, evidence);
    }

    @Transactional
    public OrderApi.Detail updateStatus(Actor actor, UUID id, OrderStatus status, OrderRequestEvidence evidence) {
        return transition(required(orders.findLockedById(id)), actor, status, evidence);
    }

    private Order find(UUID id, Actor actor, boolean onlyOwner) {
        return required(onlyOwner ? orders.findByIdAndUserId(id, actor.userId()) : orders.findById(id));
    }

    private static Order required(Optional<Order> order) {
        return order.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Pedido no encontrado"));
    }

    private OrderApi.Detail transition(Order order, Actor actor, OrderStatus next, OrderRequestEvidence evidence) {
        var previous = order.status();
        if (previous == OrderStatus.CANCELLED && next == OrderStatus.CANCELLED) {
            return OrderApi.Detail.from(order);
        }
        if (order.inventoryStatus() == InventoryStatus.RESERVING && next != OrderStatus.CANCELLED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La reserva de inventario sigue pendiente");
        }
        if (!previous.allows(next)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Transición de estado no permitida");
        }

        var now = nowUtc();
        order.changeStatus(next, now);
        if (next == OrderStatus.CANCELLED && (order.inventoryStatus() == InventoryStatus.RESERVED
                || order.inventoryStatus() == InventoryStatus.RESERVING)) {
            order.enqueueInventory(InventoryStatus.RELEASING, actor.userId(), evidence.requestId(), now);
        }
        entities.persist(new OrderAudit(order, actor.userId(), previous, evidence, now));
        return OrderApi.Detail.from(order);
    }

    @Transactional(readOnly = true)
    public List<UUID> dueInventoryOrders() {
        return orders.findByInventoryStatusInAndInventoryRetryAtLessThanEqual(
                        PENDING_INVENTORY, nowUtc(), PageRequest.of(0, 20, Sort.by("inventoryRetryAt", "id")))
                .stream().map(Order::id).toList();
    }

    @Transactional
    public Optional<InventoryTask> claimInventory(UUID id) {
        var order = required(orders.findLockedById(id));
        var now = nowUtc();
        if (!order.inventoryStatus().pending() || order.inventoryRetryAt().isAfter(now)) {
            return Optional.empty();
        }

        order.deferInventory(now.plusSeconds(15));
        List<StockItem> items = order.inventoryStatus() == InventoryStatus.RESERVING
                ? order.items().stream().map(item -> new StockItem(item.productId(), item.quantity())).toList()
                : List.of();
        return Optional.of(new InventoryTask(order.id(), order.inventoryStatus(), order.inventoryActorId(),
                order.inventoryRequestId(), items));
    }

    @Transactional
    public void finishInventory(InventoryTask task, InventoryStatus result) {
        var order = required(orders.findLockedById(task.orderId()));
        if (order.inventoryStatus() != task.status()) {
            return;
        }
        order.finishInventory(result);
        if (result == InventoryStatus.REJECTED) {
            var initialAudit = entities.createQuery(
                    "select audit from OrderAudit audit where audit.order.id = :id and audit.event = 'ORDER_CREATED'",
                    OrderAudit.class).setParameter("id", order.id()).getSingleResult();
            var previous = order.status();
            var now = nowUtc();
            order.changeStatus(OrderStatus.CANCELLED, now);
            entities.persist(new OrderAudit(order, task.actorId(), previous, initialAudit.evidence(), now));
        }
    }

    record InventoryTask(UUID orderId, InventoryStatus status, UUID actorId, String requestId, List<StockItem> items) {}

    private static LocalDateTime nowUtc() {
        return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
    }
}
