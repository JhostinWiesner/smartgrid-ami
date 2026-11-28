# 0015 Esquema de base de datos compartido

- Estado: Aceptado
- Fecha: 2026-11-24

## Contexto
Los dos backends deben persistir la telemetría (R6), el estado de la red (R4) y los resultados de R7.
Para que la comparación experimental sea válida, el esquema y la configuración de la base deben ser
iguales en ambos. Además, la telemetría tiene dos usos opuestos: el tiempo real (inserciones continuas
con deduplicación) y el año histórico (756.864.000 filas, una sola carga y recorrido completo).

## Decisión
- **Tres esquemas lógicos**, alineados con las bases del diagrama de despliegue:
  `catalogo` (red, operadores, asignaciones), `operacion` (tiempo real: lecturas, eventos, estado) y
  `analitica` (año histórico y resultados de R7).
- **Dos tablas de lecturas**: `operacion.lectura`, con `datagrama_id` como clave primaria para la
  idempotencia, y `analitica.lectura_historica`, sin clave ni índices, particionada por mes y cargada
  con `COPY` (ADR 0010).
- **Una sola fuente de las migraciones**: archivos Flyway en `comun`
  (`src/main/resources/db/migration/{catalogo,operacion,analitica}`), que cada backend carga desde el
  classpath. El monolito aplica las tres carpetas; cada nodo del distribuido, solo las suyas
  (OperativeStorage: `catalogo` y `operacion`; DataWarehouse: `analitica`). Las versiones son únicas
  entre carpetas (V1, V2, V3) para que puedan aplicarse juntas.
- **Cada backend tiene sus propias bases**, en contenedores Docker con la misma imagen de versión fija
  y el mismo `docker/postgres/postgresql.conf`. Nunca comparten base.
- **Los datos del catálogo los carga la aplicación** al arrancar, con upsert: circuitos,
  transformadores y dispositivos desde los CSV de `data/`; los 30 operadores y sus asignaciones desde
  `comun/src/main/resources/config/operadores.csv` (8, 8, 7 y 7 por circuito).
- **Sin claves foráneas en `operacion`**: admite los sintéticos `SYN-*` (ADR 0012) y evita verificar
  cada inserción; la validación de dispositivos (RF1.2) la hace `Topologia` en memoria.
- **Potencia en vatios enteros** (`potencia_w`) en ambas tablas de lecturas, igual que en `comun`
  (ADR 0006).
- **Resultados de R7 por ejecución** (`analitica.ejecucion`): cada corrida del análisis queda
  identificada con su implementación y su número de trabajadores.
- **Paralelismo de la base desactivado** (`max_parallel_workers_per_gather = 0`): el paralelismo del
  análisis debe venir de la arquitectura, no del motor.

## Alternativas consideradas
- Una sola tabla de lecturas: obliga a mantener un índice de 757 millones de UUID que el análisis no
  usa, o a renunciar a la deduplicación del tiempo real.
- Migraciones copiadas en cada backend: los esquemas terminan divergiendo y la precarga y el escenario
  QAW 5 dejan de ser comparables.
- TimescaleDB: no hace falta; las particiones nativas de PostgreSQL 16 bastan y no agregan dependencias.
- Datos de operadores en una migración SQL: la asignación necesita los circuitos, que se cargan desde
  los CSV; se mantiene un solo mecanismo de carga para todo el catálogo.

## Consecuencias
- Un cambio de esquema afecta a los dos backends y se coordina por PR.
- Los datos persisten en volúmenes de Docker entre reinicios. El año histórico se carga una sola vez
  (estimado: 55 a 60 GB y entre 30 y 60 minutos en disco mecánico, medido aparte); entre corridas de
  tiempo real se ejecuta `docker/postgres/reiniciar-operacion.sql`.
- `analitica.lectura_historica` solo admite 2025: una fila fuera del año falla la carga, lo que detecta
  datos inesperados.

## Actualización (2026-11-24, ADR 0016 y 0008)
- Migraciones nuevas, con versiones únicas entre carpetas: **V4** (`analitica`: resultados de `balance_transformador`
  sin datos admiten nulos y `ejecucion` gana `estado` y `error`), **V5** (carpeta nueva `organizacion`: tabla
  `usuario`), **V6** (`catalogo`: `operador.usuario_id`) y **V7** (`operacion`: `estado_actual.estado_persistente`).
  V1 a V3 no se modifican.
- El monolito aplica las cuatro carpetas. En el distribuido: OperativeStorage aplica `catalogo` y `operacion`;
  DataWarehouse, `analitica`; el nodo COD, `organizacion` (y la parte de `catalogo` que necesite).

## Actualización (2026-11-28, despliegue en las salas)
- En el distribuido, Processing, OperativeStorage y COD **comparten una sola base** y aplican el mismo conjunto de migraciones
  (`catalogo`, `operacion` y `organizacion`): Flyway rechazaba conjuntos distintos sobre la misma base. Ver
  [despliegue-sala.md](../despliegue-sala.md) y el registro de prompts (2026-11-27, Tarea 3).
- DataWarehouse (R7 distribuido) aplica solo `analitica`, en su propia base.
