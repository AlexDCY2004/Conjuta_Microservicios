import argparse
import os
import re
import subprocess
from decimal import Decimal
from uuid import UUID

from demo_api import ORDERS, PRODUCTS, catalog_product, login, ok, request, require
from seed_orders import seed


def compose(project, *args, **kwargs):
    cmd = ["docker", "compose", "--env-file", ".env.example", "-p", project, *args]
    return subprocess.run(cmd, text=True, encoding="utf-8", capture_output=True, **kwargs)


def mysql(project, statement, *, account="root", error=None):
    login = {
        "root": 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --protocol=socket -uroot',
        "app": 'MYSQL_PWD="$ORDER_DB_PASSWORD" mysql --protocol=tcp -h127.0.0.1 -uorders_app',
    }[account]
    result = compose(project, "exec", "-T", "orders-db", "sh", "-c",
                     login + " --batch --skip-column-names order_db", input=statement)
    if error:
        require(result.returncode != 0 and f"ERROR {error} " in result.stderr,
                f"MySQL debía rechazar con error {error}. Código de salida {result.returncode}")
    else:
        require(result.returncode == 0, f"Falló la consulta de verificación. Código de salida {result.returncode}")
    return result.stdout.strip()


def counts(project):
    return mysql(project, """
        SELECT CONCAT((SELECT COUNT(*) FROM orders), '/', (SELECT COUNT(*) FROM order_items), '/',
                      (SELECT COUNT(*) FROM order_audit));
    """)


def verify(project):
    for key, service, port in (("USER", "user-service", "3001"), ("PRODUCT", "product-service", "8000"),
                               ("ORDER", "order-service", "8001")):
        address = compose(project, "port", service, port, check=True).stdout.strip()
        host, _, mapped_port = address.rpartition(":")
        require(host == "127.0.0.1" and mapped_port.isdigit(), f"{service} debe estar publicado en loopback")
        os.environ[f"{key}_PORT"] = mapped_port

    print(f"Motor MySQL {mysql(project, 'SELECT VERSION();')}")
    print("El estado se muestra como órdenes/ítems/auditoría.")
    require(counts(project) == "0/0/0", "La verificación requiere un proyecto con MySQL vacío")
    client = login("cliente")
    operator = login("operador")
    actor = ok("USER", "/api/v1/auth/me", token=client)["userId"]
    seed(client)
    seed(client)
    require(counts(project) == "2/2/2", "El seed debe dejar dos órdenes con un ítem y un evento cada una")
    print("MY01 Seed desde cero y segunda ejecución: 2/2/2, sin duplicados")

    product = catalog_product(client, "PROD-002")
    product_id = str(UUID(product["id"]))
    stock_before = product["stock"]
    body = {"items": [{"productId": product_id, "quantity": 1}, {"productId": product_id, "quantity": 2}]}
    status, order, headers = request("ORDER", ORDERS, method="POST", token=client, body=body,
                                     request_id="eval-create")
    require(status == 201 and order["inventoryStatus"] == "RESERVED", f"Creación válida. Se recibió HTTP {status}")
    order_id = str(UUID(order["id"]))
    detail = f"{ORDERS}/{order_id}"
    require(headers["Location"] == detail and headers["X-Request-Id"] == "eval-create", "Cabeceras de orden incorrectas")
    require(ok("ORDER", detail, token=client) == order, "La consulta debe devolver la orden y sus ítems")
    require(order["userId"] == actor and len(order["items"]) == 1 and order["items"][0]["quantity"] == 3,
            "El dueño y la consolidación de ítems deben coincidir con la solicitud autenticada")
    price = Decimal(product["precio_venta"])
    require(order["total"] == price * 3 and order["items"][0]["unitPrice"] == price,
            "El precio y total deben coincidir con Producto")
    stored = mysql(project, f"""
        SELECT CONCAT(o.user_id, '/', o.status, '/', i.quantity, '/', i.unit_price, '/', i.subtotal, '/', o.total, '/',
                      a.event, '/', a.request_id)
        FROM orders o JOIN order_items i ON i.order_id = o.id JOIN order_audit a ON a.order_id = o.id
        WHERE o.id = '{order_id}';
    """)
    require(stored == f"{actor}/PENDING/3/{price:.2f}/{price * 3:.2f}/{price * 3:.2f}/ORDER_CREATED/eval-create",
            "Pedido, ítem y auditoría deben persistir correctamente")
    require(ok("PRODUCT", PRODUCTS + product_id, token=client)["stock"] == stock_before - 3,
            "Producto debe reservar tres unidades")
    require(counts(project) == "3/3/3", "La creación debe insertar una orden, un ítem y un evento")
    print(f"MY02 Creación HTTP 201 y consulta HTTP 200: {counts(project)}, total {order['total']}, X-Request-Id eval-create")

    def snapshot():
        order_state = mysql(project, f"""SELECT CONCAT(status, '/', inventory_status, '/', total) FROM orders
                                         WHERE id = '{order_id}';""")
        stock = ok("PRODUCT", PRODUCTS + product_id, token=client)["stock"]
        return counts(project), order_state, stock

    def rejected(case, expected, operation):
        before = snapshot()
        operation()
        after = snapshot()
        require(after == before, f"{case} modificó la base o el stock. {before} -> {after}")
        print(f"{case}: {expected}; MySQL {before[0]} -> {after[0]}, pedido {after[1]}, stock {after[2]}")

    def rejected_http(expected, path=ORDERS, **kwargs):
        status, payload, _ = request("ORDER", path, **kwargs)
        require(status == expected, f"{path}: esperaba HTTP {expected} y llegó {status}")
        if expected == 500:
            require(payload is not None and not {"trace", "exception", "message"} & payload.keys(),
                    "La respuesta de error debe omitir detalles internos")

    rejected("MY03 Sin credenciales", "HTTP 401", lambda: rejected_http(401, method="POST", body=body))
    rejected("MY04 Operador crea una orden", "HTTP 403",
             lambda: rejected_http(403, method="POST", token=operator, body=body))
    rejected("MY05 Cantidad cero", "HTTP 400", lambda: rejected_http(
        400, method="POST", token=client, body={"items": [{"productId": product_id, "quantity": 0}]}))
    rejected("MY06 Precio proporcionado por el cliente", "HTTP 400", lambda: rejected_http(
        400, method="POST", token=client, body={"items": [{"productId": product_id, "quantity": 1, "unitPrice": 1}]}))
    rejected("MY07 Producto inexistente", "HTTP 422", lambda: rejected_http(
        422, method="POST", token=client,
        body={"items": [{"productId": "00000000-0000-4000-8000-000000000001", "quantity": 1}]}))
    rejected("MY08 Cliente cambia el estado", "HTTP 403", lambda: rejected_http(
        403, detail + "/status", method="PATCH", token=client, body={"status": "CONFIRMED"}))
    rejected("MY09 CHECK real de cantidad", "MySQL 3819", lambda: mysql(
        project, f"UPDATE order_items SET quantity = 0 WHERE order_id = '{order_id}';", error=3819))
    rejected("MY10 Trigger de auditoría", "MySQL 1644", lambda: mysql(
        project, f"UPDATE order_audit SET event = event WHERE order_id = '{order_id}';", error=1644))
    rejected("MY11 Cuenta runtime intenta borrar auditoría", "MySQL 1142", lambda: mysql(
        project, "DELETE FROM order_audit WHERE 1 = 0;", account="app", error=1142))

    grants = mysql(project, "SHOW GRANTS FOR 'orders_app'@'%';").splitlines()
    expected_grants = {
        "GRANT USAGE ON *.* TO `orders_app`@`%`",
        "GRANT SELECT, INSERT, UPDATE ON `order_db`.`orders` TO `orders_app`@`%`",
        "GRANT SELECT, INSERT ON `order_db`.`order_items` TO `orders_app`@`%`",
        "GRANT SELECT, INSERT ON `order_db`.`order_audit` TO `orders_app`@`%`",
    }
    require(set(grants) == expected_grants, "SHOW GRANTS debe coincidir con los permisos de ejecución documentados")
    print("MY12 SHOW GRANTS de la cuenta runtime:")
    for grant in sorted(grants):
        print(f"  {grant}")

    mysql(project, "ALTER TABLE order_audit ADD CONSTRAINT ck_eval_rollback CHECK (request_id <> 'eval-rollback');")
    try:
        rejected("MY13 Rollback por error al guardar auditoría", "HTTP 500 sin detalles internos", lambda: rejected_http(
            500, method="POST", token=client, body=body, request_id="eval-rollback"))
        logs = compose(project, "logs", "order-service", check=True).stdout
        require("ck_eval_rollback" in logs, "El log debe confirmar el fallo de la restricción temporal de auditoría")
        require(not any(secret in logs for secret in (client, operator)), "El log de Pedidos contiene un token de la prueba")
        print("  El log confirma ck_eval_rollback y omite los tokens de la prueba.")
    finally:
        mysql(project, "ALTER TABLE order_audit DROP CHECK ck_eval_rollback;")

    result = ok("ORDER", detail + "/cancel", method="POST", token=client, request_id="eval-cancel")
    require(result["status"] == "CANCELLED" and result["inventoryStatus"] == "RELEASED", "La cancelación debe liberar stock")
    require(snapshot() == ("3/3/4", f"CANCELLED/RELEASED/{order['total']:.2f}", stock_before),
            "La cancelación debe registrar un evento y devolver exactamente las unidades reservadas")
    before = snapshot()
    ok("ORDER", detail + "/cancel", method="POST", token=client, request_id="eval-cancel-repeat")
    require(snapshot() == before, "Repetir la cancelación debe conservar el stock y la auditoría")
    print(f"MY14 Cancelación y repetición HTTP 200: {before[0]}, pedido {before[1]}, stock restaurado {before[2]}")
    print("Resultado: 14 comprobaciones aprobadas.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Verifica SecureShop en un proyecto Compose nuevo y desechable.")
    parser.add_argument("--project", required=True, help="Proyecto Compose con prefijo secureshop-evaluacion")
    args = parser.parse_args()
    if not re.fullmatch(r"secureshop-evaluacion(?:-[a-z0-9]+)*", args.project):
        parser.error("Usa un proyecto aislado con prefijo secureshop-evaluacion")
    verify(args.project)
