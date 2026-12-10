# Servicio de Pedidos

Pedidos usa Java 17, Spring Boot y MySQL 8.4. Flyway crea `orders`, `order_items` y `order_audit` con UUID en `CHAR(36)`, importes en `DECIMAL(14,2)` y fechas UTC en `DATETIME(6)`. Hibernate valida el esquema al iniciar.

## Ejecutar en local

Desde `order-service`, con Java 17, Maven y Docker. Configura el mismo `ORDER_INVENTORY_TOKEN` en los procesos de Pedidos y Producto antes de arrancarlos y aplica `python -m alembic upgrade head` en Producto.

```powershell
$env:ORDER_INVENTORY_TOKEN = [Guid]::NewGuid().ToString('N') + [Guid]::NewGuid().ToString('N')
$env:ORDER_DB_PASSWORD = [Guid]::NewGuid().ToString('N')
$env:ORDER_DB_ROOT_PASSWORD = [Guid]::NewGuid().ToString('N')
docker compose up -d --wait
mvn spring-boot:run
```

Conserva las contraseñas del primer arranque si vuelves a usar el volumen de MySQL. Puedes configurar `ORDER_DB_URL`, `ORDER_DB_USER`, `USER_SERVICE_URL`, `PRODUCT_SERVICE_URL` y `PORT`. Las URLs locales predeterminadas de Usuario y Producto usan los puertos 3001 y 8000. Pedidos escucha en 8001 y expone `GET /actuator/health`.

El [Compose raíz](../compose.yaml) ejecuta Flyway en el contenedor `order-migrate` antes de iniciar Pedidos. Para otros despliegues, ejecuta las migraciones con una cuenta independiente que tenga permisos DDL y de creación de triggers. Desactiva Flyway en el proceso web después de migrar. La cuenta de la aplicación necesita `SELECT`, `INSERT` y `UPDATE` sobre `orders`, y `SELECT` e `INSERT` sobre `order_items` y `order_audit`.

## API

Todas las rutas de pedidos requieren un token Bearer emitido por Usuario. El servicio consulta `GET /api/v1/auth/me` en cada petición. Puedes obtener tokens de prueba siguiendo el [README de Usuario](../user-service/README.md#tokens-para-pruebas-locales).

| Ruta | Permiso |
| --- | --- |
| `POST /api/v1/orders` | `cliente` crea un pedido propio |
| `GET /api/v1/orders?page=0&size=20` | `cliente` ve sus pedidos. `admin` y `operador` ven todos. Máximo 50 por página |
| `GET /api/v1/orders/{id}` | Dueño, `admin` u `operador` |
| `POST /api/v1/orders/{id}/cancel` | `cliente` cancela su propio pedido |
| `PATCH /api/v1/orders/{id}/status` | `admin` u `operador` cambian el estado con un cuerpo como `{"status":"CONFIRMED"}` |

Ejemplo de cuerpo para crear un pedido. Sustituye el UUID por un producto activo de tu catálogo.

```json
{
  "items": [
    { "productId": "95fd3cfa-85be-457a-b34c-293d352240bf", "quantity": 2 }
  ],
  "observations": "Entregar por la tarde"
}
```

Pedidos lee el catálogo con el token del cliente, consolida cantidades repetidas, conserva el precio de compra y calcula el total. Producto descuenta todas las unidades en una sola transacción al reservar y las devuelve al cancelar. Un pedido completado conserva el descuento. La clave de servicio autentica únicamente la reserva y la devolución en la API interna de Producto. En despliegue, mantenla en el gestor de secretos y limita esas rutas a la red de servicios.

Si Producto confirma la reserva, el alta devuelve `201` con `inventoryStatus: "RESERVED"`. Si el stock cambió desde la consulta, puede devolver `409` con un pedido cancelado y `inventoryStatus: "REJECTED"`. Una reserva o devolución pendiente devuelve `202`, con estado `RESERVING` o `RELEASING`. Consulta el pedido por ID para ver el resultado. Pedidos guarda el trabajo pendiente y reintenta por ID de pedido, sin descontar o devolver dos veces. Los pedidos anteriores a esta migración muestran `UNTRACKED` y conservan su flujo previo.

El estado inicial es `PENDING`. Puede pasar a `CONFIRMED` o `CANCELLED`, y un pedido `CONFIRMED` puede pasar a `COMPLETED` o `CANCELLED`. La creación y las transiciones registran el actor y `X-Request-Id` en la misma transacción que el pedido.

## Pruebas

Ejecuta `mvn test`. Las pruebas de integración levantan la aplicación con H2 en modo MySQL y servicios Usuario y Producto simulados en loopback. Cubren validación de entrada, cálculo, permisos, estados, auditoría y reversión en caso de fallo.
