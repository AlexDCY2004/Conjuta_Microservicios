package com.secureshop.orders.order;

import java.net.URI;
import java.util.UUID;

import com.secureshop.orders.http.Actor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(OrderController.PATH)
public class OrderController {
    public static final String PATH = "/api/v1/orders";

    private final OrderCheckout checkout;
    private final OrderService orders;
    private final InventoryWorkflow inventory;
    private final CheckoutRateLimit limits;

    OrderController(OrderCheckout checkout, OrderService orders, InventoryWorkflow inventory, CheckoutRateLimit limits) {
        this.checkout = checkout;
        this.orders = orders;
        this.inventory = inventory;
        this.limits = limits;
    }

    @PostMapping
    ResponseEntity<OrderApi.Detail> create(@AuthenticationPrincipal Actor actor,
                                           @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization,
                                           @Valid @RequestBody OrderApi.CreateOrder input,
                                           HttpServletRequest request) {
        limits.check(actor.userId());
        var items = checkout.loadItems(input, authorization);
        var order = orders.create(actor, input.observations(), items, OrderRequestEvidence.from(request));
        inventory.reconcile(order.id());
        var result = orders.get(actor, order.id());
        var status = switch (result.inventoryStatus()) {
            case REJECTED -> HttpStatus.CONFLICT;
            case RESERVING -> HttpStatus.ACCEPTED;
            default -> HttpStatus.CREATED;
        };
        return ResponseEntity.status(status).location(URI.create(PATH + "/" + order.id())).body(result);
    }

    @GetMapping
    OrderApi.Listing list(@AuthenticationPrincipal Actor actor,
                          @RequestParam(defaultValue = "0") @Min(0) int page,
                          @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return orders.list(actor, page, size);
    }

    @GetMapping("/{id}")
    OrderApi.Detail get(@AuthenticationPrincipal Actor actor, @PathVariable UUID id) {
        return orders.get(actor, id);
    }

    @PostMapping("/{id}/cancel")
    ResponseEntity<OrderApi.Detail> cancel(@AuthenticationPrincipal Actor actor, @PathVariable UUID id,
                                           HttpServletRequest request) {
        return finishTransition(actor, orders.cancel(actor, id, OrderRequestEvidence.from(request)));
    }

    @PatchMapping("/{id}/status")
    ResponseEntity<OrderApi.Detail> status(@AuthenticationPrincipal Actor actor, @PathVariable UUID id,
                                           @Valid @RequestBody OrderApi.ChangeStatus input, HttpServletRequest request) {
        return finishTransition(actor, orders.updateStatus(actor, id, input.status(), OrderRequestEvidence.from(request)));
    }

    private ResponseEntity<OrderApi.Detail> finishTransition(Actor actor, OrderApi.Detail order) {
        if (order.inventoryStatus() != InventoryStatus.RELEASING) {
            return ResponseEntity.ok(order);
        }
        inventory.reconcile(order.id());
        var result = orders.get(actor, order.id());
        var status = result.inventoryStatus() == InventoryStatus.RELEASING ? HttpStatus.ACCEPTED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result);
    }
}
