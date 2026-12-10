# SecureShop · Evaluación conjunta

SecureShop tiene tres microservicios. Usuario autentica y administra cuentas. Producto mantiene el catálogo y el stock. Pedidos crea y consulta órdenes con sus ítems. La [matriz STRIDE](docs/stride-pedidos.md) describe los límites de confianza y vincula cada mitigación con su prueba. La [evidencia de evaluación](docs/evidencias/README.md) documenta la ejecución con MySQL.

## Integrantes y aportes

| Integrante | Aportes documentados en el historial |
| --- | --- |
| Alex Cuzco (`AlexDCY2004`) | Servicios originales de Usuario y Producto, entorno Docker reproducible y ajustes de stock. |
| Stiven Hernán Díaz Fonseca (`Vonchox`) | Servicio de Pedidos, integración de inventario, controles de autenticación y seguridad, y despliegue. |

## Arranque y seeds desde bases vacías

Se requiere Docker con Compose. Los scripts de seed y verificación usan Python 3.10 o posterior con su biblioteca estándar. Ejecuta los comandos desde la raíz, en la rama `pedidos`.

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
docker compose up --build --wait --wait-timeout 180
python scripts/seed_orders.py
```

1. Usuario aplica sus migraciones y carga `admin`, `operador` y `cliente` con [su seed](user-service/src/database/seed-test-users.ts).
2. Producto aplica Alembic y carga categorías y catálogo con [su seed](product-service-fast-api/app/db/seed.py).
3. `order-migrate` aplica Flyway en MySQL y asigna los permisos de ejecución. Tras el arranque saludable de Pedidos, el [seed](scripts/seed_orders.py) inicia sesión con `prueba_cliente`, obtiene los UUID vigentes de `PROD-001` y `PROD-003` y crea dos pedidos mediante la API. Los pedidos tienen una laptop y dos teclados, respectivamente. Se valida la reserva y una segunda ejecución consecutiva reutiliza los pedidos de ejemplo.

Usuario escucha en `http://127.0.0.1:3001`, Producto en `http://127.0.0.1:8000` y Pedidos en `http://127.0.0.1:8001`. Usuario y Producto exponen `/docs` en la configuración local. Pedidos expone `/actuator/health`. Las bases se conectan por la red de Docker. Los datos se conservan tras `docker compose down`.

Con los valores de ejemplo, los tres usuarios de demostración (`prueba_admin`, `prueba_operador` y `prueba_cliente`) usan `LocalTestPassword2026!`. Los valores de `.env.example` son locales y `.env` está ignorado por Git. Si cambias un puerto o `TEST_USER_PASSWORD`, configura esa misma variable en la terminal para los scripts y actualiza las variables de la colección para Postman. Conserva las contraseñas de arranque de las bases al reutilizar sus volúmenes locales.

### Actualizar un volumen MySQL de la versión anterior

Si tu proyecto Compose ya tiene un volumen creado con `orders_app` como cuenta de esquema, aprovisiona las cuentas antes del primer arranque con la nueva configuración, conservando la contraseña root que usaste al crear ese volumen.

```powershell
docker compose stop order-service
docker compose up -d --wait orders-db
docker compose exec -T orders-db sh /docker-entrypoint-initdb.d/10-accounts.sh
docker compose up --build --wait --wait-timeout 180
```

En el Compose, `orders_migrator` ejecuta DDL en `order_db` desde el contenedor de migración y asigna permisos por tabla. Pedidos recibe únicamente la cuenta `orders_app`, con `SELECT`, `INSERT` y `UPDATE` en `orders`, y `SELECT` e `INSERT` en `order_items` y `order_audit`. El `SELECT` de auditoría se usa al registrar el rechazo tardío de una reserva. La aplicación valida el esquema al iniciar y las migraciones se ejecutan antes, en el contenedor dedicado.

## Probar con Postman

1. Importa [`pruebas-por-rol.postman_collection.json`](postman/pruebas-por-rol.postman_collection.json) y ejecuta la colección en orden sobre las bases de demostración.
2. Para probar manualmente, envía `POST /api/v1/auth/login` a Usuario con `{"identifier":"prueba_cliente","password":"LocalTestPassword2026!"}`. Usa el `accessToken` de la respuesta como **Bearer Token**. Cada ejecución genera sus propios tokens.
3. Consulta `GET /api/v1/products/?page=1&limit=100` en Producto y copia el `id` de un producto activo. Envía a Pedidos `POST /api/v1/orders` con `Content-Type: application/json` y, opcionalmente, `X-Request-Id: demo-pedido-01`.

```json
{
  "items": [{"productId": "<UUID de PROD-002>", "quantity": 2}],
  "observations": "Demostración de la evaluación"
}
```

Para `PROD-002` con el precio del seed, una respuesta `201 Created` incluye `status: PENDING`, `inventoryStatus: RESERVED`, `total: 51.80` y el ítem con `quantity: 2` y `unitPrice: 25.90`. La cabecera `Location` apunta al pedido creado. Si la reserva sigue pendiente, la respuesta es `202 Accepted` y se consulta el mismo pedido para ver cómo termina.

| Solicitud a Pedidos | Rol | Resultado esperado |
| --- | --- | --- |
| `GET /api/v1/orders?page=0&size=20` | `cliente` | `200` con sus propios pedidos en `content`. |
| `GET /api/v1/orders/{id}` | Dueño, `admin` u `operador` | `200` con los ítems. Si un cliente consulta un pedido ajeno, recibe `404`. |
| `PATCH /api/v1/orders/{id}/status` con `{"status":"CONFIRMED"}` | `admin` u `operador` | `200` si la transición es válida. Un cliente recibe `403`. |
| `POST /api/v1/orders/{id}/cancel` | Dueño con rol `cliente` | `200` con `CANCELLED` y stock liberado, o `202` mientras se reintenta la devolución. |
| `POST /api/v1/orders` con cantidad `0`, sin token, o como `operador` | Según el caso | `400`, `401` y `403`, respectivamente. |
| `POST /api/v1/orders` con producto inexistente o con stock insuficiente en la validación | `cliente` | `422` o `409`, respectivamente. |

## Pruebas automatizadas y evidencia

- `mvn test` desde `order-service` ejecuta la suite rápida de JUnit. El Dockerfile ejecuta esas pruebas al construir el servicio.
- La [verificación de evaluación](docs/evidencias/README.md) explica cómo iniciar un proyecto aislado, sembrar datos y guardar la salida de la prueba end-to-end. La suite verifica los permisos, una restricción efectiva en MySQL, el estado de la base antes y después de los rechazos y la reversión de una transacción.
- El [workflow](.github/workflows/evaluacion.yml) ejecuta ambas suites en los pull requests hacia `pedidos` y `main` y adjunta la evidencia de MySQL. También se ejecuta en los pushes a `pedidos`.
