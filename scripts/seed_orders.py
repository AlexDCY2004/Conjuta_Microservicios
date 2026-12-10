from time import monotonic, sleep

from demo_api import ORDERS, catalog_product, login, ok, request, require


FIXTURES = {"PROD-001": 1, "PROD-003": 2}


def existing_fixtures(token):
    found = {}
    page = 0
    while True:
        listing = ok("ORDER", f"{ORDERS}?page={page}&size=50", token=token)
        for summary in listing["content"]:
            detail = ok("ORDER", f"{ORDERS}/{summary['id']}", token=token)
            marker = detail["observations"]
            if marker in found and marker and marker.startswith("Seed evaluación "):
                raise RuntimeError(f"El entorno ya contiene pedidos duplicados para {marker}")
            if marker and marker.startswith("Seed evaluación "):
                found[marker] = detail
        page += 1
        if page >= listing["totalPages"] or len(found) == len(FIXTURES):
            return found


def seed(token):
    existing = existing_fixtures(token)
    for sku, quantity in FIXTURES.items():
        marker = f"Seed evaluación {sku}"
        product = catalog_product(token, sku)
        order = existing.get(marker)
        created = order is None
        if created:
            body = {"items": [{"productId": product["id"], "quantity": quantity}], "observations": marker}
            status, order, _ = request("ORDER", ORDERS, method="POST", token=token, body=body,
                                       request_id=f"seed-{sku.lower()}")
            require(status in (201, 202), f"No se pudo sembrar {sku}. HTTP {status}")
        deadline = monotonic() + 45
        while order["inventoryStatus"] == "RESERVING" and monotonic() < deadline:
            sleep(1)
            order = ok("ORDER", f"{ORDERS}/{order['id']}", token=token)
        require(order["inventoryStatus"] == "RESERVED", f"La reserva de {sku} no está confirmada")
        item = order["items"][0]
        require(len(order["items"]) == 1 and item["productId"] == product["id"] and item["quantity"] == quantity,
                f"Los ítems sembrados para {sku} no coinciden con el catálogo")
        outcome = "creado" if created else "existente"
        print(f"{sku} x{quantity}: pedido {outcome}, stock reservado, total {order['total']}")


if __name__ == "__main__":
    seed(login("cliente"))
