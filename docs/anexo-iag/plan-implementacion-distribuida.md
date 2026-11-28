> **Documento histórico (2026-11-27).** Plan inicial generado con IA para la arquitectura distribuida. Fue reemplazado por
> [ARCHITECTURE.md](../../src/arquitectura-distribuida/ARCHITECTURE.md) y los ADR [0011](../adr/0011-kafka-arquitectura-distribuida.md) y
> [0017](../adr/0017-zeroc-ice-middleware.md). **No refleja la implementación actual**: menciona Ice 3.8 (se usa 3.7.10), el módulo
> `common-ice` y `slice/` dentro del distribuido (hoy `contratos-ice`), Kafka 3.7.0 y un clúster de 3 brokers (en el laboratorio
> corre uno). Se conserva como evidencia del proceso (regla 11 de AGENTS.md).

# Plan de Implementación — Arquitectura Distribuida Smart Grid AMI

> [!IMPORTANT]
> **Alcance primario:** nodos **Ingestion**, **MessageBroker (Kafka)**, **TelemetryProcessing** y **COD**.  
> **Alcance secundario (esbozo para fases futuras):** Measurements, Macromeasurements, OperatorTerminal, Analytics, Worker, DataWarehouse, OperativeStorage.  
> **Middleware:** ZeroC Ice 3.8 para comunicación entre devices/componentes; Apache Kafka para el Message Broker.

---

## 1. Visión general de la distribución

### 1.1 Principio rector
> El monolito define **qué** hace el sistema. El diagrama de deployment define **dónde y cómo** se distribuye. No se rediseña la lógica de dominio.

```mermaid
flowchart LR
  subgraph "Emisores (futuro)"
    M["Measurements\n(SmartMeter)"]
    MM["Macromeasurements\n(Macrometer + Outbox)"]
    FT["FieldTerminal\n(MaintenanceAPP + Outbox)"]
  end
  subgraph "Fase 1 — Alcance primario"
    ING["Ingestion\n(Ice Server)"]
    KB["MessageBroker\n(Kafka)"]
    TP["TelemetryProcessing\n(Kafka Consumer)"]
    COD["COD\n(Spring Boot + SSE)"]
  end
  subgraph "Almacenamiento"
    OS["OperativeStorage\n(PostgreSQL)"]
  end
  subgraph "Analítica (futuro)"
    AN["Analytics\n(Master)"]
    WK["Worker\n(AnalyticsWorker)"]
    DW["DataWarehouse\n(PostgreSQL)"]
  end

  MM -->|"Ice: submitDatagramBatch"| ING
  FT -->|"Ice: submitFieldReport"| ING
  ING -->|"Kafka: produce"| KB
  KB -->|"Kafka: consume"| TP
  TP -->|"JDBC / PersistenceAPI"| OS
  TP -->|"Ice callback: notifyState"| COD
  COD -->|"SSE"| Browser["Navegador"]
  AN -->|"Ice: consultGridInfo"| OS
  AN -->|"Ice: getTask"| WK
  WK -->|"Ice: addPartialResult"| AN
  AN -->|"bulkLoad"| DW
```

### 1.2 Correspondencia monolito → componentes distribuidos

| Componente del monolito | Paquete actual | Nodo distribuido | Componente destino |
|---|---|---|---|
| `IoTReceiver` (controlador HTTP) | `recepcion` | Ingestion | `TelemetryIngestor` (servidor Ice) |
| `RecepcionService` (validación + orquestación) | `recepcion` | Ingestion | `IngestionProxy` + `DatagramBatchValidator` + `IdempotentReceiver` |
| `ProcesadorLote` (transacción) | `recepcion` | — | Se divide: validación en Ingestion, procesamiento en Processing |
| `ValidadorDatagramas`, `ValidadorReportes` | `procesamiento` | Ingestion | `DatagramBatchValidator` |
| `TelemetryProcessor` (inserción) | `procesamiento` | Processing | `PersistenceAPI` via JDBC |
| `CriticalEventManager` (eventos + estado) | `eventos` | Processing | `TelemetryEventProcessor` (Pipeline) |
| `CurrentStatusCache` | `estado` | Processing | `StatePublisher` (notifica por Ice callback) |
| `EstadoService`, `EstadoController` | `consola` | COD | `MonitoringObserver` + `UI` |
| `ConsolaController`, templates | `consola` | COD | `UI` (Thymeleaf + SSE) |
| Usuarios, seguridad | `usuarios` | COD | `UsersManagement` |
| `AnalisisService` | `analitica` | Analytics (futuro) | `ReportsCoordinator` + `ReportsService` |

---

## 2. Estructura del repositorio

```
src/arquitectura-distribuida/
├── slice/                           # Contratos Slice (.ice) compartidos
│   ├── Telemetry.ice                # Interfaces de ingestión
│   ├── StateObserver.ice            # Observer: StatePublisher ↔ MonitoringObserver
│   ├── Analytics.ice                # Master-Worker (futuro)
│   └── Persistence.ice              # PersistenceAPI (futuro)
├── ingestion/                       # Nodo Ingestion (módulo Gradle)
│   ├── build.gradle
│   └── src/main/java/co/edu/smartgrid/distribuida/ingestion/
│       ├── IngestionApp.java                # Main: arranca Ice Communicator
│       ├── TelemetryIngestorI.java          # Impl del servant Ice (recibe lotes/reportes)
│       ├── IngestionProxy.java              # Fachada que desacopla emisores del procesamiento
│       ├── DatagramBatchValidator.java      # Validación de lotes (reutiliza comun.Topologia)
│       ├── IdempotentReceiver.java          # Deduplicación por id (Bloom + set en memoria o cache)
│       ├── EventProducer.java               # Productor Kafka
│       └── config/                          # Propiedades Ice + Kafka
├── broker-config/                   # Módulo con configuración Kafka (topics, scripts)
│   ├── build.gradle
│   ├── kafka/
│   │   ├── topics.sh                # Creación de topics
│   │   └── kafka.properties         # Propiedades del broker
│   └── src/main/java/co/edu/smartgrid/distribuida/broker/
│       └── KafkaTopics.java         # Constantes de topics compartidas
├── processing/                      # Nodo TelemetryProcessing (módulo Gradle)
│   ├── build.gradle
│   └── src/main/java/co/edu/smartgrid/distribuida/processing/
│       ├── ProcessingApp.java               # Main: Spring Boot + Ice Communicator
│       ├── TelemetryEventProcessor.java     # Consumidor Kafka → Pipeline
│       ├── Pipeline.java                    # Pipeline de etapas (ver sección 5.3)
│       ├── PersistenceAPI.java              # Acceso a PostgreSQL (JDBC)
│       ├── StatePublisher.java              # Publica cambios de estado vía Ice callback
│       └── config/
├── cod/                             # Nodo COD (módulo Gradle, Spring Boot)
│   ├── build.gradle
│   └── src/main/java/co/edu/smartgrid/distribuida/cod/
│       ├── CodApp.java                      # Main: Spring Boot + Ice adapter
│       ├── MonitoringObserverI.java         # Servant Ice: recibe notificaciones
│       ├── SseEmitterManager.java           # Gestiona SSE hacia navegadores
│       ├── ConsoleController.java           # UI (Thymeleaf + Leaflet, reutiliza templates)
│       ├── EstadoController.java            # GET /api/v1/estado (SSE)
│       ├── UsersManagement.java             # Sesión, roles, CRUD
│       └── config/
├── common-ice/                      # Módulo con utilidades Ice compartidas
│   ├── build.gradle
│   └── src/main/java/co/edu/smartgrid/distribuida/ice/
│       ├── IceHelper.java                   # Inicialización, shutdown hooks
│       └── generated/                       # Código generado por slice2java (output)
└── docker/
    ├── docker-compose.yml           # Compose completo: Kafka, Zookeeper/KRaft, PostgreSQL, nodos
    └── kafka/
        └── server.properties
```

### 2.1 Módulos Gradle

Se agregan al `settings.gradle` como subproyectos dentro de `src/arquitectura-distribuida/`:

| Módulo | Tipo | Dependencias |
|---|---|---|
| `slice` | java-library (generado) | ZeroC Ice 3.8 runtime |
| `common-ice` | java-library | `slice`, Ice runtime |
| `broker-config` | java-library | Kafka clients |
| `ingestion` | application | `comun`, `common-ice`, `broker-config` |
| `processing` | spring-boot application | `comun`, `common-ice`, `broker-config`, Spring Boot, Kafka, JDBC, PostgreSQL |
| `cod` | spring-boot application | `comun`, `common-ice`, Spring Boot, Thymeleaf, Security, SSE |

> [!NOTE]
> `ingestion` **no usa Spring Boot**: es un proceso Ice puro (sin web framework), como indica el diagrama.  
> `processing` y `cod` sí usan Spring Boot (ADR 0002) para la persistencia y la UI respectivamente.

---

## 3. Contratos Slice (.ice)

### 3.1 `Telemetry.ice` — Ingestión

```ice
// slice/Telemetry.ice
module smartgrid {
module telemetry {

    // DTO: un datagrama individual
    struct DatagramDto {
        string id;              // UUID como string
        string meterId;         // SM-xxxx o MACRO-T-xxx
        string transformerId;   // T-xxx
        string timestamp;       // ISO-8601 UTC
        double voltageRms;
        double activePowerKw;
        double accumulatedEnergyKwh;
        string eventCode;       // NORMAL, VOLTAGE_SAG, etc.
        string emittedAt;       // ISO-8601 UTC
    };

    sequence<DatagramDto> DatagramSeq;

    // DTO: lote de datagramas
    struct DatagramBatchDto {
        string batchId;         // UUID como string
        string emittedAt;
        DatagramSeq datagrams;
    };

    // DTO: resultado de un datagrama individual
    struct DatagramResult {
        string id;
        string status;          // ACCEPTED, DUPLICATE, REJECTED
        string reason;          // null si no es rejected
    };

    sequence<DatagramResult> DatagramResultSeq;

    // Respuesta del lote
    struct BatchResponse {
        string batchId;
        DatagramResultSeq results;
    };

    // DTO: reporte de campo
    struct FieldReportDto {
        string id;
        string crewId;
        string transformerId;
        string meterId;         // puede ser vacío
        string fieldEventType;
        string occurredAt;
        string emittedAt;
        string externalRef;     // puede ser vacío
        string originalDate;    // puede ser vacío
    };

    struct FieldReportResponse {
        string id;
        string result;          // ACCEPTED, DUPLICATE, REJECTED
        string reason;
    };

    // Interfaz provista por Ingestion
    interface TelemetryIngestor {
        // Síncrona: el emisor necesita saber si se aceptó
        BatchResponse submitDatagramBatch(DatagramBatchDto batch);
        FieldReportResponse submitFieldReport(FieldReportDto report);
    };

};
};
```

### 3.2 `StateObserver.ice` — Observer (Processing ↔ COD)

```ice
// slice/StateObserver.ice
module smartgrid {
module observer {

    // Estado de un elemento (dispositivo, transformador o circuito)
    struct ElementState {
        string elementType;     // DISPOSITIVO, TRANSFORMADOR, CIRCUITO
        string elementId;
        string state;           // NORMAL, ADVERTENCIA, CORTE, SOSPECHA_FRAUDE
        string since;           // ISO-8601 UTC
    };

    sequence<ElementState> ElementStateSeq;

    // Notificación de cambio de estado
    struct StateUpdate {
        string transformerId;   // para filtro por zona
        string circuitId;
        ElementStateSeq changes;
    };

    // Callback que implementa el COD (MonitoringObserver)
    interface MonitoringObserver {
        // AMI/AMD: asíncrono, Processing no se bloquea
        void notifyStateChange(StateUpdate update);
    };

    // Interfaz provista por Processing para suscripción
    interface StatePublisher {
        void subscribe(string observerId, MonitoringObserver* observer);
        void unsubscribe(string observerId);
    };

};
};
```

### 3.3 `Analytics.ice` — Master-Worker (futuro)

```ice
// slice/Analytics.ice — esbozo para fase futura
module smartgrid {
module analytics {

    struct AnalyticsTask {
        string taskId;
        string executionId;
        // partición: rango de transformadores o meses
        string partitionKey;
        string partitionValue;
    };

    struct PartialResult {
        string taskId;
        string executionId;
        string workerId;
        // datos serializados del resultado parcial
        string payload;
    };

    // Worker obtiene y devuelve tareas
    interface ReportsCoordinator {
        AnalyticsTask getTask(string workerId);
        void subscribeWorker(string workerId);
        void addPartialResult(PartialResult result);
    };

    // Callback: el coordinador notifica al worker
    interface AnalyticsWorkerCallback {
        void notify(string message);
    };

};
};
```

---

## 4. Nodo Ingestion — Diseño detallado

### 4.1 Componentes y responsabilidades

```mermaid
flowchart LR
    subgraph "Ingestion (JVM-17, proceso Ice)"
        IP["IngestionProxy\n(fachada)"] --> TI["TelemetryIngestorI\n(servant Ice)"]
        TI --> DBV["DatagramBatchValidator\n(validación)"]
        DBV --> IR["IdempotentReceiver\n(deduplicación)"]
        IR --> EP["EventProducer\n(Kafka producer)"]
    end
    Emisor["Macrometer / FieldTerminal"] -->|"Ice: submitDatagramBatch\nsubmitFieldReport"| IP
    EP -->|"Kafka: produce"| Kafka["MessageBroker"]
```

### 4.2 Flujo de un lote

1. El emisor (Macrometer/FieldTerminal) invoca `submitDatagramBatch(batch)` vía proxy Ice.
2. `TelemetryIngestorI` delega a `IngestionProxy` que orquesta el flujo.
3. `DatagramBatchValidator`:
   - Valida estructura del lote (no vacío, ≤ 1000, `batchId` presente).
   - Valida cada datagrama: campos requeridos, formato, transformadorId en la topología (`comun.Topologia`), potencia en rango. **Reutiliza la misma lógica** que `ValidadorDatagramas` del monolito.
   - Separa válidos de rechazados.
4. `IdempotentReceiver`:
   - Verifica si el `id` del datagrama ya fue visto (Bloom filter + set acotado en memoria, o caché TTL). En la versión distribuida, la deduplicación **definitiva** la hace la BD (`ON CONFLICT`), pero el receptor descarta duplicados evidentes para no saturar Kafka.
   - Si el lote entero fue visto (`batchId`), lo descarta.
5. `EventProducer`:
   - Serializa los datagramas válidos como eventos Kafka (JSON, clave = `transformerId`).
   - Publica en el topic correspondiente (`telemetria` o `eventos-criticos` según el código de evento).
   - Los reportes de campo van al topic `reportes-campo`.
   - Productor idempotente (`enable.idempotence=true`).
6. Responde al emisor con `BatchResponse` (aceptados/duplicados/rechazados). El emisor solo quita el lote de su Outbox si recibe esta respuesta.

### 4.3 Semántica de entrega

| Tramo | Semántica | Mecanismo |
|---|---|---|
| Emisor → Ingestion | At-least-once | Outbox del emisor + reintento hasta recibir `BatchResponse` |
| Ingestion → Kafka | At-least-once | Productor idempotente, `acks=all` |
| Lote → respuesta Ice | Síncrona | El emisor se bloquea hasta recibir la respuesta |

### 4.4 Configuración Ice

```properties
# ingestion.cfg
TelemetryIngestor.Endpoints=tcp -h 0.0.0.0 -p 10000
Ice.ThreadPool.Server.Size=4
Ice.ThreadPool.Server.SizeMax=20
```

### 4.5 Decisión: protocolo de entrada

Ingestion expone un **servicio Ice** (`TelemetryIngestor`). El simulador necesitará un `TransporteIce` (futuro) para enviar lotes por Ice en lugar de HTTP. Mientras tanto, para testing se puede usar un adaptador HTTP mínimo que traduce a la invocación Ice local.

> [!WARNING]
> El simulador actual solo tiene `TransporteHttp`. La implementación del `TransporteIce` para el simulador se deja como tarea vinculada pero separada. Para las pruebas de integración del nodo Ingestion se usará un cliente Ice de prueba.

---

## 5. Nodo TelemetryProcessing — Diseño detallado

### 5.1 Componentes y responsabilidades

```mermaid
flowchart LR
    subgraph "TelemetryProcessing (JVM-17, Spring Boot + Ice)"
        TEP["TelemetryEventProcessor\n(consumidor Kafka)"] --> PL["Pipeline\n(etapas)"]
        PL --> PA["PersistenceAPI\n(JDBC)"]
        PL --> SP["StatePublisher\n(Ice callbacks)"]
    end
    Kafka["MessageBroker"] -->|"consume"| TEP
    PA -->|"JDBC"| PG["OperativeStorage\n(PostgreSQL)"]
    SP -->|"Ice callback:\nnotifyStateChange"| COD["COD\nMonitoringObserver"]
```

### 5.2 Consumidor Kafka

- **Consumer group:** `telemetry-processing-group`
- **Topics:** `telemetria`, `eventos-criticos`, `reportes-campo`
- **Concurrencia:** N hilos consumidores (configurable), cada partición asignada a un solo consumidor.
- **Commit de offsets:** manual, **después** de persistir y procesar. Si falla la persistencia, no se confirma el offset → se reintenta.
- **Idempotencia:** la inserción en la BD usa `ON CONFLICT (datagrama_id) DO NOTHING` (igual que el monolito).

### 5.3 Pipeline de etapas

El Pipeline organiza el procesamiento que hoy hacen `ProcesadorLote` + `CriticalEventManager` del monolito:

```mermaid
flowchart TD
    E1["Etapa 1: Deserialización\n(JSON → Datagrama/ReporteCampo)"]
    E2["Etapa 2: Inserción idempotente\n(LecturaRepository.insertarNuevas)"]
    E3["Etapa 3: Interpretación de eventos\n(ReglasEstado de comun)"]
    E4["Etapa 4: Actualización de estado\n(dispositivo → transformador → circuito)"]
    E5["Etapa 5: Persistencia de estado\n(estado_actual, cambio_estado, evento)"]
    E6["Etapa 6: Publicación Observer\n(StatePublisher.notifyStateChange)"]
    E1 --> E2 --> E3 --> E4 --> E5 --> E6
```

**Regla clave:** cada etapa reutiliza la lógica de `comun`:
- Etapa 3 usa `ReglasEstado.interpretar()`, `ReglasEstado.aplicarDatagrama()`, `ReglasEstado.aplicarReporte()`
- Etapa 4 usa la misma lógica de propagación transformador→circuito que `CriticalEventManager`
- El orden de las etapas conserva exactamente el flujo del monolito

### 5.4 PersistenceAPI

- Encapsula todo el acceso a PostgreSQL (OperativeStorage).
- Usa los mismos repositorios que el monolito (adaptados): `LecturaRepository`, `EventoRepository`, `EstadoRepository`.
- Se conecta directamente por JDBC (no hay proxy Ice de por medio para la BD: ADR 0013 dice que PersistenceAPI es una sola instancia sin estado).

### 5.5 StatePublisher

- Mantiene un registro de observers suscritos (mapa `observerId → MonitoringObserver*`).
- Cuando el Pipeline produce un cambio de estado, invoca `notifyStateChange(update)` en **todos los observers suscritos** de forma **asíncrona** (AMI de Ice).
- El `StateUpdate` incluye `transformerId` y `circuitId` para que el COD filtre por zona.
- Manejo de desconexiones: si un callback falla, se elimina el observer del registro (con logging).
- **No bloquea** el hilo del Pipeline esperando los callbacks.

### 5.6 Semántica de entrega

| Tramo | Semántica | Mecanismo |
|---|---|---|
| Kafka → Processing | At-least-once | Commit manual de offsets después de persistir |
| Processing → BD | Idempotente | `ON CONFLICT DO NOTHING` por `datagrama_id` |
| Processing → COD | At-most-once | Callback Ice asíncrono; si falla, se pierde la notificación (el COD puede reconsultar) |

### 5.7 Estado en memoria

A diferencia del monolito (que usa `CurrentStatusCache` para alimentar polling), en el distribuido el estado no necesita una caché completa en Processing: los cambios se envían al COD por callback. Sin embargo, **la lógica de propagación necesita el estado anterior**, así que Processing mantiene una versión reducida de la caché (o la consulta de la BD) para calcular transiciones.

> [!IMPORTANT]
> **Decisión para validar:** Processing puede cargar `estado_actual` al arrancar desde PostgreSQL (igual que el monolito) y mantenerlo en memoria. Si hay múltiples instancias de Processing, cada una procesa particiones distintas (por `transformerId`), así que no hay conflicto. Esto conserva el comportamiento exacto del monolito.

---

## 6. Nodo MessageBroker (Kafka) — Diseño detallado

### 6.1 Topología Kafka

| Topic | Clave de partición | Particiones | Retención | Propósito |
|---|---|---|---|---|
| `telemetria` | `transformerId` | 8 (configurable) | 7 días | Datagramas normales, VOLTAGE_SAG, OVERLOAD |
| `eventos-criticos` | `transformerId` | 4 | 7 días | LAST_GASP, TAMPER_ALARM (ruta prioritaria) |
| `reportes-campo` | `transformerId` | 4 | 7 días | Reportes de cuadrillas |

> [!NOTE]
> La clave de partición es `transformerId` para garantizar el **orden por transformador** dentro de una partición. Esto es necesario porque el estado de un transformador depende del orden de sus datagramas (el más reciente gana, ADR 0008).

### 6.2 Configuración del broker

```properties
# KRaft mode (sin Zookeeper)
num.brokers=3                    # para desarrollo: 1
replication.factor=3             # para desarrollo: 1
min.insync.replicas=2            # para desarrollo: 1
default.replication.factor=3
```

### 6.3 Configuración del productor (Ingestion)

```properties
acks=all
enable.idempotence=true
retries=5
max.in.flight.requests.per.connection=5
key.serializer=org.apache.kafka.common.serialization.StringSerializer
value.serializer=org.apache.kafka.common.serialization.StringSerializer
```

### 6.4 Configuración del consumidor (Processing)

```properties
group.id=telemetry-processing-group
auto.offset.reset=earliest
enable.auto.commit=false
max.poll.records=500
key.deserializer=org.apache.kafka.common.serialization.StringDeserializer
value.deserializer=org.apache.kafka.common.serialization.StringDeserializer
```

### 6.5 Docker Compose (desarrollo)

Un solo broker Kafka en modo KRaft para desarrollo local:

```yaml
kafka:
  image: apache/kafka:3.7.0
  ports:
    - "9092:9092"
  environment:
    KAFKA_NODE_ID: 1
    KAFKA_PROCESS_ROLES: broker,controller
    KAFKA_CONTROLLER_QUORUM_VOTERS: 1@kafka:9093
    # ... (configuración KRaft estándar)
```

---

## 7. Nodo COD — Diseño detallado

### 7.1 Componentes y responsabilidades

```mermaid
flowchart LR
    subgraph "COD (JVM-17, Spring Boot + Ice)"
        MO["MonitoringObserverI\n(servant Ice callback)"]
        SSE["SseEmitterManager\n(SSE a navegadores)"]
        UI["ConsoleController\n(Thymeleaf + Leaflet)"]
        UM["UsersManagement\n(sesión, roles)"]
    end
    SP["TelemetryProcessing\nStatePublisher"] -->|"Ice callback:\nnotifyStateChange"| MO
    MO -->|"evento interno"| SSE
    SSE -->|"SSE"| Browser["Navegador\n(consola)"]
    Browser -->|"HTTP"| UI
    UI --> UM
```

### 7.2 MonitoringObserverI (servant Ice)

- Implementa la interfaz `MonitoringObserver` del Slice.
- Al arrancar, se suscribe al `StatePublisher` del Processing invocando `subscribe(observerId, selfProxy)`.
- Cuando recibe `notifyStateChange(update)`:
  1. Actualiza la caché local del estado de la red (similar a `CurrentStatusCache` del monolito).
  2. Notifica a los `SseEmitter` conectados, **filtrado por zona** (cada operador solo ve sus circuitos).

### 7.3 SSE (Server-Sent Events)

Reemplaza el polling del monolito:

- Endpoint: `GET /api/v1/estado/stream` (SSE).
- Cada operador conectado recibe un `SseEmitter` que se alimenta de los `StateUpdate` recibidos por Ice.
- Filtro por zona: `MonitoringObserverI` conoce las asignaciones del operador (de `OrganizationDB`); solo envía actualizaciones de los circuitos que le corresponden.
- Heartbeat cada 15s para mantener la conexión.
- Si un `SseEmitter` falla, se elimina del registro.
- El endpoint `GET /api/v1/estado` (polling) se mantiene como fallback.

### 7.4 UsersManagement

- Reutiliza la misma lógica de `usuarios` del monolito: sesión por formulario, `JSESSIONID`, BCrypt, roles (`OPERADOR`, `ANALISTA_PERDIDAS`, `ADMINISTRADOR`).
- Base de datos propia: esquema `organizacion` (migración V5) + parte de `catalogo` (operadores, V6).
- Los usuarios se cargan al arrancar desde `comun/config/usuarios.csv` (igual que el monolito).

### 7.5 OrganizationDB

- PostgreSQL 16, mismo `postgresql.conf`.
- Migraciones: `organizacion` (V5), `catalogo` (V1, V6).
- En desarrollo, puede compartir la instancia PostgreSQL del `docker-compose.yml` como esquemas separados, o ser una BD dedicada.

### 7.6 Resultados R7

- El COD consume los resultados de R7 desde el nodo Analytics (futuro) mediante una interfaz Ice provista por Analytics (`ReportsService`).
- Para esta fase, el COD mantiene los endpoints de consulta de R7 (`GET /api/v1/analisis/*`) pero con un adaptador que invoca al servicio remoto de Analytics cuando esté disponible.

---

## 8. Fases de implementación

### Fase 0: Infraestructura base
**Duración estimada:** 1-2 días

| Tarea | Archivos | Criterio de aceptación |
|---|---|---|
| Configurar módulos Gradle | `settings.gradle`, `build.gradle` de cada módulo | `./gradlew build` compila sin errores |
| Agregar dependencia ZeroC Ice 3.8 | `build.gradle` global + módulo `slice` | La dependencia se resuelve; ADR para la nueva dependencia |
| Compilar contratos Slice | `slice/*.ice`, tarea Gradle `slice2java` | Clases generadas en `common-ice/generated/` |
| Docker Compose distribuido | `docker/distribuido/docker-compose.yml` | Kafka + PostgreSQL arrancan |
| Crear topic Kafka | `broker-config/kafka/topics.sh` | Topics creados y listados correctamente |

### Fase 1: Nodo Ingestion (sin Kafka, solo validación)
**Duración estimada:** 2-3 días

| Tarea | Archivos | Criterio de aceptación |
|---|---|---|
| `IngestionApp` con Ice Communicator | `ingestion/IngestionApp.java` | Proceso arranca y registra el adapter Ice |
| `TelemetryIngestorI` (servant) | `ingestion/TelemetryIngestorI.java` | Acepta invocaciones Ice de un cliente de prueba |
| `DatagramBatchValidator` | `ingestion/DatagramBatchValidator.java` | Mismas validaciones que el monolito (pruebas) |
| `IdempotentReceiver` | `ingestion/IdempotentReceiver.java` | Deduplicación funcional (pruebas) |
| Pruebas unitarias | `ingestion/src/test/` | Mismos casos que `RecepcionLoteTest` adaptados |

### Fase 2: Ingestion → Kafka
**Duración estimada:** 1-2 días

| Tarea | Archivos | Criterio de aceptación |
|---|---|---|
| `EventProducer` | `ingestion/EventProducer.java` | Publica eventos en el topic correcto |
| Serialización de datagramas a JSON Kafka | `broker-config/` | Datagramas legibles en el consumer |
| Enrutamiento: `telemetria` vs `eventos-criticos` vs `reportes-campo` | `EventProducer.java` | LAST_GASP y TAMPER van a `eventos-criticos` |
| Pruebas de integración con Kafka embebido | `ingestion/src/test/` | Productor → consumer lee el mensaje |

### Fase 3: Nodo TelemetryProcessing
**Duración estimada:** 3-4 días

| Tarea | Archivos | Criterio de aceptación |
|---|---|---|
| `ProcessingApp` (Spring Boot + Ice) | `processing/ProcessingApp.java` | Arranca, conecta a Kafka y PostgreSQL |
| `TelemetryEventProcessor` (consumidor) | `processing/TelemetryEventProcessor.java` | Consume de los 3 topics |
| `Pipeline` (6 etapas) | `processing/Pipeline.java` + etapas | Procesa datagramas con el mismo resultado que el monolito |
| `PersistenceAPI` (repositorios adaptados) | `processing/PersistenceAPI.java` | Inserta lecturas, eventos, estado |
| Carga de `CurrentStatusCache` | `processing/` | Estado se reconstruye al arrancar |
| Pruebas unitarias del Pipeline | `processing/src/test/` | Cada etapa probada individualmente |
| Prueba de regresión: lote → BD | `processing/src/test/` | Mismos datos → mismo estado en BD que el monolito |

### Fase 4: Observer (Processing ↔ COD)
**Duración estimada:** 2-3 días

| Tarea | Archivos | Criterio de aceptación |
|---|---|---|
| `StatePublisher` en Processing | `processing/StatePublisher.java` | Registra observers y les notifica cambios |
| `MonitoringObserverI` en COD | `cod/MonitoringObserverI.java` | Recibe callbacks y actualiza estado local |
| Suscripción al arrancar | `cod/CodApp.java` | COD se suscribe a Processing al iniciar |
| Pruebas de callback Ice | `cod/src/test/` | Cambio de estado en Processing → llega al COD |

### Fase 5: Nodo COD (UI + SSE)
**Duración estimada:** 2-3 días

| Tarea | Archivos | Criterio de aceptación |
|---|---|---|
| `CodApp` (Spring Boot + Ice) | `cod/CodApp.java` | Arranca con Tomcat, Ice y SSE |
| `SseEmitterManager` | `cod/SseEmitterManager.java` | SSE funcional con heartbeat |
| `ConsoleController` (templates) | `cod/ConsoleController.java` + templates | Consola muestra mapa con estado |
| `EstadoController` (SSE + fallback) | `cod/EstadoController.java` | SSE y polling funcionan |
| `UsersManagement` | `cod/UsersManagement.java` | Login, sesión, roles correctos |
| Pruebas de integración COD | `cod/src/test/` | Cambio de estado → SSE → UI se actualiza |

### Fase 6: Integración extremo a extremo
**Duración estimada:** 2-3 días

| Tarea | Archivos | Criterio de aceptación |
|---|---|---|
| Prueba E2E: cliente Ice → Ingestion → Kafka → Processing → BD → Observer → COD | test de integración | Datagrama enviado → estado visible en la UI |
| Prueba de regresión funcional | test comparativo | Mismas entradas → mismos estados, eventos y alertas que el monolito |
| Prueba de fallo: Kafka no disponible | test de fallo | Ingestion rechaza lotes con error recuperable; emisor reintenta |
| Prueba de fallo: Processing reiniciado | test de fallo | Relee desde el último offset; no pierde ni duplica |
| Prueba de fallo: COD desconectado | test de fallo | Processing elimina el observer; COD se re-suscribe |
| README.md | `src/arquitectura-distribuida/README.md` | Instrucciones para build, run y test |
| ARCHITECTURE.md | `src/arquitectura-distribuida/ARCHITECTURE.md` | Documentación completa |

---

## 9. Nodos futuros (esbozo)

### 9.1 Measurements + Macromeasurements

- `TransporteIce` para el simulador: nuevo transporte que crea un proxy Ice para `TelemetryIngestor` y envía los lotes por `submitDatagramBatch()`.
- El Outbox sigue siendo el mismo del simulador (archivo), solo cambia el transporte de red.

### 9.2 OperatorTerminal (FieldTerminal)

- Similar: `TransporteIce` para los reportes de campo.
- El FieldTerminal ya tiene su propio Outbox.

### 9.3 OperativeStorage

- En la implementación actual, Processing accede directamente a PostgreSQL.
- En una fase futura, se puede intermediar con un servidor Ice (`PersistenceAPI` como servant) para desacoplar completamente. ADR 0013 ya lo contempla como límite conocido.

### 9.4 Analytics + Worker + DataWarehouse

- **ReportsCoordinator** (maestro) divide el trabajo del análisis R7 en particiones (por transformador o por mes).
- **AnalyticsWorker** obtiene tareas por Ice (`getTask`), procesa con la lógica de `comun` (`AcumuladorPotencia`, `Balance`, etc.) y devuelve resultados parciales (`addPartialResult`).
- **ETL-Ingestor** extrae lecturas históricas y las carga en el DataWarehouse.
- **ReportsService** expone los resultados al COD por Ice.

---

## 10. Riesgos y mitigaciones

| Riesgo | Impacto | Mitigación |
|---|---|---|
| Compatibilidad ZeroC Ice 3.8 con JDK 17 | Bloquea todo | Verificar con una prueba mínima en la Fase 0; ADR si hay problemas |
| Kafka embebido para tests puede ser lento | Tests lentos | Usar `EmbeddedKafka` de Spring Kafka Test; cachear el broker entre tests |
| Estado inconsistente con múltiples instancias de Processing | Datos incorrectos | Garantizado por particionamiento: cada `transformerId` → una sola partición → un solo consumidor |
| Serialización Ice ↔ modelo de `comun` | Errores de mapeo | Mappers dedicados con pruebas; no exponer clases de `comun` directamente |
| PersistenceAPI como cuello de botella (ADR 0013) | Throughput limitado | Documentado y aceptado; se mide en los experimentos |
| Pérdida de notificaciones Observer si COD cae | UI desactualizada | COD se re-suscribe al arrancar; endpoint de polling como fallback |

---

## 11. Dependencias nuevas (cada una requiere ADR)

| Dependencia | Versión | Propósito | ADR necesario |
|---|---|---|---|
| ZeroC Ice | 3.8.x | Middleware RPC | Sí (ADR 0017) |
| Apache Kafka Clients | 3.7.x | Productor/consumidor | Sí (ya cubierto por ADR 0011, actualizar estado a Aceptado) |
| Spring Kafka | 3.x | Integración Spring + Kafka en Processing | Sí (incluir en ADR 0011) |
| Spring Boot SSE | (incluido en spring-web) | Server-Sent Events en COD | No (ya incluido) |

---

## 12. Criterios de aceptación globales

- [ ] `src/monolito-base/` **no se modifica** y sigue compilando y pasando sus 120 pruebas.
- [ ] `src/comun/` se reutiliza sin cambios en la lógica de dominio.
- [ ] Los contratos Slice compilan con `slice2java` y generan código Java funcional.
- [ ] Ingestion recibe lotes por Ice, valida, deduplica y publica en Kafka.
- [ ] Kafka funciona como broker real (no simulado en memoria).
- [ ] Processing consume de Kafka, procesa con el Pipeline y persiste en PostgreSQL.
- [ ] El procesamiento produce **exactamente los mismos** estados, eventos y alertas que el monolito para las mismas entradas.
- [ ] Observer notifica al COD por callback Ice.
- [ ] COD muestra el estado en la consola con SSE.
- [ ] Se pueden ejecutar todos los nodos siguiendo el README.
- [ ] Las pruebas de integración pasan con Testcontainers (PostgreSQL + Kafka).

