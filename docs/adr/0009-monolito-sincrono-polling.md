# 0009 Monolito síncrono sin colas, consola por polling

- Estado: Aceptado
- Fecha: 2026-11-24

## Contexto
El enunciado exige una línea base en un único proceso, sin colas ni distribución de carga.

## Decisión
Recepción → validación → persistencia → estado en llamadas síncronas en memoria. La consola consulta el estado cada 1–2 s (polling).

### Transporte: ZeroC Ice (2026-11-27)
Para comparar ambos backends en la misma condición de transporte, el monolito recibe también por ZeroC Ice, con el mismo
Slice (`src/contratos-ice/slice/Telemetry.ice`) que el distribuido. El servant `TelemetryIngestor` del monolito es
síncrono: valida, clasifica, persiste y actualiza el estado en el hilo del thread pool del adapter antes de responder,
sin colas ni hilos adicionales. El **thread pool del adapter es la línea base de concurrencia** y se configura con
`Ice.ThreadPool.Server.Size` y `SizeMax` (`SMARTGRID_ICE_POOL_SIZE` y `SMARTGRID_ICE_POOL_SIZE_MAX`, por defecto 8 y 32);
queda registrado con cada corrida. HTTP se mantiene para las pruebas y la consola.

## Alternativas consideradas
- SSE u Observer en la consola: metería un patrón en la línea base.
- Medir el monolito por HTTP y el distribuido por Ice: la diferencia incluiría el transporte y no solo la arquitectura.

## Consecuencias
La diferencia de latencia con el distribuido (SSE + Observer) se mide en el escenario QAW 3.
