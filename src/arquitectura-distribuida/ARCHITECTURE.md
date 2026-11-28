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
| `operative-storage` | `OperativeStorage` | Spring Boot + Ice + PostgreSQL | `PersistenceServiceI` expone `PersistenceAPI` como servant Ice sobre `catalogo` y `operacion` |

## 2. Contratos Slice (`src/contratos-ice/slice/`)

- `Telemetry.ice`: `TelemetryIngestor.submitDatagramBatch` y `submitFieldReport` (síncronos).
- `StateObserver.ice`: `StatePublisher.subscribe` / `unsubscribe` (síncrono) y `MonitoringObserver.notifyStateChange` (asíncrono AMI).
- `Persistence.ice`: `PersistenceService` (`insertNewReadings`, `insertEvents`, `insertEventIfNew`, `saveStates`, `recordStateChanges`, `loadAllStates`).
- `Analytics.ice`: esbozo para fase futura Master-Worker (`ReportsCoordinator`, `AnalyticsWorkerCallback`).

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

## 6. Pendiente

- **R7 (Analytics, Worker, DataWarehouse y ETL-Ingestor):** en desarrollo; hoy solo existe el esbozo `Analytics.ice`.

