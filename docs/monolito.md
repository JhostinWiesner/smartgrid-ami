# Monolito (`src/monolito-base`)

Línea base experimental ([ADR 0009](adr/0009-monolito-sincrono-polling.md)): un único proceso Spring Boot, llamadas
síncronas en memoria, una sola base de datos, sin colas, sin Observer y sin distribución de carga. Toda la lógica de
dominio vive en `comun`; el monolito solo orquesta E/S, HTTP y persistencia. Dependencias y decisiones:
[ADR 0016](adr/0016-monolito-dependencias-y-decisiones.md).

## Arquitectura: componente del diagrama base → paquete

Es un solo proceso, pero sus módulos corresponden uno a uno con los componentes del diagrama de despliegue base. La
**única desviación** es la que exige el enunciado: un proceso y un PostgreSQL (el diagrama refinado separa nodos).

| Componente del diagrama | Paquete (`co.edu.smartgrid.monolito`) | Qué hace |
|---|---|---|
| IoT-Receiver | `recepcion` (`IoTReceiver`, `RecepcionService`, `ProcesadorLote`) | `POST /api/v1/datagramas/lote` y `POST /api/v1/reportes-campo` del contrato; una transacción por lote |
| TelemetryProcessor | `procesamiento` | Validación con `Topologia` (RF1.2; sintéticos `SYN-*` incluidos) e inserción idempotente de lecturas |
| CriticalEventManager | `eventos` | Interpretación de eventos con `ReglasEstado`, retención del estado, eventos, `estado_actual` y `cambio_estado` |
| PersistenceAPI | `persistencia` | Repositorios JDBC (`JdbcTemplate`, `unnest`, `COPY`) |
| CurrentStatusCache | `estado` | Mapa en memoria del estado vigente, actualizado tras el commit de la transacción que escribe `estado_actual` |
| Monitoring y UI | `consola` | `/consola` (Thymeleaf + Leaflet) y `GET /api/v1/estado` |
| Users / OrganizationDB | `usuarios` / esquema `organizacion` | Sesión, BCrypt, roles y CRUD mínimo |
| DataIngestor | `precarga` | Carga del año con `COPY` |
| DataProcessor / OLAP-DW | `analitica` / esquema `analitica` | Análisis anual secuencial y resultados de R7 |

Flujo de un lote: validar (en memoria) → lock del transformador → transacción { insertar lecturas con
`INSERT … SELECT unnest(…) ON CONFLICT DO NOTHING RETURNING`; eventos; estado } → commit → actualizar la caché → responder
`200` con la `RespuestaLote`. `recibido_en` lo fija el backend al entrar la petición; `persistido_en`, la base al insertar.
Un código de evento no configurado no rechaza el datagrama (`CODIGO_DESCONOCIDO`, prioridad Media, sin cambiar el estado).
La retención del estado (transitorio, hasta restablecimiento, persistente) está en el [ADR 0008](adr/0008-codigos-evento-y-estados.md).
Un lote de más de 1000 datagramas da `400`; un reporte con un código fuera del catálogo da `200` con `RECHAZADO`.

## Cómo ejecutarlo

Requisitos: JDK 17 y Docker. Desde la raíz del repositorio:

```
./gradlew :monolito-base:bootJar
docker compose -f docker/monolito/docker-compose.yml up -d --build      # app en :8080 y PostgreSQL 16.6 en :5433
./gradlew :simulador-ami:run --args="--transporte=http --url=http://localhost:8080 --duracion=300 --velocidad=1"   # HTTP: solo pruebas manuales; las mediciones usan Ice (ADR 0009)
```

La base usa `docker/postgres/postgresql.conf` (la misma del distribuido; `shared_buffers = 4GB`: Docker Desktop necesita
unos 6 GB). Variables: `SMARTGRID_DB_URL`, `SMARTGRID_DB_USER`, `SMARTGRID_DB_PASSWORD`, `SMARTGRID_DATA_DIR`,
`SMARTGRID_PUERTO`, `SMARTGRID_SESION_INACTIVIDAD`, `SMARTGRID_TILES_URL` (teselas del mapa; sin internet se ven los
marcadores sobre fondo vacío), `SMARTGRID_POLLING_MS`. Al arrancar aplica las migraciones (V1 a V7) y carga con upsert el
catálogo (`data/` y `operadores.csv`) y los usuarios. Entre corridas de tiempo real:
`docker/postgres/reiniciar-operacion.sql` (también limpia la sospecha de fraude persistente).

Pruebas (`./gradlew :monolito-base:test`): Testcontainers con PostgreSQL 16.6 por defecto (necesita Docker); incluyen una
prueba de extremo a extremo con el simulador por HTTP y otra por Ice (`RecepcionIceTest`: lote nuevo, duplicado, rechazado,
reporte de campo y `registro-emitidos.csv` igual por HTTP y por Ice con la misma semilla).

## Recepción por ZeroC Ice
Además del HTTP, el monolito escucha el `TelemetryIngestor` del Slice compartido (`src/contratos-ice/slice/Telemetry.ice`) en
`tcp -h 0.0.0.0 -p 10000` (puerto 10000 expuesto en `docker/monolito/docker-compose.yml`). Es la forma de medirlo contra el
distribuido con el mismo transporte: `--transporte=ice --ice-proxy='TelemetryIngestor:tcp -h <ip> -p 10000'`. El servant es
síncrono (valida, clasifica, persiste y actualiza el estado antes de responder, sin colas) y usa el mismo `RecepcionService`
que HTTP. Variables: `SMARTGRID_ICE_ENDPOINTS`, `SMARTGRID_ICE_POOL_SIZE` y `SMARTGRID_ICE_POOL_SIZE_MAX`
(`Ice.ThreadPool.Server.Size/SizeMax`, por defecto 8 y 32: es la concurrencia de la línea base y debe anotarse con cada
corrida) y `SMARTGRID_ICE_HABILITADO`. Correspondencia con el contrato: `InvalidRequestException` es rechazo permanente y
`ServiceUnavailableException` (base sin respuesta o pool de conexiones agotado) es reintento.

## Precarga del año

Comando aparte (perfil `precarga`, sin servidor web). El archivo de 47 GB **no está en el repositorio** (ADR 0004):

```
docker compose -f docker/monolito/docker-compose.yml run --rm \
  -e SPRING_PROFILES_ACTIVE=precarga -e TELEMETRIA_CSV=/telemetria/telemetria_ami_piloto.csv \
  -v /ruta/al/directorio:/telemetria:ro app
```

Lo recorre en streaming (nunca en memoria), convierte la potencia a vatios enteros exactos y lo carga con `COPY`
(CopyManager de PgJDBC) en bloques de 10 M de filas (`PRECARGA_FILAS_POR_BLOQUE`), cada uno con su transacción. Registra
filas y tiempo total (ese tiempo se reporta aparte del análisis, ADR 0012). Si `analitica.lectura_historica` ya tiene datos
se niega, salvo `PRECARGA_TRUNCAR=true`; una fila fuera de 2025 hace fallar la carga. Se prueba con `data/muestras`.

## Análisis anual (R7)

- `POST /api/v1/analisis` crea una fila en `analitica.ejecucion` (`MONOLITO`, `trabajadores = 1`) y responde **202** con el
  id; corre en un hilo propio, de forma secuencial. Una segunda corrida simultánea da **409**.
- Recorre `analitica.lectura_historica` con un cursor JDBC en streaming (autocommit en falso, `fetchSize` 10 000); la
  lógica es la de `comun` (`AcumuladorPotencia`, `Balance`, `ClasificacionPerdidas`, `Criticos`); no hay `SUM` ni `GROUP BY`.
  Guarda `energia_mensual`, `balance_transformador`, `balance_circuito` y `critico`, y las lecturas y el tiempo en `ejecucion`.
- `GET /api/v1/analisis`, `GET /api/v1/analisis/{id}` (estado, lecturas, duración), `GET /api/v1/analisis/{id}/balance`
  (`nivel=transformador|circuito`, `circuito`, `transformador`, `mes=YYYY-MM`) y `GET /api/v1/analisis/{id}/criticos`
  exponen los resultados (ADR 0014). La consola tiene la vista `/consola/r7`.
- Críticos: del transformador, `primer_mes` es el primero de un par consecutivo en ALTO RIESGO y `meses_alto_riesgo` el
  total; del circuito, el menor `primer_mes` de sus críticos y la suma de sus meses.

## Corrida con el dataset completo

Pasos para la corrida experimental con los 756.864.000 de lecturas (el archivo de 47 GB no está en el repositorio):

1. **Levantar el monolito:** `./gradlew :monolito-base:bootJar` y
   `docker compose -f docker/monolito/docker-compose.yml up -d --build` (PostgreSQL 16.6 con `docker/postgres/postgresql.conf`;
   Docker con unos 6 GB de memoria y espacio para ~60 GB de datos en el volumen `monolito-datos`).
2. **Precarga** (una sola vez): ejecutar el comando de «Precarga del año» con `TELEMETRIA_CSV` apuntando al archivo.
   **Registrar el tiempo total** que imprime al terminar (`PRECARGA OK: <filas> filas, <s> s`); se reporta aparte del análisis
   (ADR 0012). Verificar que sean 756.864.000 filas.
3. **Análisis:** iniciar sesión como `analista` y lanzar `POST /api/v1/analisis` (o el botón de `/consola/r7`); consultar
   `GET /api/v1/analisis/{id}` hasta `COMPLETADA`.
   - **Verificar las 960 filas** de `GET /api/v1/analisis/{id}/balance` contra `data/balance_mensual_referencia.csv`
     (±0.01 kWh y porcentaje; clasificación idéntica) y los críticos T-102, T-115, T-205, T-308 y T-412 (4 circuitos críticos).
   - **Anotar el tiempo:** `fin − inicio` de la fila de `analitica.ejecucion` (`duracionSegundos` en el estado de la ejecución).
4. **Corridas del simulador** (escenario QAW 1: `--velocidad=1 --intervalo=30`), con k = 10, 50 y 100, misma semilla y una
   `--corrida` y una `--salida` distintas por repetición; entre corridas, `docker/postgres/reiniciar-operacion.sql`.
   **Las mediciones usan Ice** (el mismo transporte que el distribuido, ADR 0009); la orquestación completa está en
   [plan-experimental.md](plan-experimental.md) y [pruebas-sala.md](pruebas-sala.md) (`scripts/pruebas/p1-escalones.sh`):

   ```
   ./gradlew :simulador-ami:run --args="--transporte=ice --ice-proxy='TelemetryIngestor:tcp -h localhost -p 10000' --k=10  --velocidad=1 --intervalo=30 --duracion=600 --semilla=42 --corrida=mono-k10-r1  --salida=salidas/mono-k10-r1"
   ./gradlew :simulador-ami:run --args="--transporte=ice --ice-proxy='TelemetryIngestor:tcp -h localhost -p 10000' --k=50  --velocidad=1 --intervalo=30 --duracion=600 --semilla=42 --corrida=mono-k50-r1  --salida=salidas/mono-k50-r1"
   ./gradlew :simulador-ami:run --args="--transporte=ice --ice-proxy='TelemetryIngestor:tcp -h localhost -p 10000' --k=100 --velocidad=1 --intervalo=30 --duracion=600 --semilla=42 --corrida=mono-k100-r1 --salida=salidas/mono-k100-r1"
   ```

   Con `--velocidad=0` solo se busca la saturación. La conciliación y las latencias se calculan con `operacion.lectura`
   (`emitido_en`, `recibido_en`, `persistido_en`), el `registro-emitidos.csv` del simulador y `/actuator/metrics`.

## Autenticación y clientes

- **Consolas y navegadores:** inicio de sesión por formulario (`/login`) y cookie `JSESSIONID`; la sesión expira por
  inactividad (`SMARTGRID_SESION_INACTIVIDAD`, 30 minutos por defecto). La consola usa la sesión: no hay parámetro `?operador=`.
- **HTTP Basic (solo scripts, operaciones ocasionales):** vale en `/api/**`, pero **recalcula BCrypt en cada petición**
  (costo deliberado, ~100 ms) y **no crea sesión**. No lo use para consultar seguido. Los clientes que consultan con
  frecuencia (las 30 consolas del escenario 3) **inician sesión por formulario una vez y reutilizan la cookie
  `JSESSIONID`**; la prueba del escenario 3 lo hace así.
- **Recepción** (`POST /api/v1/datagramas/lote` y `POST /api/v1/reportes-campo`): sin sesión; los emisores no son usuarios humanos.

### Permisos

| Rol | Puede |
|---|---|
| `OPERADOR` | `/consola` y `GET /api/v1/estado` con solo sus circuitos asignados (tomados de la sesión) |
| `ANALISTA_PERDIDAS` | `/consola/r7`, lanzar el análisis (`POST /api/v1/analisis`) y consultar sus resultados |
| `ADMINISTRADOR` | todo lo anterior, ver toda la red, `/admin/usuarios`, `/admin/asignaciones` y `/actuator` |

## Métricas

Actuator y Micrometer, solo para el administrador (`/actuator/metrics/<nombre>`): timers `monolito.lote.procesamiento` con
`etapa` = `total`, `insercion` y `estado` (con percentiles del total), `monolito.reporte.procesamiento`, y contadores
`monolito.datagramas` (`resultado` = aceptado, duplicado o rechazado) y `monolito.eventos.desconocidos`. La conciliación y
las latencias se calculan después con `operacion.lectura` (`emitido_en`, `recibido_en`, `persistido_en`) y el registro de
emitidos del simulador.

## Usuarios de desarrollo

Contraseñas **solo para desarrollo** (no usar en producción). Se cargan al arrancar desde
`comun/src/main/resources/config/usuarios.csv`; solo se crean los que faltan (nunca se pisa una contraseña existente):

| Usuario | Contraseña | Rol |
|---|---|---|
| `op01` … `op30` | `op01-dev` … `op30-dev` | `OPERADOR` (OP-01 a OP-30; ocho en MT-01, ocho en MT-02, siete en MT-03 y siete en MT-04) |
| `analista` | `analista-dev` | `ANALISTA_PERDIDAS` |
| `admin` | `admin-dev` | `ADMINISTRADOR` |

## Notas de calidad de datos

En 3 de los 7 reportes de `eventos_cuadrillas.csv` el medidor pertenece a otro transformador según `medidores.csv`. La ingesta
rechaza esos reportes **tal como vienen en el CSV**; el simulador, al reproducir el CSV, usa el cargador corregido de `comun`
(sin el medidor inconsistente), así que sus siete reportes se aceptan (ver [calidad-datos.md](calidad-datos.md)).
