# Prompt para agente de código — Distribución de SmartGrid AMI con ZeroC Ice y Kafka

## 1. Rol y objetivo

Actúa como un **agente senior de arquitectura e implementación de sistemas distribuidos**, con experiencia real en Java 17, ZeroC Ice 3.8, Apache Kafka, PostgreSQL, concurrencia, mensajería confiable, patrones de integración y pruebas automatizadas.

Debes convertir la implementación monolítica existente en una versión distribuida, manteniendo intacta la lógica funcional que ya está implementada.

- **Código monolítico existente (fuente de verdad funcional):** `src/monolito/`
- **Nueva implementación distribuida (destino):** `src/arquitectura-distribuida/`
- **Diagrama de deployment que gobierna la solución:** `SmartGridV1.pdf` (diagrama adjunto por el usuario; una página).

La nueva versión debe implementar la arquitectura del diagrama, no una arquitectura alternativa que consideres más moderna o conveniente.

## 2. Regla principal: separación estricta de responsabilidades

Hay dos fuentes de verdad que no debes confundir:

1. **El monolito define qué hace el sistema.** Sus reglas de negocio, validaciones, cálculos, estados, formatos, persistencia funcional y resultados esperados deben conservarse.
2. **El diagrama de deployment define dónde y cómo se distribuye.** Define los nodos, componentes, responsabilidades, conexiones y patrones de comunicación que debes implementar.

El objetivo es **distribuir, no rediseñar el dominio**.

Queda prohibido:
- Reescribir reglas de negocio por preferencia personal.
- Cambiar fórmulas, umbrales, categorías, prioridades, estados o semántica existente.
- Eliminar funcionalidades del monolito que sean necesarias para R4 o R7.
- Introducir microservicios, nodos, bases de datos, brokers, frameworks o protocolos que no estén contemplados por el diagrama, salvo una dependencia técnica estrictamente necesaria y justificada.
- Refactorizar masivamente el proyecto, cambiar nombres o reorganizar paquetes sin necesidad.
- Duplicar lógica de negocio en distintos nodos.
- Crear una segunda implementación de la lógica solo para que encaje en la arquitectura.

Se permite extraer clases, encapsular dependencias, crear adaptadores, puertos, DTOs de transporte, interfaces Slice, productores/consumidores y módulos de infraestructura cuando sean necesarios para distribuir el código. La extracción debe ser pequeña, trazable y conservar el comportamiento.

Si el diagrama parece omitir un detalle técnico imprescindible, primero inspecciona el repositorio y el monolito. Luego documenta el problema y presenta la decisión mínima necesaria. No inventes un subsistema nuevo.

## 3. Modo de trabajo obligatorio: OPUS planifica, SONNET implementa

Trabaja con el siguiente reparto de modelos:

- **OPUS:** responsable de análisis, arquitectura, planificación, revisión de riesgos y validación de cada fase. No debe comenzar a implementar el código de producción.
- **SONNET:** responsable de implementar los cambios siguiendo el plan aprobado por OPUS. No debe cambiar el alcance ni tomar decisiones arquitectónicas que contradigan el plan.

### Secuencia obligatoria

1. OPUS inspecciona el repositorio completo, el monolito, las dependencias, los scripts, la configuración y las pruebas.
2. OPUS inspecciona el diagrama de deployment de `SmartGridV1.pdf` y lo convierte en una especificación de nodos, componentes, interfaces, operaciones y conexiones.
3. OPUS identifica la correspondencia entre las responsabilidades actuales del monolito y los componentes del diagrama.
4. OPUS produce un plan de ejecución completo, ordenado por fases, con archivos que se crearán/modificarán, dependencias entre tareas, riesgos, pruebas y criterios de aceptación.
5. El plan debe quedar guardado en `src/arquitectura-distribuida/IMPLEMENTATION_PLAN.md` (o en una ubicación equivalente dentro de la carpeta destino si la estructura del repositorio lo exige).
6. Antes de implementar, OPUS debe comprobar que el plan cubre todos los componentes e interacciones del diagrama y que no modifica la lógica funcional.
7. Cuando el plan esté completo, **SONNET comienza la implementación automáticamente**, sin esperar una aprobación adicional del usuario, siempre que no exista una ambigüedad bloqueante.
8. SONNET implementa una fase a la vez. Después de cada fase, OPUS revisa el resultado contra el plan, el diagrama y el comportamiento del monolito.
9. Si OPUS encuentra desviaciones, SONNET las corrige antes de avanzar.
10. Al finalizar, OPUS ejecuta o revisa la validación integral y entrega un informe de cumplimiento.

No te limites a proponer el plan: **una vez completado, debes empezar a ejecutarlo**. Solo detente para preguntar al usuario si falta un insumo esencial, existe una contradicción real en el diagrama o una decisión irreversible no puede inferirse del código existente.

Si el entorno del agente no permite seleccionar modelos diferentes por tarea, deja explícito qué pasos corresponden conceptualmente a OPUS y cuáles a SONNET, y ejecuta el flujo con las capacidades disponibles sin fingir que cambiaste de modelo.

## 4. Alcance funcional

El sistema distribuido debe conservar y soportar las funcionalidades relacionadas con:

- **R4:** visualización georreferenciada y en tiempo real del estado operativo de la red.
- **R7:** estimación mensual del balance de energía y porcentaje de pérdidas no técnicas por transformador y circuito, a partir de datos históricos.

Implementa también los flujos de soporte que el propio diagrama muestra: adquisición de telemetría, mensajería confiable, procesamiento operativo, persistencia, notificación a observadores, coordinación de reportes, ETL, workers y almacenamiento analítico.

No amplíes el alcance para implementar todos los demás requerimientos del enunciado si no son necesarios para los flujos representados en el diagrama.

## 5. Arquitectura de deployment que debes respetar

El diagrama muestra los siguientes nodos y componentes. Conserva sus responsabilidades y relaciones. Puedes mantener varios componentes en un mismo proceso/JVM cuando así lo representa el diagrama; no conviertas automáticamente cada componente en un microservicio independiente.

### 5.1 Measurements

**Nodo/dispositivo:** `Measurements`  
**Entorno:** `JVM-17`  
**Componentes:**
- `SmartMeter`
- `SampleDataLocation` / artefacto `SampleData.csv` (fuente de datos de simulación indicada en el diagrama)

**Responsabilidad:**
- Simular o representar la fuente de mediciones de los Smart Meters.
- Entregar mediciones al flujo de adquisición mediante la operación `submitMeasurement`.
- Cuando corresponda, suministrar datos por lotes/chunks según la estructura ya existente en el proyecto.

No inventes un protocolo de campo si el monolito ya define cómo se leen los datos simulados. Inspecciona primero los archivos y formatos existentes.

### 5.2 Macromeasurements

**Nodo/dispositivo:** `Macromeasurements`  
**Entorno:** `JVM-17`  
**Componentes:**
- `Macrometer`
- `TelemetrySender`
- `Outbox`

**Operaciones/relaciones visibles en el diagrama:**
- `submitDatagrams`
- `persistBatch`
- `fetchPending`
- `markAck`
- `submitMeasurement` hacia el flujo de ingestión.

**Responsabilidad:**
- Representar la fuente de lecturas de macromedidores.
- Enviar datagramas o lotes al nodo de Ingestion.
- Implementar el patrón **Transactional Outbox / Reliable Messaging** que muestra el diagrama: persistir primero el lote/evento pendiente, recuperar pendientes, transmitirlos y marcar el acknowledgement únicamente después de una confirmación válida.
- Garantizar que una falla de red o del receptor no implique perder el lote.
- No marcar como confirmado un lote que no haya sido aceptado por el receptor.

La implementación concreta de Outbox debe ajustarse al almacenamiento y estructura existentes. No introduzcas una base de datos nueva si el proyecto ya cuenta con un mecanismo persistente apropiado. Si no existe persistencia durable para Outbox, OPUS debe documentar la mínima solución compatible con el diagrama y SONNET implementarla.

### 5.3 Ingestion

**Nodo/dispositivo:** `Ingestion`  
**Entorno:** `JVM-17`  
**Componentes:**
- `TelemetryIngestor`
- `IngestionProxy`
- `DatagramBatchValidator`
- `IdempotentReceiver`
- `EventProducer`

**Operaciones/relaciones del diagrama:**
- `ingestBatch`
- `validateBatch`
- `process`
- `produceEvent`
- `submitDatagramBatch`
- `enqueueEventBatch`

**Responsabilidad y flujo:**
1. Recibir lotes de datagramas.
2. Validar el lote mediante `DatagramBatchValidator`.
3. Aplicar recepción idempotente mediante `IdempotentReceiver`.
4. Evitar que reintentos del emisor generen duplicación de efectos.
5. Convertir o encapsular los lotes aceptados como eventos para `EventProducer`.
6. Publicar los eventos en Kafka a través del nodo MessageBroker.

`IngestionProxy` debe actuar como el punto de acceso/proxy del servicio de ingestión, desacoplando a los emisores del componente receptor. No debe convertirse en un lugar donde se duplique la validación o la lógica del dominio.

El procesamiento de recepción debe ser rápido: validar, deduplicar y aceptar/publicar de acuerdo con las garantías de entrega definidas. No debe ejecutar sincrónicamente el procesamiento operativo completo ni el análisis histórico.

### 5.4 NetDevice-Switch

El diagrama representa un nodo/dispositivo `NetDevice-Switch` entre los segmentos de comunicación.

- Respeta su papel como elemento de red/conectividad en el deployment.
- No implementes un switch de red virtual en Java si no existe una exigencia concreta del proyecto.
- Modela y documenta las conexiones y puertos de red que representa.
- Si el entorno local de desarrollo no puede emularlo, documenta que se representa mediante la red Docker/local y no alteres el diseño lógico.

### 5.5 MessageBroker

**Nodo/dispositivo:** `MessageBroker`  
**Entorno:** `JVM-17`  
**Componentes:**
- `BrokerQueue`

**Operaciones/relaciones visibles:**
- `enqueueEventBatch`
- `dequeueEventBatch`
- `submitOperation`
- `persistEvent`

**Tecnología requerida por el usuario:** Apache Kafka.

**Responsabilidad:**
- Implementar el patrón **Message Broker / Publish-Subscribe**.
- Recibir lotes/eventos de Ingestion.
- Permitir que TelemetryProcessing consuma los lotes/eventos de forma desacoplada.
- Configurar topics, serialización, grupos de consumidores, offsets y políticas de reintento de acuerdo con el flujo real.
- Mantener la capacidad de escalar horizontalmente consumidores sin cambiar la lógica de negocio.

No simules Kafka con una cola en memoria. Debe existir una integración real con Kafka y una configuración reproducible para desarrollo local (por ejemplo, Docker Compose si el repositorio ya usa Docker o si resulta la forma mínima de levantarlo).

### 5.6 TelemetryProcessing

**Nodo/dispositivo:** `TelemetryProcessing`  
**Entorno:** `JVM-17`  
**Componentes:**
- `TelemetryEventProcessor`
- `Pipeline`
- `PersistenceAPI`
- `StatePublisher`

**Operaciones/relaciones visibles:**
- `process`
- `persistAlert`
- `notifyObs`
- `subscribe`
- `updateState`
- `persistEvent`
- `getLatestWasteAvg`
- `consultGridInfo`

**Responsabilidad:**
- Consumir eventos desde Kafka.
- Procesar las lecturas y eventos utilizando la lógica que ya existe en el monolito.
- Persistir telemetría, eventos y alertas mediante `PersistenceAPI`.
- Publicar cambios de estado a los observadores mediante `StatePublisher`.
- Permitir que los observadores se suscriban y reciban las actualizaciones correspondientes.
- Consultar los datos de red/topología y las métricas necesarias mediante las interfaces de persistencia/consulta representadas.

#### Refactor de procesamiento a Pipeline

Se solicita evaluar y, si es viable, organizar el procesamiento de `TelemetryEventProcessor` como un **Pipeline** de etapas explícitas. La refactorización solo se acepta si:
- Conserva exactamente las reglas, validaciones, orden semántico y resultados del monolito.
- No cambia el comportamiento ante datagramas válidos, inválidos, duplicados o eventos críticos.
- No introduce etapas que alteren los datos o los estados sin respaldo en el código actual.
- Permite probar cada etapa y el pipeline completo.
- No convierte el pipeline en una abstracción excesiva.

Primero identifica el flujo actual y sus dependencias. Después propone una correspondencia de etapas. Si el código existente ya está suficientemente modularizado, conserva su estructura y agrega únicamente el adaptador necesario.

#### Persistencia y publicación

- `PersistenceAPI` debe encapsular el acceso a almacenamiento.
- `StatePublisher` debe notificar cambios mediante un mecanismo Observer basado en callbacks/eventos, no mediante polling continuo desde los clientes.
- Si el procesamiento persiste un evento y publica una notificación, analiza el orden y el manejo de fallas para no anunciar como persistido un cambio que no lo esté.
- No sacrifiques la confiabilidad del consumo Kafka: revisa cuidadosamente el momento de confirmar offsets en relación con la persistencia y los efectos secundarios.
- Diseña las operaciones para tolerar reintentos e idempotencia cuando sea necesario.

### 5.7 OperativeStorage

**Nodo/dispositivo:** `OperativeStorage`  
**Entorno de base de datos:** `PostgreSQL-16`  
**Componentes:**
- `TelemetryDB`
- `NetworkCatalogDB`
- `dbDriver`

El diagrama anota que las estructuras de almacenamiento representadas corresponden a esquemas de una misma base de datos; verifica esta interpretación contra el diagrama y el código actual antes de definir la configuración física. No crees bases independientes por defecto.

**Responsabilidad:**
- Persistir la telemetría/eventos requeridos por el procesamiento.
- Mantener el catálogo de red/topología consultado por los servicios.
- Proveer las operaciones que necesita `PersistenceAPI`.
- Mantener los contratos de persistencia aislados de la lógica de negocio.

No cambies el modelo de datos del monolito salvo que sea estrictamente necesario para que los componentes distribuidos compartan el acceso. Toda migración debe ser compatible con los datos y el comportamiento existentes.

### 5.8 COD

**Nodo/dispositivo:** `COD`  
**Entorno:** `JVM-17 / Apache-Tomcat`  
**Almacenamiento indicado:** `PostgreSQL-16`  
**Componentes:**
- `MonitoringObserver`
- `UsersManagement`
- `UI`
- `OrganizationDB`

**Operaciones/relaciones visibles:**
- `subscribe`
- `updateState`
- `displayContent`
- `manageUsers`
- `dbDriver`

**Responsabilidad:**
- Mantener la interfaz de operación del COD.
- Recibir actualizaciones del estado operativo mediante `MonitoringObserver`.
- Actualizar la vista/UI con los cambios notificados.
- Mantener la funcionalidad de administración de usuarios que ya exista en el monolito y que esté dentro del alcance necesario.
- Persistir los datos organizacionales en `OrganizationDB`.
- No acceder directamente a Kafka desde la UI o desde el navegador.
- No acoplar el frontend a las clases internas de TelemetryProcessing.

`MonitoringObserver` debe implementar el patrón **Observer** usando callbacks/eventos distribuidos. La notificación debe llegar al proceso COD a través de la interfaz remota definida con ZeroC Ice (o el mecanismo de callback que el diagrama ya represente). La UI puede actualizarse mediante el mecanismo web existente (SSE indicado en el diagrama, si ya está contemplado en el proyecto); no reemplaces SSE por WebSockets sin una razón técnica demostrable.

### 5.9 OperatorTerminal

**Nodo/dispositivo:** `OperatorTerminal`  
**Entorno:** `JVM-17`  
**Componente:**
- `MaintenanceAPP`

**Responsabilidad:**
- Representar la terminal de operación/mantenimiento indicada.
- Conservar las operaciones funcionales que ya existan en el monolito y que correspondan al diagrama.
- Conectarse al sistema a través de las interfaces/proxies definidas, sin acceder directamente a la base de datos o a Kafka.
- Si el terminal solo se simula en el entorno del proyecto, mantener una simulación local clara y documentada.

### 5.10 Analytics

**Nodo/dispositivo:** `Analytics`  
**Entorno:** `JVM-17`  
**Componentes:**
- `ReportsCoordinator`
- `ReportsService`
- `ETL-Ingestor`

**Operaciones/relaciones visibles:**
- `start`
- `generateReport`
- `extractTelemetryItems`
- `getTask`
- `subscribeWorker`
- `notify`
- `addPartialResult`
- `processAnalytics`

**Responsabilidad:**
- Coordinar la generación de reportes analíticos R7.
- Extraer telemetría histórica y los datos de red/topología necesarios.
- Ejecutar el ETL requerido sin alterar el significado de los datos.
- Distribuir trabajo analítico a los workers.
- Recibir resultados parciales y consolidarlos.
- Publicar/entregar el resultado mensual mediante `ReportsService`.

No vuelvas a implementar las fórmulas de R7 si ya están en el monolito: identifica y reutiliza el cálculo existente.

### 5.11 Worker1

**Nodo/dispositivo:** `Worker1`  
**Componente:** `AnalyticsWorker`  
**Operaciones/relaciones visibles:**
- `getTask`
- `subscribeWorker`
- `notify`
- `addPartialResult`
- `processAnalytics`

**Responsabilidad:**
- Implementar el patrón **Master-Worker**.
- `ReportsCoordinator` actúa como master/coordinador y distribuye tareas.
- `AnalyticsWorker` obtiene tareas, procesa su partición y devuelve resultados parciales.
- El coordinador agrega/consolida los resultados y determina cuándo el trabajo está completo.
- Debe existir una estrategia definida para worker caído, tarea expirada, reintento, resultado duplicado y resultado tardío.
- La asignación de tareas y la consolidación deben ser idempotentes.
- No se debe dar por terminado un reporte hasta contar con todas las particiones requeridas o aplicar explícitamente una política de error documentada.

Si el proyecto solo dispone de una instancia Worker1, implementa el contrato de manera que pueda ejecutarse más de una instancia sin rediseñar el sistema. No inventes un clúster complejo de workers.

### 5.12 DataWarehouse

**Nodo/dispositivo:** `DataWarehouse`  
**Entorno:** `PostgreSQL-16`  
**Componentes:**
- `TelemetryDW`

**Operación/relación visible:**
- `bulkLoad`

**Responsabilidad:**
- Almacenar datos preparados y resultados analíticos históricos para R7.
- Recibir cargas masivas desde el flujo Analytics/ETL.
- Mantener la separación entre almacenamiento operativo y almacenamiento analítico.
- Reutilizar las tablas, modelos y cálculos del monolito cuando sean aplicables.

No hagas que el procesamiento operativo consulte el Data Warehouse para atender R4 en tiempo real. Tampoco hagas que el ETL modifique datos operativos.

## 6. ZeroC Ice 3.8: middleware y contratos remotos

Integra ZeroC Ice 3.8 como middleware de comunicación entre los componentes distribuidos que el diagrama conecta mediante interfaces remotas.

### 6.1 Reglas para las interfaces

1. Inspecciona el diagrama y el código para identificar cada interfaz requerida/provista y sus consumidores.
2. Define contratos Slice (`.ice`) explícitos y versionables.
3. Mantén las interfaces remotas pequeñas, estables y orientadas a operaciones de aplicación.
4. No expongas entidades ORM ni clases internas del monolito como tipos remotos.
5. Usa DTOs/structs Slice para transportar los datos estrictamente necesarios.
6. Documenta por cada operación: proveedor, consumidor, dirección, parámetros, respuesta, errores, semántica de entrega y modo de invocación.
7. No inventes interfaces que no se desprendan del diagrama o de la necesidad demostrada por el código.

### 6.2 Invocación síncrona

Utiliza llamadas Ice síncronas para operaciones request/response que necesiten una respuesta inmediata y no impliquen callbacks, por ejemplo:
- Envío/aceptación de un lote cuando el emisor necesita conocer si el receptor lo aceptó.
- Consultas puntuales de catálogo/topología o información necesaria para una operación inmediata.
- Consultas de estado o de resultado de un trabajo, cuando el contrato existente lo requiera.

No mantengas una llamada síncrona abierta durante un procesamiento largo, una generación de reporte o una espera por un worker.

### 6.3 Invocación asíncrona y callbacks

Utiliza invocaciones asíncronas de Ice (AMI/AMD según corresponda a la API de Ice 3.8 y al lenguaje empleado) cuando:
- El emisor no deba bloquearse esperando el procesamiento.
- Exista un callback explícito representado por el diagrama.
- `StatePublisher` deba notificar a `MonitoringObserver`.
- El coordinador de Analytics deba recibir notificaciones/resultados de workers mediante callbacks.
- Un componente se suscriba a eventos y reciba actualizaciones posteriores.

Para callbacks:
- Define interfaces callback Slice explícitas.
- Define cómo se registra y elimina una suscripción.
- Evita callbacks duplicados y gestiona suscripciones caducadas.
- Maneja desconexión del consumidor, timeouts y errores de callback.
- No bloquees hilos críticos del procesamiento esperando que un callback termine.
- No confundas asincronía de Ice con mensajería durable: Ice callbacks no sustituyen Kafka ni Outbox.

### 6.4 Configuración y ejecución

- Usa la versión de ZeroC Ice compatible con Java 17 y el proyecto; confirma la versión exacta 3.8 y dependencias disponibles antes de codificar.
- Centraliza endpoints, puertos, timeouts, identidad de adaptadores y propiedades en configuración externa.
- No hardcodees direcciones IP o puertos dentro de las clases de negocio.
- Define cómo iniciar cada nodo en local.
- Genera/compila código Slice de forma reproducible mediante el build tool existente.
- No agregues simultáneamente versiones incompatibles de Ice ni mezcles APIs antiguas con nuevas.

## 7. Patrones arquitectónicos y de integración obligatorios

Implementa los patrones que aparecen en el diagrama o que el usuario ha señalado, sin añadir complejidad innecesaria:

### 7.1 Observer
- `StatePublisher` publica cambios operativos.
- `MonitoringObserver` se suscribe y recibe notificaciones/callbacks.
- La UI presenta el estado recibido.
- Debe haber registro/desregistro y manejo de consumidores desconectados.

### 7.2 Reliable Messaging
- `Outbox` persiste mensajes pendientes antes del envío.
- `TelemetrySender` recupera pendientes (`fetchPending`), envía y marca ACK (`markAck`) solo tras confirmación.
- El receptor usa `IdempotentReceiver`.
- Los consumidores Kafka procesan de manera idempotente.
- La confirmación de offsets se coordina con la persistencia y el resultado del procesamiento.

### 7.3 Proxy
- `IngestionProxy` expone el punto de entrada de ingestión y desacopla clientes del receptor.
- Usa proxies Ice generados/configurados según el contrato Slice.
- No introduzcas capas proxy duplicadas sin justificación.

### 7.4 Message Broker / Publish-Subscribe
- Kafka es el broker real.
- Ingestion publica eventos/lotes.
- TelemetryProcessing consume.
- Configura topics y grupos con nombres documentados.
- Define estrategia de particionado/clave de mensaje basada en el orden requerido por el dominio (por ejemplo, identificador del medidor/transformador), verificando primero las reglas del monolito.
- No afirmes orden global si Kafka solo garantiza orden dentro de una partición.

### 7.5 Master-Worker
- `ReportsCoordinator` divide y distribuye trabajo.
- `AnalyticsWorker` procesa tareas.
- Workers devuelven resultados parciales.
- Coordinador consolida y persiste/carga resultados.
- Define identificadores de trabajo, partición, intento y correlación.
- Tolera duplicados, reintentos y workers caídos.

### 7.6 Pipeline
- `TelemetryEventProcessor` organiza etapas del procesamiento actual.
- El pipeline conserva el comportamiento y el orden lógico original.
- Evita abstraer operaciones que no necesitan ser etapas independientes.

## 8. Requisitos transversales de confiabilidad

Diseña e implementa con semántica explícita. No uses expresiones vagas como “exactly once” sin demostrar cómo se consigue de extremo a extremo.

Debes documentar:
- Semántica de entrega por salto: at-most-once, at-least-once o equivalente.
- Qué evento constituye aceptación del lote.
- Cuándo se persiste un mensaje y cuándo se confirma.
- Qué ocurre ante caída de Ingestion, Kafka, TelemetryProcessing, PostgreSQL, COD o Worker.
- Cómo se evitan efectos duplicados.
- Cómo se recuperan mensajes pendientes y tareas incompletas.
- Qué timeouts y políticas de retry se usan.
- Cómo se evita perder notificaciones importantes.
- Qué datos se pueden reconstruir y desde qué fuente.

Prefiere entrega at-least-once con procesamiento idempotente cuando sea la solución coherente con el diseño. No prometas exactly-once si la transacción no cubre realmente broker, base de datos y efectos remotos.

## 9. Reglas de implementación y estructura del repositorio

Antes de crear archivos:
- Inspecciona el árbol completo del repositorio.
- Identifica build tool (Maven/Gradle), versiones Java, módulos, convenciones, tests, configuración y dependencias.
- Identifica cómo se ejecuta actualmente el monolito.
- Identifica datasets y formatos existentes.
- Identifica si ya hay Docker, Compose, scripts o variables de entorno.
- Ejecuta y registra el estado inicial de las pruebas del monolito.

Luego:
- Mantén `src/monolito/` intacta, salvo que una extracción mínima sea imprescindible y esté justificada.
- Implementa todo lo nuevo dentro de `src/arquitectura-distribuida/`, siguiendo las convenciones existentes.
- Evita modificar archivos globales del proyecto salvo para añadir dependencias, tareas de build o configuración estrictamente necesarias.
- No muevas ni renombres archivos del monolito.
- No dupliques los datasets si se pueden referenciar mediante configuración.
- No subas credenciales ni secretos al repositorio.
- Añade configuración de ejemplo (`.env.example` o equivalente), nunca valores secretos.
- Si el repositorio tiene un único build, integra los módulos distribuidos de la forma menos invasiva posible.

La estructura exacta de carpetas debe decidirse tras inspeccionar el repositorio. No impongas una estructura genérica si la existente ofrece una solución más sencilla.

## 10. Pruebas obligatorias

Las pruebas deben demostrar que la distribución conserva la funcionalidad.

### 10.1 Línea base del monolito
- Ejecuta las pruebas actuales antes de modificar.
- Registra qué pasa y qué pruebas ya fallaban.
- Conserva una forma de comparar los resultados del monolito con los de la versión distribuida.

### 10.2 Pruebas de componentes
- Validación de lotes.
- Idempotencia del receptor.
- Outbox: persistencia, recuperación, reenvío y ACK.
- Serialización/deserialización de eventos.
- Cada etapa del Pipeline y el Pipeline completo.
- Persistencia y lectura de telemetría/alertas.
- Publicación y recepción Observer.
- Asignación y procesamiento de tareas Master-Worker.
- Consolidación de resultados parciales.
- ETL y bulk load.

### 10.3 Pruebas de integración
- SmartMeter/Macrometer → Ingestion.
- Ingestion → Kafka.
- Kafka → TelemetryProcessing.
- TelemetryProcessing → OperativeStorage.
- StatePublisher → MonitoringObserver → UI/SSE, según el flujo existente.
- Analytics → Worker1 → DataWarehouse.
- Invocaciones síncronas y callbacks asíncronos Ice.

### 10.4 Pruebas de regresión funcional
Para entradas equivalentes, comparar la salida y efectos funcionales del monolito con los de la versión distribuida:
- mismos estados operativos,
- mismas alertas y clasificaciones,
- mismas persistencias relevantes,
- mismos resultados analíticos R7,
- mismas reglas de validación,
- mismo tratamiento de datos inválidos y duplicados.

No aceptes diferencias funcionales sin una explicación demostrable y aprobación del usuario.

### 10.5 Pruebas de fallos
Simula, al menos donde sea viable:
- Ingestion no disponible.
- Kafka temporalmente no disponible.
- PostgreSQL no disponible.
- Consumer reiniciado durante procesamiento.
- Reentrega de un lote.
- Worker desconectado o reiniciado.
- Callback Observer fallido.
- Reintento de una tarea o resultado parcial duplicado.

## 11. Entregables

Al finalizar, la carpeta `src/arquitectura-distribuida/` debe contener, según la estructura acordada por OPUS:

1. Código fuente de los nodos y componentes del diagrama.
2. Contratos Slice de ZeroC Ice.
3. Integración real con Kafka.
4. Configuración de PostgreSQL y scripts/migraciones requeridos.
5. Implementación Outbox / Reliable Messaging.
6. Implementación Observer y callbacks.
7. Implementación Master-Worker para R7.
8. Pipeline de procesamiento, solo si puede extraerse sin cambiar comportamiento.
9. Configuración local reproducible (Docker Compose si corresponde).
10. Scripts o instrucciones para ejecutar cada nodo y el sistema completo.
11. Pruebas unitarias, de integración y regresión.
12. `IMPLEMENTATION_PLAN.md`.
13. `ARCHITECTURE.md`, con:
    - nodos y componentes,
    - responsabilidades,
    - interfaces remotas y operaciones,
    - conexiones y protocolos,
    - topics Kafka,
    - flujos síncronos y asíncronos,
    - callbacks y suscripciones,
    - políticas de entrega, ACK, retry e idempotencia,
    - decisiones técnicas y limitaciones conocidas.
14. `README.md` con instrucciones claras para construir, configurar, iniciar, probar y detener el sistema.

## 12. Criterios de aceptación

La tarea no está terminada hasta que se cumpla todo lo siguiente:

- [ ] `src/monolito/` conserva su lógica y sigue funcionando.
- [ ] Existe una versión distribuida independiente bajo `src/arquitectura-distribuida/`.
- [ ] Los nodos y componentes implementados corresponden al diagrama SmartGridV1.
- [ ] Los emisores de mediciones pueden enviar datos al nodo Ingestion.
- [ ] El flujo de Outbox permite reintentar sin perder lotes.
- [ ] Ingestion valida y deduplica lotes.
- [ ] Kafka funciona como broker real.
- [ ] TelemetryProcessing consume y procesa eventos.
- [ ] El procesamiento mantiene el comportamiento funcional del monolito.
- [ ] Los eventos/alertas se persisten en OperativeStorage.
- [ ] Observer notifica al COD mediante callbacks y la UI refleja las actualizaciones.
- [ ] Analytics coordina tareas Master-Worker.
- [ ] Los workers producen resultados parciales que se consolidan correctamente.
- [ ] Los resultados R7 se cargan en TelemetryDW.
- [ ] ZeroC Ice 3.8 se utiliza en las interacciones remotas que correspondan al diagrama.
- [ ] Las llamadas sin callback son síncronas cuando requieren respuesta inmediata.
- [ ] Las interacciones con callback se implementan asíncronamente.
- [ ] Se documentan y prueban fallas, reintentos, ACK e idempotencia.
- [ ] Las pruebas de regresión muestran equivalencia funcional con el monolito.
- [ ] Se puede ejecutar el sistema distribuido siguiendo el README.

Si una casilla no puede completarse, no la marques como cumplida: explica qué falta, por qué y qué evidencia se obtuvo.

## 13. Protocolo para resolver ambigüedades

No preguntes al usuario por detalles que puedas descubrir inspeccionando el código, la configuración, los tests o el diagrama.

Si encuentras una ambigüedad:
1. Busca evidencia en el monolito y en el deployment.
2. Comprueba si la decisión afecta la lógica de negocio o solo el transporte.
3. Prefiere la solución mínima que conserve el comportamiento.
4. Registra la decisión y su justificación en `IMPLEMENTATION_PLAN.md` o `ARCHITECTURE.md`.
5. Consulta al usuario únicamente si hay dos interpretaciones incompatibles que no puedan resolverse con evidencia y que afecten el comportamiento, los datos o el alcance.

Ejemplos de aspectos que debes verificar y no asumir:
- Qué campos exactos componen un datagrama.
- Qué identificador permite deduplicar un lote.
- Si la lectura del macromedidor ya tiene Outbox o requiere persistencia nueva.
- Qué eventos disparan una actualización de estado.
- Qué significa exactamente `getLatestWasteAvg` en el código actual.
- Cómo se calcula el balance mensual y el porcentaje de pérdidas.
- Cómo se particiona el trabajo R7 sin cambiar el resultado.
- Qué operaciones del diagrama son llamadas Ice y cuáles son mensajes Kafka.
- Qué componentes están en un mismo proceso y cuáles son procesos separados.
- Qué información se entrega a la UI y mediante qué canal.

No deduzcas una operación remota solo por el nombre de una flecha si el código o la notación del diagrama no permiten establecerlo. Registra la interpretación y pide aclaración solo si es bloqueante.

## 14. Informe final

Al terminar, entrega un resumen técnico que incluya:

1. Nodos/componentes implementados y ubicación de sus archivos.
2. Interfaces Slice creadas y operaciones.
3. Topics Kafka y configuración.
4. Flujos síncronos y asíncronos Ice.
5. Cómo se implementaron Observer, Reliable Messaging, Proxy, Message Broker, Master-Worker y Pipeline.
6. Decisiones de persistencia y manejo de fallos.
7. Pruebas ejecutadas y resultados concretos.
8. Comparación de regresión con el monolito.
9. Instrucciones exactas para ejecutar cada proceso.
10. Pendientes, limitaciones o decisiones que requieran intervención humana.

**Empieza ahora por el análisis de OPUS. Completa el plan de ejecución y, cuando esté validado, inicia la implementación con SONNET siguiendo ese plan. No te detengas después de entregar el plan.**
