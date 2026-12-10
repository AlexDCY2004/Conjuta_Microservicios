# Servicio de Pedidos

Pedidos usa Java 17, Spring Boot y MySQL 8.4. Flyway crea `orders`, `order_items` y `order_audit` con UUID en `CHAR(36)`, importes en `DECIMAL(14,2)` y fechas UTC en `DATETIME(6)`. Hibernate valida el esquema al iniciar.

## Ejecutar en local

Desde `order-service`, con Java 17, Maven, Docker y los servicios Usuario y Producto disponibles:

```powershell
$env:ORDER_DB_PASSWORD = [Guid]::NewGuid().ToString('N')
$env:ORDER_DB_ROOT_PASSWORD = [Guid]::NewGuid().ToString('N')
docker compose up -d --wait
mvn spring-boot:run
```

Conserva las contraseñas del primer arranque si vuelves a usar el volumen de MySQL. Puedes configurar `ORDER_DB_URL`, `ORDER_DB_USER`, `USER_SERVICE_URL`, `PRODUCT_SERVICE_URL` y `PORT`. Las URLs locales predeterminadas de Usuario y Producto usan los puertos 3001 y 8000. Pedidos escucha en 8001 y expone `GET /actuator/health`.

Para producción, configura una cuenta de migraciones con permisos DDL y para crear los triggers con `SPRING_FLYWAY_USER` y `SPRING_FLYWAY_PASSWORD`. La cuenta de la aplicación necesita `SELECT`, `INSERT` y `UPDATE` sobre `orders`, `SELECT` e `INSERT` sobre `order_items` e `INSERT` sobre `order_audit`.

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

Pedidos lee el nombre, SKU, precio y stock de Producto con el token del cliente. Consolida cantidades repetidas, conserva el precio de compra y calcula el total. El alta consulta el stock disponible. La reserva o el descuento de unidades requiere una operación adicional en Producto.

El estado inicial es `PENDING`. Puede pasar a `CONFIRMED` o `CANCELLED`, y un pedido `CONFIRMED` puede pasar a `COMPLETED` o `CANCELLED`. La creación y las transiciones registran el actor y `X-Request-Id` en la misma transacción que el pedido.

## Pruebas

Ejecuta `mvn test`. Las pruebas de integración levantan la aplicación con H2 en modo MySQL y servicios Usuario y Producto simulados en loopback. Cubren validación de entrada, cálculo, permisos, estados, auditoría y reversión en caso de fallo.
