# Arquitectura Distribuida — Smart Grid AMI

Implementación distribuida de la solución Smart Grid AMI (alcance R4 y R7) basada en **ZeroC Ice (`3.7.10`)**, **Apache Kafka (`3.7.1`)**, **Spring Boot (`3.5.16`)** y **PostgreSQL 16.6**, conservando intacta la lógica de dominio en `src/comun`.

## 1. Módulos implementados

| Módulo Gradle | Nodo del diagrama | Entorno | Responsabilidad |
|---|---|---|---|
| `contratos-ice` (módulo compartido, `src/contratos-ice`) | Contratos Slice | Java 17 + Ice | Compila `slice/*.ice` con `slice2java` y provee `IceHelper`; lo usan también el simulador y el monolito |
| `broker-config` | `MessageBroker` | Java 17 + Kafka | Constantes de tópicos (`KafkaTopics`), DTOs (`KafkaEvents`) y `kafka/topics.sh` |
| `ingestion` | `Ingestion` | JVM-17 puro + Ice | `TelemetryIngestorI`, `IngestionProxy`, `DatagramBatchValidator`, `IdempotentReceiver`, `KafkaEventProducer` |
| `processing` | `TelemetryProcessing` | Spring Boot + Ice + Kafka | `TelemetryEventProcessor`, `Pipeline` (6 etapas), `PersistenceAPI` (JDBC/Ice), `NetworkStateCache`, `StatePublisher` |
| `cod` | `COD` | Spring Boot + Tomcat + Ice | `MonitoringObserverI`, `SseEmitterManager` (SSE), `ConsoleController`, `EstadoController`, `UsersManagement` (`OrganizationDB`) |
| `operative-storage` | `OperativeStorage` | Spring Boot + Ice + PostgreSQL | `PersistenceServiceI` expone `PersistenceAPI` como servant Ice sobre `catalogo` y `operacion`; el thread pool de Ice se configura con `SMARTGRID_ICE_POOL_SIZE` y `_SIZE_MAX` (por defecto 8 y 32): con el valor por defecto de Ice (1 hilo) serializa las llamadas de todo Processing |
| `analytics` | `Analytics` y `ETL-Ingestor` | Spring Boot + Ice + PostgreSQL (DataWarehouse) | `ReportsCoordinatorI` y `CoordinadorAnalisis` (reparto, plazos, idempotencia), `AnalisisServicio`, `ReportsServiceI`, `AnalisisRepository`; con el perfil `precarga`, `EtlIngestor` |
| `worker` | `Worker` (AnalyticsWorker) | Java 17 puro + Ice + JDBC | `Worker` (bucle de tareas), `LectorJdbc` (cursor en streaming de la partición de un mes), `CoordinadorIce` |

## 2. Contratos Slice (`src/contratos-ice/slice/`)

- `Telemetry.ice`: `TelemetryIngestor.submitDatagramBatch` y `submitFieldReport` (síncronos).
- `StateObserver.ice`: `StatePublisher.subscribe` / `unsubscribe` (síncrono) y `MonitoringObserver.notifyStateChange` (asíncrono AMI).
- `Persistence.ice`: `PersistenceService` (`insertNewReadings`, `insertEvents`, `insertEventIfNew`, `saveStates`, `recordStateChanges`, `loadAllStates`).
- `Analytics.ice`: R7 (ADR 0019). `ReportsCoordinator` (`registerWorker`, `nextTask`, `submitPartialResult`, `reportTaskFailure`) lo usan los workers; `ReportsService` (`startAnalysis`, `getExecution`, `listExecutions`, `getTransformerBalance`, `getCircuitBalance`, `getCriticals`) lo usa la COD. Los montos viajan como texto decimal y un valor sin definir es la cadena vacía.

## 3. Tópicos Kafka y semántica de entrega

| Tópico | Clave de partición | Propósito |
|---|---|---|
| `telemetria` | `transformadorId` | Datagramas regulares |
| `eventos-criticos` | `transformadorId` | Datagramas cuyo código tiene `ruta_prioritaria=true` en `estados-evento.csv` (hoy `LAST_GASP` y `TAMPER_ALARM`); no depende de la prioridad del código |
| `reportes-campo` | `transformadorId` | Reportes de cuadrillas |

- **Emisor → Ingestion:** síncrono por Ice; at-least-once con `Outbox`.
- **Ingestion → Kafka:** productor idempotente (`acks=all`, `enable.idempotence=true`).
- **Kafka → Processing:** commit manual (`AckMode.MANUAL_IMMEDIATE`) solo después de confirmar la transacción en BD.
- **Processing → OperativeStorage:** `ON CONFLICT (datagrama_id) DO NOTHING` garantiza idempotencia.
- **Processing → COD:** callback asíncrono Ice (`notifyStateChangeAsync`); el COD entrega actualizaciones en tiempo real a los navegadores vía **SSE** (`/api/v1/estado/stream`), filtradas por los circuitos asignados al operador.

## 4. Varias instancias y suscripción del COD

- **Ingestion y TelemetryProcessing** admiten varias instancias (`2..*`). Las de Processing comparten el grupo de consumidores
  `telemetry-processing-group` y se reparten las 16 particiones de los tres tópicos (8 + 4 + 4).
- Cada instancia de Processing solo notifica los cambios de las particiones que consume, así que el **COD se suscribe a todas**
  (`SMARTGRID_STATE_PUBLISHER_PROXIES`) y se vuelve a suscribir cada `SMARTGRID_SUBSCRIBE_RETRY_MS` (5 s). Cada suscripción
  devuelve el estado completo.
- `ElementState` lleva `causeId`, `causeKind` y `causeEmittedAt` (el datagrama o reporte que causó el cambio). El COD aplica un
  cambio solo si es más nuevo que el que tiene (por `since`, con el desempate del ADR 0008).
- Endpoints y proxies se configuran por variable de entorno; ver [docs/despliegue-sala.md](../../docs/despliegue-sala.md).

## 5. Métricas

Contadores de Ingestion y Processing (en el log) y gauge del COD (`/actuator/metrics`); ver [ADR 0018](../../docs/adr/0018-metricas-distribuido.md).

## 6. R7: Master-Worker (ADR 0019)

1. **Precarga (una vez):** `EtlIngestor` (perfil `precarga` de `analytics`) carga el año en `analitica.lectura_historica` del
   **DataWarehouse**, un PostgreSQL propio (puerto 5435, solo el esquema `analitica`). Su tiempo se reporta aparte (ADR 0012).
2. **Ejecución:** `ReportsService.startAnalysis` crea la fila en `analitica.ejecucion` (`DISTRIBUIDO`) y deja 12 tareas, una por mes.
   Una segunda ejecución simultánea da `AnalysisInProgressException` (409 en la COD).
3. **Reparto:** cada `Worker` pide tareas (`nextTask`), lee la partición del mes con un cursor en streaming, acumula la potencia
   en vatios enteros con `AcumuladorPotencia` de `comun` y devuelve un `PartialResult` tipado. Una tarea sin resultado tras
   `SMARTGRID_ANALYTICS_TASK_TIMEOUT_MS` (120 s) vuelve a la cola; un resultado repetido se ignora; una tarea que falla 3 veces
   deja la ejecución `FALLIDA`.
4. **Cierre:** con los 12 parciales, el coordinador calcula con `AnalisisAnual` de `comun` (la misma lógica del monolito) y
   guarda `energia_mensual`, balances y críticos en una transacción.
5. **Hacia la COD (ADR 0014):** `/api/v1/analisis/**` y `/consola/r7` de la COD llaman al `ReportsService` y devuelven el mismo
   JSON que el monolito; si el nodo no responde, 503.

Prueba de extremo a extremo: `R7DistribuidoTest` (PostgreSQL real, servidor Ice y workers reales) da las 960 filas de la
referencia y los cinco críticos con 1 worker, con 2 y con un worker que se cuelga a mitad.

## 7. Pendiente

- Mediciones del análisis anual (P7) y el análisis con el archivo completo de 47 GB: ver [docs/plan-experimental.md](../../docs/plan-experimental.md).
