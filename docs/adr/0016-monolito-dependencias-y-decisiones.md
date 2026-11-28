# 0016 Monolito: dependencias y decisiones de implementación

- Estado: Aceptado
- Fecha: 2026-11-24

## Contexto
`monolito-base` es la línea base experimental (ADR 0009): un único proceso, llamadas síncronas en memoria, una
sola base de datos, sin colas, sin Observer y sin distribución de carga. Toda la lógica de dominio vive en `comun`
(ADR 0003). Este ADR registra las dependencias nuevas (regla de AGENTS.md) y las decisiones de implementación que
no están en los ADR anteriores. Complementa los ADR 0002 (Spring Boot), 0009 (monolito), 0010 (JDBC, COPY, Flyway)
y 0015 (esquema).

## Decisión

### Dependencias
| Dependencia | Versión | Uso |
|---|---|---|
| Spring Boot (plugin y BOM) | 3.5.16 (última 3.5.x; compatible con Java 17) | Aplicación |
| `spring-boot-starter-web` | gestionada | API REST (contrato) y consola |
| `spring-boot-starter-jdbc` | gestionada | `JdbcClient` / `JdbcTemplate` (sin JPA, ADR 0010) |
| `spring-boot-starter-thymeleaf` | gestionada | Consola y vistas de R7 |
| `spring-boot-starter-security` (incluye BCrypt) | gestionada | Inicio de sesión, roles y contraseñas (ver Usuarios) |
| `spring-boot-starter-actuator` (Micrometer) | gestionada | Métricas: timers por lote y contadores (`/actuator/metrics`); sin registro externo |
| `org.postgresql:postgresql` | gestionada | Controlador PgJDBC y `CopyManager` (ADR 0010) |
| `flyway-core` y `flyway-database-postgresql` | gestionadas | Migraciones desde `comun` (ADR 0015) |
| Leaflet | 1.9.4, copiado en `static/vendor/leaflet/` | Mapa; sin CDN (las salas pueden no tener internet). Licencia BSD-2 |
| Testcontainers (`junit-jupiter`, `postgresql`) y `spring-boot-testcontainers` | gestionadas | Pruebas con PostgreSQL 16 real (solo pruebas) |
| `spring-boot-starter-test`, `spring-security-test` | gestionadas | Pruebas |
| `:simulador-ami` | proyecto | Solo pruebas: la prueba de extremo a extremo usa el simulador por HTTP y por Ice |
| `:contratos-ice` (ZeroC Ice 3.7.10, ADR 0017) | proyecto | Contratos Slice compartidos y runtime de Ice: recepción por Ice del monolito. No agrega una dependencia nueva respecto del ADR 0017 |

Quedan fuera: JPA/Hibernate (ADR 0010), WebFlux, brokers y colas (ADR 0009), registros de métricas externos.
Las teselas del mapa son de OpenStreetMap con URL configurable; sin internet se ven los marcadores sobre fondo vacío.

### Trazabilidad con el diagrama de despliegue base
Un solo proceso, pero sus paquetes (`co.edu.smartgrid.monolito`) corresponden uno a uno con los componentes del
diagrama base:

| Componente del diagrama | Paquete / esquema |
|---|---|
| IoT-Receiver | `recepcion` (controladores; `RecepcionService` solo orquesta) |
| TelemetryProcessor | `procesamiento` (validación con `Topologia`, inserción de lecturas) |
| CriticalEventManager | `eventos` (interpretación de eventos, estado y retención) |
| PersistenceAPI | `persistencia` (repositorios JDBC) |
| CurrentStatusCache | `estado` (mapa en memoria con el estado vigente, actualizado en la misma transacción que `operacion.estado_actual`) |
| Monitoring y UI | `consola` |
| Users / OrganizationDB | `usuarios` / esquema `organizacion` |
| DataIngestor | `precarga` |
| DataProcessor / OLAP-DW | `analitica` / esquema `analitica` |

La única desviación respecto del diagrama refinado es la que exige el enunciado: un proceso y un PostgreSQL.

### Recepción
- **Una transacción por lote.** Se inserta con `INSERT … SELECT unnest(…) ON CONFLICT (datagrama_id) DO NOTHING
  RETURNING datagrama_id`: una sola ida a la base y se sabe exactamente cuáles son duplicados (con
  `batchUpdate` y `reWriteBatchedInserts` el controlador no devuelve conteos por fila).
- **Tamaño máximo de lote: 1000 datagramas, inclusive.** Un lote mayor es un 400 y el emisor lo trata como rechazo
  permanente: perdería datos. El simulador valida que `--lote` no lo supere y fragmenta por encima de ese valor.
- Los instantes viajan a la base como texto ISO-8601 con `Z` (no como `Timestamp` en arreglos, que PgJDBC codifica
  con la zona de la JVM) y la JVM arranca en UTC (ADR 0005).
- Solo los datagramas nuevos con código distinto de NORMAL van a `operacion.evento`. Un código no configurado se
  registra como `CODIGO_DESCONOCIDO`, prioridad Media, sin cambiar el estado (ADR 0008).
- **Estado:** retención y capas en `comun` (ADR 0008, «Retención»). El monolito mantiene `CurrentStatusCache` y
  escribe `estado_actual` y `cambio_estado` solo cuando el estado efectivo cambia. La caché se actualiza después del
  commit de la transacción del lote. Como hay un solo proceso, la exclusión es con **locks en memoria**
  (`ReentrantLock`) y no con locks de la base: uno por transformador, tomado antes de la transacción (en orden
  alfabético), y uno por circuito, que solo se toma cuando cambia el estado de un transformador y se suelta al
  terminar la transacción, después de actualizar la caché; así el siguiente lote lee la caché al día y la ruta normal
  no se serializa por circuito. Varios transformadores del mismo circuito en un lote se calculan en cadena.
- Los sintéticos `SYN-*` siguen el mismo camino que los reales, incluido el estado: de lo contrario la prueba de
  carga mediría un sistema más liviano que el real.
- Los dos endpoints de recepción no exigen sesión: los emisores no son usuarios humanos.
- **Recepción por ZeroC Ice** (`recepcion.ice`): `ServidorIce` (ciclo de vida de Spring) abre un adapter con el servant
  `TelemetryIngestor`, que convierte los DTO de Ice a los modelos de `comun` y llama al **mismo** `RecepcionService` que el
  endpoint HTTP (misma validación, locks y transacción). Es síncrono y sin colas (ADR 0009). Endpoint por defecto
  `tcp -h 0.0.0.0 -p 10000` (`SMARTGRID_ICE_ENDPOINTS`); thread pool con `SMARTGRID_ICE_POOL_SIZE` / `SMARTGRID_ICE_POOL_SIZE_MAX`
  (`Ice.ThreadPool.Server.Size/SizeMax`); `SMARTGRID_ICE_HABILITADO=false` no abre el puerto. Correspondencia: resultado por
  datagrama `ACCEPTED/DUPLICATE/REJECTED`; `InvalidRequestException` (lote nulo, vacío, mayor de 1000 o sin `batchId`) es
  rechazo permanente; `ServiceUnavailableException` (base sin respuesta, pool de conexiones de Hikari agotado o fallo
  inesperado) es reintento. Cuando el thread pool de Ice está ocupado, las llamadas esperan en la conexión (backpressure
  de Ice): no hay cola propia.

### Usuarios y OrganizationDB
- Esquema `organizacion` (migración V5, carpeta `organizacion`): `usuario` con roles fijos `ADMINISTRADOR`,
  `OPERADOR` y `ANALISTA_PERDIDAS`; sin editor de permisos. `catalogo.operador` gana `usuario_id` (V6) sin clave
  foránea entre esquemas (en el distribuido estarán en bases distintas).
- Spring Security: formulario con sesión, BCrypt, cierre de sesión y expiración por inactividad
  (`server.servlet.session.timeout`). HTTP Basic solo para operaciones ocasionales de scripts sobre `/api/**` (sin CSRF
  cuando se usa Basic): recalcula BCrypt en cada petición y no crea sesión. Los clientes que consultan seguido (las 30
  consolas) inician sesión por formulario una vez y reutilizan la cookie `JSESSIONID`.
- Permisos: OPERADOR → `/consola` y `/api/v1/estado` con sus circuitos asignados, tomados de la sesión;
  ANALISTA_PERDIDAS → `/consola/r7`, lanza el análisis y consulta sus resultados (es el actor que estima el balance en
  R7 y en el CU-10); ADMINISTRADOR → toda la red, también el análisis y sus resultados, y gestiona usuarios y
  asignaciones (CRUD mínimo).
- Carga inicial desde `comun` (`config/usuarios.csv`): 30 operadores, un administrador y un analista, con contraseñas
  de desarrollo documentadas en `docs/monolito.md` (no son para producción).

### Análisis (R7)
- `POST /api/v1/analisis` responde `202` con el id y corre en un hilo propio, secuencial; `GET /api/v1/analisis/{id}`
  da el estado; una segunda corrida simultánea da `409`. Es el único trabajo en segundo plano del monolito: no es
  una cola ni distribuye carga.
- Cursor JDBC en streaming sobre `analitica.lectura_historica` y cálculo con `comun`; nada de `SUM` ni `GROUP BY`.
- Migración V4 (carpeta `analitica`): `perdidas_kwh`, `porcentaje_perdidas` y `clasificacion` admiten nulos (caso
  `SIN_DATOS_MACROMEDIDOR` de `comun`, sin centinelas) y `ejecucion` gana `estado` y `error`.

### Pruebas
Testcontainers con la configuración por defecto de PostgreSQL 16; el `postgresql.conf` de 4 GB es solo para las
máquinas de los experimentos.

## Alternativas consideradas
- H2 u otra base embebida en las pruebas: no reproduce `COPY`, `unnest`, `ON CONFLICT` ni los locks.
- CDN para Leaflet: las salas pueden estar sin internet.
- Spring Security con OAuth2 o Keycloak: fuera de alcance; basta usuario y clave locales.
- Ejecutar el análisis dentro de la petición HTTP: la corrida real dura horas.
- Cola o `@Async` con un pool para el análisis: metería un patrón en la línea base (ADR 0009).

## Consecuencias
- Las pruebas del monolito y la compilación completa necesitan Docker (en CI, el ejecutor de GitHub lo trae).
- Un cambio de esquema (V4 a V7) afecta también al distribuido y se coordina por PR (ADR 0015).
- La prueba de carga mide el costo real de recepción, validación, persistencia y estado, incluido el de los
  sintéticos.
