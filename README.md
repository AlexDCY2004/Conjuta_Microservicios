# Conjunta Microservicios

## Arranque local de los tres servicios

Requisitos: Docker Desktop con Compose habilitado. No necesitas instalar Node.js,
Python, Java ni Maven en la computadora anfitriona.

Desde la raíz del repositorio ejecuta:

```powershell
docker compose up --build
```

Compose construye y arranca PostgreSQL de Usuario y Producto, MySQL de Pedidos y
los tres microservicios. Ejecuta las migraciones, carga el catálogo de prueba y
crea las cuentas de prueba de Usuario automáticamente. La primera compilación
puede tardar varios minutos. Deja esa terminal abierta; para detener los
servicios usa `Ctrl+C`.

URLs locales:

- Usuario: <http://localhost:3001/docs>
- Producto: <http://localhost:8000/docs>
- Salud de Producto: <http://localhost:8000/health>
- Pedidos: <http://localhost:8001/actuator/health>

### Cuentas locales de prueba

Las tres cuentas se crean en la base de pruebas `secure_shop_user_test`:

| Rol | Usuario |
| --- | --- |
| Admin | `prueba_admin` |
| Operador | `prueba_operador` |
| Cliente | `prueba_cliente` |

Contraseña local predeterminada: `LocalTestPassword2026!`. Puedes sustituirla
con la variable de entorno `TEST_USER_PASSWORD` antes de iniciar Compose.

La suite importable de Postman está en
[`postman/pruebas-por-rol.postman_collection.json`](./postman/pruebas-por-rol.postman_collection.json).
Su variable `rolePassword` ya usa la contraseña local predeterminada. Si
cambias `TEST_USER_PASSWORD`, actualiza también esa variable y ejecuta la
colección completa en orden.

### Persistencia y configuración

Los datos persisten en volúmenes Docker aunque detengas los servicios. Para
volver a arrancarlos, usa `docker compose up -d`; para reconstruir después de
cambiar código, usa `docker compose up --build`.

Esta configuración es exclusivamente para desarrollo y pruebas locales. Usa
credenciales y secretos propios para cualquier entorno compartido o producción.
No publiques los puertos de las bases de datos ni reutilices las credenciales
predeterminadas fuera de tu máquina.