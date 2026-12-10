# Evaluación conjunta

SecureShop es una tienda en línea formada por tres microservicios que se comunican entre sí. El servicio de Usuario autentica a las personas y administra sus cuentas y roles, el servicio de Producto mantiene el catálogo y el stock disponible, y el servicio de Pedidos crea y consulta las órdenes junto con sus ítems, reservando el inventario en Producto cada vez que se registra una compra.

La [matriz STRIDE](docs/stride-pedidos.md) describe los límites de confianza del sistema y relaciona cada mitigación con la prueba que la comprueba, mientras que la [evidencia de evaluación](docs/evidencias/README.md) recoge los resultados de las ejecuciones realizadas con MySQL.

## Integrantes y aportes

| Integrante | Aportes documentados en el historial |
| --- | --- |
| Alex Cuzco (`AlexDCY2004`) | Servicios originales de Usuario y Producto, entorno Docker reproducible y ajustes de stock. |
| Stiven Hernán Díaz Fonseca (`Vonchox`) | Servicio de Pedidos, integración de inventario, controles de autenticación y seguridad, y despliegue. |

## Servicios del entorno local

| Servicio | Tecnología | Base de datos | Dirección local |
| --- | --- | --- | --- |
| Usuario | NestJS y TypeORM | PostgreSQL 15 | `http://127.0.0.1:3001` |
| Producto | FastAPI y SQLAlchemy | PostgreSQL 16 | `http://127.0.0.1:8000` |
| Pedidos | Spring Boot y JPA | MySQL 8.4 | `http://127.0.0.1:8001` |

En la configuración local, Usuario y Producto publican su documentación interactiva en `/docs`, y Pedidos informa su estado en `/actuator/health`. Las bases de datos se comunican con los servicios a través de la red interna de Docker y conservan sus datos aunque se ejecute `docker compose down`.

## Puesta en marcha desde bases vacías

Para levantar el entorno se necesita Docker con Compose, y para ejecutar los scripts de seed y de verificación se necesita Python 3.10 o una versión posterior, que solo utiliza su biblioteca estándar. Todos los comandos se ejecutan desde la raíz del repositorio.

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
docker compose up --build --wait --wait-timeout 180
python scripts/seed_orders.py
```

El primer comando crea el archivo `.env` a partir de los valores de ejemplo, el segundo construye las imágenes y espera a que todos los servicios estén saludables, y el tercero carga los pedidos de ejemplo. Durante el arranque, los datos de prueba se cargan en el siguiente orden.

1. **Usuario** aplica sus migraciones y, con [su seed](user-service/src/database/seed-test-users.ts), crea los roles `admin`, `operador` y `cliente` junto con una cuenta de demostración para cada uno.
2. **Producto** aplica las migraciones de Alembic y, con [su seed](product-service-fast-api/app/db/seed.py), carga las categorías y el catálogo de productos con su precio y stock.
3. **Pedidos** aplica las migraciones de Flyway en MySQL desde el contenedor `order-migrate`, que además asigna los permisos de la cuenta de ejecución. Cuando el servicio ya está saludable, el [seed de pedidos](scripts/seed_orders.py) inicia sesión como `prueba_cliente`, obtiene los identificadores vigentes de `PROD-001` y `PROD-003` y crea, mediante la API, un pedido con una laptop y otro con dos teclados, comprobando que el stock de ambos quede reservado. Si el script se ejecuta de nuevo, reutiliza esos mismos pedidos en lugar de duplicarlos.

De esta forma, los datos son coherentes entre los tres servicios, porque los pedidos pertenecen a un usuario real de Usuario y sus precios y cantidades provienen del catálogo de Producto.

## Credenciales de demostración

Con los valores de `.env.example`, las tres cuentas de prueba (`prueba_admin`, `prueba_operador` y `prueba_cliente`) usan la contraseña `LocalTestPassword2026!`. Estas credenciales existen únicamente para el entorno local y no deben usarse en ningún otro lugar.

El archivo `.env.example` solo contiene valores de ejemplo, y el archivo `.env` con los valores reales está excluido del repositorio mediante `.gitignore`. Si se cambia un puerto o la variable `TEST_USER_PASSWORD`, es necesario definir el mismo valor en la terminal antes de ejecutar los scripts y actualizar las variables de la colección de Postman. Al reutilizar los volúmenes locales también deben conservarse las contraseñas con las que se crearon las bases de datos.

## Actualizar un volumen MySQL de una versión anterior

En la versión anterior del proyecto, `orders_app` era la única cuenta de MySQL. Si el volumen de Pedidos se creó con esa versión, el contenedor `order-migrate` falla con el mensaje `Access denied for user 'orders_migrator'`, porque MySQL solo crea las cuentas cuando el volumen está vacío. Para solucionarlo, se deben crear las cuentas antes del arranque, conservando la contraseña root con la que se creó el volumen.

```powershell
docker compose stop order-service
docker compose up -d --wait orders-db
docker compose exec -T orders-db sh /docker-entrypoint-initdb.d/10-accounts.sh
docker compose up --build --wait --wait-timeout 180
```

Con esta configuración, la cuenta `orders_migrator` ejecuta las migraciones de `order_db` desde el contenedor dedicado y asigna los permisos tabla por tabla. Pedidos solo recibe la cuenta `orders_app`, que puede consultar, insertar y actualizar en `orders`, y únicamente consultar e insertar en `order_items` y `order_audit`. La consulta sobre la auditoría se usa al registrar el rechazo tardío de una reserva, y la aplicación valida el esquema al iniciar sin modificarlo.

## Consultar los endpoints de Pedidos

La forma más rápida de probar todos los casos es importar la colección [`pruebas-por-rol.postman_collection.json`](postman/pruebas-por-rol.postman_collection.json) en Postman y ejecutarla en orden sobre las bases de demostración.

Para hacerlo manualmente, primero se inicia sesión en Usuario con `POST /api/v1/auth/login` enviando el cuerpo `{"identifier":"prueba_cliente","password":"LocalTestPassword2026!"}`, y el `accessToken` de la respuesta se usa como **Bearer Token** en las siguientes solicitudes. Luego se consulta `GET /api/v1/products/?page=1&limit=100` en Producto para copiar el `id` de un producto activo, y con ese dato se envía a Pedidos un `POST /api/v1/orders` con la cabecera `Content-Type: application/json` y, si se desea rastrear la solicitud, la cabecera `X-Request-Id: demo-pedido-01`.

```json
{
  "items": [{"productId": "<UUID de PROD-002>", "quantity": 2}],
  "observations": "Demostración de la evaluación"
}
```

Con el precio cargado por el seed para `PROD-002`, la respuesta esperada es `201 Created`, con `status: PENDING`, `inventoryStatus: RESERVED`, `total: 51.80` y un ítem con `quantity: 2` y `unitPrice: 25.90`, además de la cabecera `Location` que apunta al pedido creado. Si la reserva de stock todavía no ha terminado, la respuesta es `202 Accepted`, y basta con consultar el mismo pedido unos segundos después para conocer su resultado.

La siguiente tabla resume las respuestas esperadas según la solicitud y el rol de quien la envía.

| Solicitud a Pedidos | Rol | Resultado esperado |
| --- | --- | --- |
| `GET /api/v1/orders?page=0&size=20` | `cliente` | `200` con sus propios pedidos en `content`. |
| `GET /api/v1/orders/{id}` | Dueño, `admin` u `operador` | `200` con los ítems, o `404` si un cliente consulta un pedido ajeno. |
| `PATCH /api/v1/orders/{id}/status` con `{"status":"CONFIRMED"}` | `admin` u `operador` | `200` si la transición es válida, o `403` si la envía un cliente. |
| `POST /api/v1/orders/{id}/cancel` | Dueño con rol `cliente` | `200` con `CANCELLED` y el stock liberado, o `202` mientras se reintenta la devolución. |
| `POST /api/v1/orders` con cantidad `0`, sin token o como `operador` | Según el caso | `400`, `401` y `403`, respectivamente. |
| `POST /api/v1/orders` con un producto inexistente o sin stock suficiente | `cliente` | `422` o `409`, respectivamente. |

## Pruebas automatizadas y evidencias

El proyecto cuenta con tres niveles de pruebas. La suite rápida de JUnit se ejecuta con `mvn test` desde la carpeta `order-service`, y el Dockerfile de Pedidos la vuelve a ejecutar cada vez que se construye la imagen, de modo que una imagen con pruebas fallidas no llega a generarse.

La verificación end-to-end, descrita en la [guía de evidencias](docs/evidencias/README.md), levanta un proyecto aislado con bases vacías, carga los datos y guarda la salida de cada comprobación. Esta suite revisa los permisos de las cuentas, una restricción efectiva de MySQL, el estado de la base antes y después de cada rechazo y la reversión completa de una transacción. La colección de Postman, por su parte, recorre los casos por rol desde el punto de vista de un cliente de la API.

Los resultados de las tres suites están guardados en [docs/evidencias](docs/evidencias/README.md), y el [workflow de evaluación](.github/workflows/evaluacion.yml) vuelve a ejecutar las pruebas en cada pull request hacia `pedidos` y `main`, así como en cada push a `pedidos`, adjuntando la evidencia de MySQL como resultado.
