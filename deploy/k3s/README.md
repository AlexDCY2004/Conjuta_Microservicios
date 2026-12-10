# Controles de ingreso y logs de SecureShop

Los manifiestos configuran el borde de una instalación K3s con Traefik v3, un servicio interno `api-gateway` en el puerto 8080 y Loki remoto. El dominio de ejemplo es `secureshop.example`. Sustitúyelo por el dominio del despliegue y crea el secreto TLS `secureshop-tls` en el namespace `secureshop`.

1. Confirma que los pods del gateway, Usuario, Producto y Pedidos usan los nombres `api-gateway`, `user-service`, `product-service` y `order-service` en la etiqueta `app.kubernetes.io/name`. Los servicios internos usan ClusterIP. Comprueba también la etiqueta de Traefik en `kube-system` y que el CNI aplica NetworkPolicy.
2. Configura el gateway para enrutar las rutas públicas de cada API y rechazar `/api/v1/internal`. El manifiesto de Traefik excluye ese prefijo, borra el encabezado de inventario en las peticiones públicas y limita los cuerpos a 1 MiB. Las reservas viajan por la dirección interna de Producto. Conserva el secreto de inventario en Pedidos y Producto.
3. Crea `secureshop-loki` con `LOKI_HOST`, `LOKI_PORT`, `LOKI_USER` y `LOKI_PASSWORD`. Usa una credencial con permiso para enviar logs de este proyecto y retención en el sistema externo.
4. Valida `kubectl apply --dry-run=server -f deploy/k3s/` en el clúster de destino. Aplica los manifiestos después de confirmar sus servicios, etiquetas y secretos. Prueba HTTPS y HSTS desde fuera, rechazo de las rutas internas, un cuerpo mayor a 1 MiB y recepción de logs en Loki.

Traefik limita por IP las altas de pedido y Pedidos impone cinco intentos por minuto por cuenta en cada réplica. Mantén una réplica para que ese límite por cuenta sea global hasta adoptar un contador compartido. Si existe un balanceador delante de Traefik, configura sus IP de confianza antes de medir el límite por IP.

Inicia Producto con `python -m uvicorn app.main:app --host 0.0.0.0 --log-config logging.json` para emitir JSON a stdout. Usuario y Pedidos ya usan ese formato en su configuración de arranque. Fluent Bit recoge las líneas del namespace y las envía a Loki por TLS.
