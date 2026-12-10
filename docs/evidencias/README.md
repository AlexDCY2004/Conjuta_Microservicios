# Pruebas y evidencias de la evaluación

## Resultados guardados

- [MySQL 8.4.13](mysql-8.4.txt). Las 14 comprobaciones pasaron con bases recién creadas el 10 de diciembre de 2026.
- [JUnit](junit.txt). Las siete pruebas pasaron durante la construcción de la imagen de Pedidos.
- [Colección Postman](postman.txt). Newman ejecutó 36 solicitudes y 46 aserciones, con cero fallos.

## Suite con los tres servicios y MySQL

La verificación end-to-end usa MySQL 8.4, las dos bases PostgreSQL, los tres microservicios y un proyecto Compose aislado con bases vacías. La salida registra el motor, estados HTTP, códigos de MySQL, permisos efectivos y el estado antes y después de cada rechazo.

Desde la raíz, elige un nombre de proyecto nuevo con el prefijo `secureshop-evaluacion`. Usa puertos libres. La prueba carga sus propios pedidos de ejemplo y comprueba dos ejecuciones del seed.

```powershell
$project = 'secureshop-evaluacion-demo'
$env:USER_PORT = '13001'
$env:PRODUCT_PORT = '18002'
$env:ORDER_PORT = '18003'
docker compose --env-file .env.example -p $project up --build --wait --wait-timeout 180
python -X utf8 scripts/verify_mysql.py --project $project | Tee-Object -FilePath resultado-mysql.txt
```

El [script de verificación](../../scripts/verify_mysql.py) comprueba la creación `201` y la lectura `200` del pedido, con sus ítems, precio, total, auditoría y stock. En cada rechazo compara los conteos de `orders`, `order_items` y `order_audit`, más el estado y el total del pedido de control y el stock del producto. `MY09` prueba un `CHECK` real de la migración. Para `MY13`, la suite agrega una condición temporal que rechaza una inserción concreta en auditoría y verifica que la transacción revierta el pedido y sus ítems. La elimina al terminar el caso.

Flyway emitió un aviso de compatibilidad con la versión de MySQL. En esta ejecución aplicó las tres migraciones y el script comprobó sus restricciones y permisos en MySQL 8.4.13.

El rechazo antes de escribir y el rechazo tardío de inventario tienen efectos distintos definidos en la API. `J3` cubre la variante tardía. El pedido existe en estado `CANCELLED`, su inventario queda `REJECTED` y se conservan los eventos de creación y cancelación. Esto refleja la reconciliación después de que el catálogo rechazó la reserva.

## Suite rápida de Pedidos

Ejecuta `mvn test` desde `order-service`, o consulta la salida del `mvn -B package` al construir la imagen. La suite usa H2 en modo MySQL y simula las APIs de Usuario y Producto. Los identificadores se usan en la matriz STRIDE.

| ID | Método en `OrderIntegrationTest` | Resultado esperado |
| --- | --- | --- |
| J1 | `calculatesTotalsEnforcesOwnershipAndAuditsTransitions` | Total decimal correcto, detalle protegido por dueño, roles autorizados y auditoría con correlación. |
| J2 | `reconcilesStockAfterAnInterruptedReservationAndRelease` | Reintentos de reserva y devolución tras respuesta perdida, conservando el resultado de inventario. |
| J3 | `recordsAnOrderCancelledWhenTheCatalogRejectsTheReservation` | `409` y fila final `CANCELLED/REJECTED`, con los dos eventos esperados. |
| J4 | `limitsCheckoutAttemptsPerAccount` | El sexto intento devuelve `429` con `Retry-After`. Otra cuenta sigue operativa. |
| J5 | `opensTheAuthenticationCircuitAfterRepeatedUpstreamFailures` | El circuito abre al acumular fallos y las solicitudes reciben `503` mientras permanece abierto. |
| J6 | `rejectsInvalidTokensClientSuppliedFieldsAndUnavailableProducts` | Rechazos de credenciales, atributos extra, paginación inválida y productos no disponibles. Un ID de correlación inválido se sustituye. |
| J7 | `rollsBackOrderAndItemsWhenAuditCannotBeInserted` | El fallo de auditoría revierte ambos conteos. |

[Código de JUnit](../../order-service/src/test/java/com/secureshop/orders/OrderIntegrationTest.java) · [Workflow de evaluación](../../.github/workflows/evaluacion.yml).

## Colección de Postman desde la terminal

Con el entorno de evaluación de arriba todavía activo y Node.js instalado, ejecuta la colección con Newman. Si usaste otros puertos, ajusta las variables de URL.

```powershell
npx.cmd --yes newman@6.2.3 run postman/pruebas-por-rol.postman_collection.json `
  --env-var 'userBaseUrl=http://127.0.0.1:13001' `
  --env-var 'productBaseUrl=http://127.0.0.1:18002' `
  --env-var 'orderBaseUrl=http://127.0.0.1:18003' --reporter-cli-no-console
```
