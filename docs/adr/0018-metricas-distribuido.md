# 0018 Métricas de la arquitectura distribuida

- Estado: Aceptado
- Fecha: 2026-11-28

## Contexto
El ADR 0008 exige que ambos backends expongan la métrica de códigos de evento desconocidos, y los experimentos
(`plan-experimental.md`) necesitan conciliar y medir tiempos de procesamiento en los dos. El monolito usa Actuator y
Micrometer (ADR 0016). El distribuido no tenía ninguna métrica. Sus nodos no son todos iguales: el COD es una aplicación web;
TelemetryProcessing y OperativeStorage son procesos Spring sin servidor web; Ingestion es Java puro con Ice (ADR 0017).

## Decisión
- **Mismos nombres que el monolito**, con el prefijo `distribuido.` en lugar de `monolito.`:

  | Métrica | Nodo | Tipo |
  |---|---|---|
  | `distribuido.lote.procesamiento` | Processing | timer: de la recepción del evento de Kafka al fin de la transacción |
  | `distribuido.datagramas{resultado=aceptado\|duplicado}` | Processing | contador (se cuenta al terminar la transacción) |
  | `distribuido.eventos.desconocidos` | Processing | contador (se cuenta después del commit) |
  | `cod.sse.clientes` | COD | gauge: navegadores con el stream SSE abierto |
  | aceptados, duplicados, rechazados, desconocidos y errores del broker | Ingestion | contadores propios |

- **COD:** `spring-boot-starter-actuator`. `/actuator/metrics` solo para ADMINISTRADOR; `/actuator/health` abierto (como en el monolito).
- **TelemetryProcessing:** `io.micrometer:micrometer-core` (gestionada por el BOM de Spring Boot, sin versión propia) con un
  `SimpleMeterRegistry`. **No se agrega un servidor web** (Tomcat) a un nodo que no lo necesita y que se mide bajo carga; el
  resumen de los contadores se escribe en el log cada `SMARTGRID_METRICAS_LOG_SEG` segundos (30 por defecto) y al apagar.
- **Ingestion:** sin dependencias nuevas; `LongAdder` y el mismo resumen periódico en el log.
- **OperativeStorage:** sin métricas propias; solo persiste lo que le envía Processing, que ya cuenta.
- Las conciliaciones y latencias siguen calculándose con `operacion.lectura` (`emitido_en`, `recibido_en`, `persistido_en`),
  igual que en el monolito.

## Alternativas consideradas
- Actuator con servidor web en todos los nodos: agrega Tomcat a Processing y OperativeStorage solo para leer contadores.
- Un registro externo (Prometheus): fuera de alcance, igual que en el ADR 0016.
- Solo logs sin contadores: no permite comparar con el monolito ni verificar el requisito del ADR 0008.

## Consecuencias
- Dependencias nuevas: `spring-boot-starter-actuator` (COD) y `micrometer-core` (Processing); ambas gestionadas por el BOM de Spring Boot 3.5.16.
- Los contadores de Processing y de Ingestion se leen en el log, no por HTTP; los scripts de métricas deben recogerlos del log
  (`DIR_LOGS/processing-*.log`, `ingestion-*.log`) si los necesitan.
- Ingestion cuenta como aceptado solo lo que se publicó en Kafka; un lote que falla por el broker cuenta un error y sus
  datagramas no cuentan como aceptados ni quedan registrados como vistos, de modo que el reintento del emisor se procesa.
