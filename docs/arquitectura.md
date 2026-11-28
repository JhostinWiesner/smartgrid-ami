# Arquitectura — Smart Grid AMI

Visión general de la solución: qué hace el sistema, qué atributos de calidad lo guían, cómo se
organiza el código y cómo se despliegan las dos implementaciones. Cada decisión tiene su ADR
([índice](adr/README.md)); aquí solo se resume y se enlaza.

> Estado: `comun`, `simulador-ami` y `monolito-base` (ver [monolito.md](monolito.md)) están terminados. En la arquitectura
> distribuida están implementados Ingestion, MessageBroker (Kafka), TelemetryProcessing, OperativeStorage y COD
> (ver [src/arquitectura-distribuida/ARCHITECTURE.md](../src/arquitectura-distribuida/ARCHITECTURE.md)); R7 (Analytics, Worker,
> DataWarehouse y ETL-Ingestor, Master-Worker) también está implementado ([ADR 0019](adr/0019-r7-master-worker.md)). Los pendientes
> están al final.

## 1. Contexto y alcance

El Centro de Operación y Distribución (COD) recibe telemetría AMI de medidores inteligentes y de los
macromedidores de los transformadores. El proyecto piloto cubre un sector con **4 circuitos,
80 transformadores (cada uno con su macromedidor) y 640 medidores**: 720 dispositivos que transmiten cada
30 s, unos 24 datagramas/s y 756.864.000 lecturas en el año 2025.

**Alcance (indicación del profesor): solo R4 y R7.**

| Requerimiento | Qué hace el sistema |
|---|---|
| R4 — Estado de la red en tiempo real | Recibe los datagramas, clasifica sus eventos y muestra el estado de transformadores y circuitos (normal, advertencia, corte, sospecha de fraude) en el mapa de Cali, por zona asignada |
| R7 — Balance y pérdidas no técnicas | Calcula por mes, transformador y circuito la energía inyectada, la registrada y el porcentaje de pérdidas, y clasifica los críticos |

Dentro del alcance, porque están en los diagramas: **Users y OrganizationDB** (sesión, roles fijos y CRUD mínimo
de usuarios y asignaciones); la consola usa la sesión para mostrar a cada operador solo sus circuitos.

Fuera de alcance: ciclo de vida completo de alarmas (despacho, normalización), editor de permisos y API para
consultas externas (R14).

## 2. Drivers de arquitectura y escenarios de calidad

Los escenarios completos (seis partes, justificación y verificación) están en el documento de
escenarios QAW del informe (Sección 2). Resumen:

| Prioridad | Driver | Escenario | Medida principal (cifras † se calibran con el monolito) |
|---|---|---|---|
| 1 | D1 Throughput y escalabilidad ante ráfagas | E1 | ≥ 2.400 datagramas/s con k = 100, pérdida 0 %, p95 ≤ 1 s†; ≥ 80 % más throughput al duplicar la capacidad |
| 1 | D2 Entrega garantizada de señales críticas | E2 | Last Gasp y tamper: entrega 100 %, 0 duplicados, ante cortes de red y caída de un nodo |
| 2 | D3 Latencia de notificación a los 30 operadores | E3 | Datagrama → consola p95 ≤ 2 s† y p99 ≤ 5 s†, solo a los operadores de la zona |
| 2 | D5 Rendimiento del análisis anual (R7) | E5 | 960 filas iguales a la referencia; aceleración ≥ 0,7 · N con N máquinas† |
| 2 | D6 Disponibilidad y tolerancia a fallos bajo carga | E6 | Caída de un nodo en ráfaga: pérdida 0 %, throughput ≥ 50 %†, recuperación ≤ 60 s† |
| 3 | D4 Modificabilidad ante nuevos tipos de evento | E4 | Nuevo código de evento sin tocar emisores ni recepción; ≤ 2 componentes modificados† |

Tensión central: **garantía de entrega frente a latencia** (cada garantía agrega pasos antes de que un
dato esté disponible). Se resuelve priorizando la entrega de eventos críticos y separando la
telemetría masiva de la ruta hacia los operadores.

## 3. Vista de módulos (código)

```mermaid
flowchart LR
  sim[simulador-ami] -->|ZeroC Ice<br/>contrato v1| mono[monolito-base]
  sim -->|ZeroC Ice<br/>contrato v1| dist[arquitectura-distribuida]
  mono --> comun
  dist --> comun
  sim --> comun
```

| Módulo | Responsabilidad | Tecnología | ADR |
|---|---|---|---|
| `comun` | Lógica de dominio pura: modelo, topología, reglas de estado, energía por integral de potencia, balance, clasificación y críticos | Java 17 sin Spring | [0003](adr/0003-modulo-comun.md), [0006](adr/0006-metodo-energia-mensual.md), [0007](adr/0007-umbral-y-criticos.md), [0008](adr/0008-codigos-evento-y-estados.md) |
| `simulador-ami` | Reemplaza los nodos de borde: medidores, macromedidores con outbox y terminales de campo; escenarios, escala k y registro de emitidos | Java 17, ZeroC Ice, `HttpClient`, Jackson | [0012](adr/0012-dispositivos-sinteticos-y-precarga.md), [simulador.md](simulador.md) |
| `contratos-ice` | Contratos Slice compartidos (`src/contratos-ice/slice/`) y runtime de Ice: una sola fuente para simulador, monolito y distribuido | ZeroC Ice 3.7.10 | [0017](adr/0017-zeroc-ice-middleware.md) |
| `cliente-medicion` | Cliente de consola de los 30 operadores para medir E3 (SSE o polling): latencia y aciertos por zona | Java 17, `HttpClient`, Jackson | [cliente-medicion.md](cliente-medicion.md) |
| `monolito-base` | Línea base experimental: un proceso, todo síncrono | Spring Boot, JDBC, PostgreSQL | [0002](adr/0002-spring-boot-en-backends.md), [0009](adr/0009-monolito-sincrono-polling.md), [0010](adr/0010-persistencia-jdbc-copy-flyway.md) |
| `arquitectura-distribuida` | Arquitectura refinada con patrones | ZeroC Ice 3.7.10, Kafka 3.7.1, Spring Boot, PostgreSQL | [0002](adr/0002-spring-boot-en-backends.md), [0010](adr/0010-persistencia-jdbc-copy-flyway.md), [0011](adr/0011-kafka-arquitectura-distribuida.md), [0013](adr/0013-persistenceapi-limite-conocido.md), [0017](adr/0017-zeroc-ice-middleware.md) |

Reglas que mantienen la comparación justa:

- **Los dos backends exponen el mismo contrato y el mismo transporte** ([contrato-datagrama.md](contrato-datagrama.md)):
  el simulador envía por ZeroC Ice (`src/contratos-ice/slice/Telemetry.ice`, una sola fuente de la que generan código el
  simulador, el monolito y el distribuido) a cualquiera de los dos cambiando solo el proxy. El monolito conserva HTTP/JSON
  para las pruebas y la consola.
- **La lógica de dominio vive solo en `comun`.** Los backends orquestan E/S, transporte y persistencia;
  así la diferencia medida viene de la arquitectura y no de algoritmos distintos.
- **El análisis anual usa el mismo algoritmo** (recorrido completo, integral de la potencia) en ambos.

## 4. Flujos principales

### 4.1 Tiempo real (R4)

```mermaid
flowchart LR
  SM[SmartMeter] --> MM[Macrometer<br/>concentrador]
  MM --> TS[TelemetrySender + Outbox]
  FT[FieldTerminal<br/>MaintenanceApp + Outbox]
  TS -->|lote por transformador| REC[Recepción]
  FT -->|reporte de campo| REC
  REC --> VAL[Validación<br/>formato, duplicados, catálogo]
  VAL --> PER[(Lecturas)]
  VAL --> EV[Eventos y estado<br/>reglas de comun]
  EV --> EST[(Estado actual)]
  EV --> CON[Consola COD<br/>mapa por zona]
```

1. Cada macromedidor arma **un lote por transformador** con sus lecturas y las de sus medidores, lo
   guarda en su outbox y lo envía; lo reintenta hasta recibir confirmación.
2. La recepción valida formato, descarta duplicados por `id` y verifica que el dispositivo exista
   (RF1.2); los sintéticos `SYN-*` se aceptan.
3. Se persisten las lecturas, se interpretan los códigos de evento con la configuración de `comun` y
   se recalcula el estado del transformador y de su circuito (el más severo).
4. Los cambios de estado llegan a la consola de los operadores de la zona.

Un código de evento no configurado **no** rechaza el datagrama: se persiste y se registra como
desconocido (ADR 0008).

### 4.2 Análisis anual (R7)

1. **Precarga** del año (756.864.000 lecturas) con `COPY`; su tiempo se reporta aparte (ADR 0012).
2. **Recorrido completo**: energía mensual de cada dispositivo = Σ potencia × 30 s (= Σ potencia / 120 kWh).
3. Balance por transformador = macromedidor − Σ medidores; porcentaje sobre la inyectada; circuito =
   suma campo a campo de sus transformadores.
4. Clasificación: más de 10 % = ALTO RIESGO. Transformador crítico: 2 o más meses consecutivos en ALTO
   RIESGO; circuito crítico: contiene uno.
5. Resultados expuestos hacia la COD (ADR 0014).

Validación: las 960 filas de `data/balance_mensual_referencia.csv` coinciden (±0,01); los críticos son
T-102, T-115, T-205, T-308 y T-412, uno en cada circuito.

## 5. Implementación 1 — Monolito (línea base)

Un único proceso con **llamadas síncronas en memoria**, una sola base de datos y **sin colas, sin
Observer y sin distribución de carga** (ADR 0009).

| Nodo | Contenido |
|---|---|
| `«device»` Servidor (1 máquina) | `«executionEnvironment»` JVM 17 → `«artifact»` `monolito-base.jar`, que contiene todos los módulos: recepción, validación, eventos y estado, persistencia, consola, analítica |
| | `«executionEnvironment»` PostgreSQL 16 → esquemas de lecturas, catálogo y estado |
| `«device»` Simulador (otra máquina) | `simulador-ami` |
| `«device»` Navegador del operador | Consola; consulta el estado cada 1–2 s (polling) |

Comportamiento esperado como línea base: una ráfaga satura la cadena síncrona; si el proceso cae,
se detiene toda la recepción (los emisores conservan los lotes en su outbox); el análisis anual
corre secuencial en un solo disco.

## 6. Implementación 2 — Arquitectura distribuida

Despliegue en varias máquinas de las salas. Los nodos siguen el diagrama de despliegue refinado (que vive en el informe; todavía
no está en `docs/diagramas/`); los cambios marcados con ⚠ están acordados pero falta reflejarlos en el diagrama.

| Nodo | Componentes | Patrón | Flynn |
|---|---|---|---|
| Measurements | SmartMeter | — | SISD (borde simulado) |
| Macromeasurements | Macrometer, TelemetrySender, Outbox | Reliable Messaging | SISD |
| FieldTerminal ⚠ (hoy OperatorTerminal) | MaintenanceAPP, Outbox ⚠ | Reliable Messaging | SISD |
| Ingestion (`2..*` ⚠) | IngestionProxy, TelemetryIngestor, DatagramBatchValidator, IdempotentReceiver, EventProducer | Proxy, Pipes and Filters, Reliable Messaging | MIMD |
| MessageBroker (replicado ⚠) | BrokerQueue / tópicos | Message Broker, Producer-Consumer | — |
| TelemetryProcessing (`2..*` ⚠) | TelemetryEventProcessorPipeline, StatePublisher | Pipes and Filters, Observer | MIMD |
| OperativeStorage | PersistenceAPI, TelemetryDB, NetworkCatalogDB | Proxy | Almacenamiento de series de tiempo y relacional |
| COD | MonitoringObserver, UI, UsersManagement, OrganizationDB | Observer | — |
| Analytics | ReportsCoordinator, ReportsService (expone resultados a la COD ⚠), ETL-Ingestor | Master-Worker (maestro) | — |
| Worker (`1..N` ⚠) | AnalyticsWorker | Master-Worker (trabajador) | SIMD |
| DataWarehouse | TelemetryDW (particionado ⚠) | — | Almacenamiento analítico |

### Patrones y lo que resuelven

| Patrón | Dónde | Escenarios |
|---|---|---|
| Reliable Messaging | Outbox en cada emisor, receptor idempotente, confirmación al broker después de persistir | E2, E6 |
| Message Broker + Producer-Consumer | EventProducer → broker → Pipeline; varias instancias consumen en paralelo | E1, E6 |
| Pipes and Filters | Ingesta (recibir → validar → producir) y procesamiento (interpretar → estado → persistir) | E1, E4 |
| Observer | StatePublisher → MonitoringObserver (SSE), filtrado por zona | E3 |
| Proxy | IngestionProxy frente a la ingesta; PersistenceAPI frente a las bases | E4, E1 |
| Master-Worker | ReportsCoordinator reparte particiones del año entre AnalyticsWorkers | E5 |

### Middleware y broker

- **ZeroC Ice** (ADR 0017) para toda llamada remota síncrona y para el Observer: `TelemetryIngestor` (Ingestion, puerto
  10000), `StatePublisher` (TelemetryProcessing, 10001), `MonitoringObserver` (COD, 10002) y `PersistenceService`
  (OperativeStorage, 10003). Contratos en `src/contratos-ice/slice/`.
- **COD con varias instancias de TelemetryProcessing:** cada instancia solo notifica los cambios de las particiones que consume,
  así que el COD se suscribe a **todas** (`SMARTGRID_STATE_PUBLISHER_PROXIES`, lista separada por comas; la variable
  `SMARTGRID_STATE_PUBLISHER_PROXY` sigue valiendo como caso de uno). Cada `SMARTGRID_SUBSCRIBE_RETRY_MS` (5 s) se vuelve a
  suscribir: una instancia que no respondía o que se reinició se registra sola, y cada suscripción devuelve el estado completo.
  Tras un rebalanceo dos instancias pueden notificar el mismo elemento: el COD aplica un cambio solo si es más nuevo que el que
  tiene, por el instante del datagrama que lo causó (`since`), con el desempate del ADR 0008 (con el mismo instante un datagrama
  no reemplaza al vigente y un reporte de campo sí). Cada `ElementState` lleva `causeId`, `causeKind` y `causeEmittedAt`.
- **Kafka** (ADR 0011) entre Ingestion y TelemetryProcessing: tópicos `telemetria` (8 particiones), `eventos-criticos` (4; los
  códigos con `ruta_prioritaria=true`, hoy LAST_GASP y TAMPER_ALARM) y
  `reportes-campo` (4), clave `transformer_id`, productor idempotente con `acks=all`, y confirmación del consumidor solo
  después de persistir. Las instancias de TelemetryProcessing forman un grupo de consumidores (Competing Consumers).
- **En el laboratorio** corre un solo broker con factor de replicación 1; los 3 brokers del ADR 0011 son el objetivo y no se
  despliegan. Los tópicos `estado-red` y `reglas-clasificacion` del ADR no se implementaron: el Observer va por Ice.

### Trade-offs aceptados

- **PersistenceAPI como límite conocido** (ADR 0013): la cola nivela las ráfagas, pero fija el techo
  de throughput; se mide dónde satura.
- **Entrega at-least-once**: puede haber duplicados; la persistencia es idempotente por `id`.
- **Estado del circuito eventual**: los transformadores se procesan en particiones distintas.

## 7. Monolito frente a distribuido

| Aspecto | Monolito | Distribuido | Escenario que lo mide |
|---|---|---|---|
| Recepción | Síncrona hasta persistir | Asíncrona: se confirma al encolar | E1 |
| Escala | Una máquina | Instancias de ingesta, procesamiento y workers | E1, E5 |
| Caída de un nodo | Se detiene todo | Las demás instancias continúan | E6 |
| Notificación | Polling de la consola | SSE / Observer | E3 |
| Nuevo tipo de evento | Configuración de `comun` | Configuración de `comun` | E4 |
| Análisis anual | Secuencial, un disco | Particionado entre workers | E5 |

Las pruebas que miden estas diferencias (P1 a P6, con sus parámetros, repeticiones y métricas) están en
[plan-experimental.md](plan-experimental.md); cómo se ejecutan en las salas, en [pruebas-sala.md](pruebas-sala.md).

La mejora del distribuido en el análisis anual incluye el efecto de sumar máquinas y discos; el
informe debe separarlo del efecto de los patrones (por ejemplo, corriendo también el distribuido en
una sola máquina).

## 8. Datos

- Topología, referencia y muestras en `data/` (ver [calidad-datos.md](calidad-datos.md)).
- La telemetría completa (47 GB) está fuera del repositorio (ADR 0004).
- Tiempo en UTC; presentación en America/Bogota (ADR 0005).
- Esquema de base de datos (ADR [0015](adr/0015-esquema-base-de-datos.md)): esquemas `catalogo`, `operacion`
  y `analitica`; migraciones únicas en `comun`; una base por backend en Docker con la misma
  configuración (`docker/postgres/postgresql.conf`).

## 9. Decisiones abiertas

| Tema | Qué falta | Bloquea |
|---|---|---|
| Cambios del diagrama de despliegue (⚠) | Multiplicidad, broker replicado con ack, Observer por tópico con filtro de zona, interfaz de R7 hacia la COD, protocolos reales, FieldTerminal con Outbox | Informe (Fase 3) |
| Análisis anual distribuido (R7) | Implementado y probado con la muestra (960 filas y críticos). Falta ejecutarlo con el archivo completo y medirlo (P7) | E5 |
| Despliegue en varias máquinas | Endpoints y proxies ya se configuran por variable de entorno (`scripts/sala/`, [despliegue-sala.md](despliegue-sala.md)); falta probar la ejecución con varias máquinas y ssh | Mediciones en la sala |
| Reparto del trabajo | Responsables en la tabla "Estado actual" de [AGENTS.md](../AGENTS.md) | Ambos backends |
