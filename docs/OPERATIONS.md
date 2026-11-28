# Worker: disponibilidad y recuperación

El worker consume trabajos y llama al endpoint interno del backend. Las reglas y la idempotencia del caso permanecen en el backend.

El listener utiliza una sesión JMS transaccional. La confirmación del mensaje y el traslado de un descarte a la DLQ se realizan en la misma transacción local del broker. Las publicaciones en la DLQ son persistentes. Esto no crea una transacción distribuida con HTTP: una respuesta perdida puede provocar repetición y el backend debe reconocer el mismo trabajo.

La comprobación de disponibilidad espera HTTP 200 de `/api/v1/roles` antes de iniciar el consumo. Pausa el listener cuando esa API no responde. Una caída entre comprobaciones todavía puede causar un intento fallido, que se reintenta según la política del broker.

## Máquina existente

- JAR: `/opt/lifeline/worker.jar`.
- Configuración privada: `/etc/lifeline/worker.env`.
- Servicio: `lifeline-worker.service`.

```bash
sudo systemctl status lifeline-worker --no-pager
sudo journalctl -u lifeline-worker -n 60 --no-pager
```

No publicar el contenido del archivo de variables. No regenerar `JWT_SECRET` de manera independiente: debe coincidir con el backend. El token interno usa el sujeto `lifeline-worker` y rol de servicio.

## Recuperar un trabajo

1. Determinar si falló la publicación (`outbox FAILED`) o el procesamiento posterior (mensaje en `lifeline.case.jobs.dlq`).
2. Para el primero usar la API interna de recuperación documentada en el backend.
3. Para la DLQ usar el procedimiento del broker y mover exclusivamente el mensaje revisado, conservando `jobId`, `aggregateId` e `idempotencyKey`.
4. Confirmar que el trabajo original se procesó y hay un solo caso para la consulta.

No modificar el cuerpo para hacerlo pasar, no reenviar todos los mensajes sin revisión y no borrar la cola para resolver un error.
