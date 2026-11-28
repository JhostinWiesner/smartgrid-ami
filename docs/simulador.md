# Simulador AMI (`src/simulador-ami`)

Generador de carga: reproduce los nodos de borde del diagrama de despliegue y envía telemetría y reportes de
campo según [contrato-datagrama.md](contrato-datagrama.md). Java puro, `HttpClient`, Jackson y
`ScheduledExecutorService` (sin Spring). Reutiliza `comun` (topología, modelo, catálogo de campo, normalización de
`MACRO-T<n>`); no duplica cargadores ni modelos.

## Nodos de borde → clases
| Nodo del diagrama | Clase / paquete | Responsabilidad |
|---|---|---|
| SmartMeter | `borde.SmartMeter` | Genera las lecturas de un medidor. No envía: lo recoge su concentrador |
| Macrometer | `borde.Macrometer` | Genera las lecturas del macromedidor y **concentra** las de los medidores de su transformador |
| TelemetrySender | `borde.TelemetrySender` | Un lote por transformador (fragmentado si supera `--lote`); `persistBatch` → envío → reintento hasta confirmar → `markAck` |
| Outbox | `borde.Outbox<T>` (`OutboxArchivo`, `OutboxMemoria`; fábrica `AlmacenOutbox`) | `persistBatch`, `fetchPending`, `markAck`. **Uno por dispositivo emisor**: en cada Macrometer (lotes) y en cada FieldTerminal (reportes) |
| FieldTerminal | `borde.FieldTerminal` | Terminal de campo de una cuadrilla (`CUAD-01` a `CUAD-05`, lista `--cuadrillas`). **Una instancia por cuadrilla**, con su propia MaintenanceApp y su propio Outbox, igual que cada Macrometer con su TelemetrySender |
| MaintenanceAPP | `borde.MaintenanceApp` | Aplicación de **un** FieldTerminal: emite reportes de campo (`submitOperation`) con códigos del catálogo, los guarda en el outbox de su terminal y los reintenta |

Los medidores **nunca** hablan directo con la ingesta.

## Cortes de red
- **Por macromedidor** (`--corte-red=T-101,MT-02@60+120`): deja sin conexión a todo su transformador; sus lotes quedan en
  **su** outbox y se entregan al volver la red. No retiene lotes de otros transformadores ni reportes de campo.
- **Por terminal** (`--evento=CORTE_TERMINAL@60:CUAD-03+120`, mismo formato `@inicio` y `+duración`): deja sin conexión al
  FieldTerminal de esa cuadrilla. Los reportes emitidos durante el corte quedan en **su** outbox y se entregan al volver la
  red. No afecta a los demás terminales ni a los macromedidores (cada uno tiene su propia conexión y su propio outbox).
- La duración es obligatoria en `CORTE_TERMINAL`. Ambos cortes se evalúan contra el reloj simulado (ver Supuestos).

Escenario `corte-terminal`: CUAD-03 pierde la red de 60 s a 180 s; a los 90 s emite un reporte de fraude
(`DERIVACION_CLANDESTINA_BYPASS` en T-102, medidor SM-0010) y T-102 se marca con fraude para que la telemetría muestre la
pérdida. El reporte se entrega recién al volver la red.

Otros paquetes: `transporte` (interfaz `Transporte`; `TransporteIce`, `TransporteHttp`, `TransporteArchivo`, `TransporteConsola`),
`escenario` (eventos programados y cortes), `generacion` (perfil de carga e ids deterministas), `registro`.

## Coherencia energética (ADR 0006)
- El acumulado emitido por cada dispositivo es la **integral exacta** de la potencia emitida: se acumulan
  vatios-segundo enteros (`acumulado = inicial + ΣW × 30 / 3 600 000`) y solo se redondea el valor emitido
  (3 decimales); nunca se suman incrementos redondeados.
- El macromedidor mide el consumo real de los medidores reales **+ 3.3 %** de pérdidas técnicas (`--perdidas-tecnicas`).
  Con la potencia emitida, el cálculo de `comun` da ≈ 3.3 % de pérdida y NORMAL (hay una prueba).
- Modo fraude (`--fraude=T-102,T-115` o `--fraude=N`): los medidores de esos transformadores registran de menos
  (`--fraude-fraccion`, 30 % por defecto) mientras el macromedidor mide el consumo real; la diferencia aparece como
  pérdida no técnica (ALTO RIESGO en el balance).

## Factor k y dispositivos sintéticos (ADR 0012)
`--k=N` multiplica los dispositivos por N: agrega `9 × (N-1)` medidores sintéticos por transformador, así que el total
es exactamente `720 × N` (k=1 es el piloto: 720 dispositivos, 24 datagramas/s). Sus ids son `SYN-<transformador>-<nnnn>` (p. ej. `SYN-T-101-0007`):
distinguibles, asociados a transformadores existentes y aceptados por la ingesta con
`Topologia.admiteDispositivo(id, transformadorId)`; se filtran con `DispositivoSintetico.esSintetico(id)`.
**No suman al macromedidor**, así que el balance de los dispositivos reales no cambia.

## Reproducibilidad, semilla y corrida
- La `--semilla` fija los **valores** generados (potencia, voltaje, acumulado): misma semilla y escenario ⇒ mismos valores.
  El orden de los hilos no influye (generador por dispositivo).
- Los **ids** (datagramas, lotes y reportes) se derivan de `semilla + corrida + dispositivo + tick` (UUID deterministas).
  La corrida es el identificador del experimento (`--corrida=exp-1`). Si no se da, se reutiliza la guardada en
  `<salida>/corrida.txt` o se genera una nueva al iniciar y se guarda ahí.
  - **Reinicio sobre la misma salida** ⇒ misma corrida ⇒ mismos ids: cada outbox retoma sus pendientes y la
    ingesta trata lo ya recibido como duplicado (idempotencia).
  - **Salida nueva u otro `--corrida`** ⇒ ids distintos: dos experimentos con la misma semilla no llegan como duplicados.
  - Los reportes reproducidos de `eventos_cuadrillas.csv` también toman su id de la corrida (`referenciaExterna` conserva el
    `id_reporte` original). Su `ocurridoEn` es el **instante simulado** en que se emiten (no la fecha histórica del CSV,
    que quedaría fuera de la línea de tiempo de las lecturas); la fecha del CSV va en el campo opcional `fechaOriginal`.
- Reloj simulado: `--duracion` y los segundos de los eventos son **simulados**; `--velocidad=1` es tiempo real,
  `10` es 10x, `0` es lo más rápido posible. `--inicio` por defecto es el **instante real de arranque** (UTC), de modo que
  con `--velocidad=1` las fechas del mapa coinciden con la hora real; fíjelo (p. ej. `--inicio=2025-01-01T00:00:00Z`) para
  reproducir una corrida. `timestamp` es el instante simulado (UTC, desde `--inicio`) y
  `emitidoEn` es el reloj real al generar (para medir latencia). Con `--velocidad=0` un corte de red se resuelve
  en tiempo simulado casi instantáneo (lo mismo vale para los cortes de terminal); para ver reintentos use velocidad moderada (p. ej. `--velocidad=10 --intervalo=1`).

## Supuestos
- **LAST_GASP** deja al dispositivo en silencio **60 s simulados** por defecto tras emitir el evento (`+dur` lo cambia):
  el medidor sin energía no emite. Es un supuesto del simulador (ver ADR 0012).

## Uso en experimentos
- **Tasa de datagramas** = `(720 × k / intervalo) × velocidad` por segundo. Con `--intervalo=30` y `--velocidad=1`:
  k=1 ⇒ 24/s, k=10 ⇒ 240/s, k=50 ⇒ 1 200/s, k=100 ⇒ 2 400/s.
- **Escenario QAW 1:** `--velocidad=1 --intervalo=30` con `--k=10`, `--k=50` y `--k=100` (tiempo real, tasa conocida).
- **`--velocidad=0` solo para buscar la saturación** (genera lo más rápido posible; la tasa deja de ser un parámetro).
- **Comparación monolito / distribuido:** misma `--semilla` y mismo escenario para ambos, con `--corrida` distinta por
  implementación y por repetición (p. ej. `--corrida=mono-k50-r1`, `--corrida=dist-k50-r1`), para que los datos no choquen
  como duplicados en la base de cada una.
```
./gradlew :simulador-ami:run --args="--transporte=ice --ice-proxy='TelemetryIngestor:tcp -h <ip-monolito> -p 10000' --k=50 --velocidad=1 --intervalo=30 --duracion=600 --semilla=42 --corrida=mono-k50-r1 --salida=salidas/mono-k50-r1"
./gradlew :simulador-ami:run --args="--transporte=ice --ice-proxy='TelemetryIngestor:tcp -h <ip-ingestion> -p 10000' --k=50 --velocidad=1 --intervalo=30 --duracion=600 --semilla=42 --corrida=dist-k50-r1 --salida=salidas/dist-k50-r1"
```
Cada corrida usa su propia `--salida` (outbox y registro de emitidos separados). Ambas implementaciones se miden por Ice
(el monolito escucha en el puerto 10000; ver [monolito.md](monolito.md)). Con varias instancias de Ingestion, el proxy admite varios endpoints
(`TelemetryIngestor:tcp -h A -p 10000:tcp -h B -p 10000`) y Ice cambia de endpoint si uno falla.

## Uso
```
./gradlew :simulador-ami:run --args="--help"
./gradlew :simulador-ami:run --args="--transporte=consola --duracion=120 --velocidad=10"
./gradlew :simulador-ami:run --args="--transporte=http --url=http://localhost:8080 --k=10 --duracion=600"
./gradlew :simulador-ami:run --args="--escenario=eventos-mixtos --transporte=archivo"
./gradlew :simulador-ami:run --args="--fraude=5 --duracion=3600 --velocidad=0 --transporte=archivo"
```
Escenarios predefinidos (`--escenario`): `normal`, `lastgasp-circuito` (LAST_GASP de MT-01), `eventos-mixtos`
(OVERLOAD, VOLTAGE_SAG, TAMPER_ALARM, reportes del CSV, LAST_GASP de MT-02), `fraude`, `corte-red`, `corte-terminal`, `reportes`.
Eventos sueltos: `--evento=TIPO@seg[:arg][+dur]` (ver `--help`). Los reportes de campo aceptan la cuadrilla:
`REPORTE@30:FUSIBLE_PRIMARIO_FUNDIDO:T-101:SM-0002:CUAD-03` (sin cuadrilla, se elige una con la semilla).

## Transportes
- `ice`: `TelemetryIngestor.submitDatagramBatch` y `submitFieldReport` sobre el proxy de `--ice-proxy`. `ServiceUnavailableException`
  o error de comunicación ⇒ reintento con backoff; `InvalidRequestException` ⇒ rechazo permanente (ver contrato).
- `http`: `POST /api/v1/datagramas/lote` y `POST /api/v1/reportes-campo`. 200 con respuesta ⇒ se resuelve;
  5xx, 408/429 o error de red ⇒ reintento con backoff; otros 4xx ⇒ rechazo permanente (lotes y reportes por igual).
- `archivo`: `<salida>/lotes.jsonl` y `reportes.jsonl` (confirma todo; detecta duplicados). Para probar sin backend.
- `consola`: un resumen por lote (o el JSON con `--verboso`).

## Outbox por dispositivo y reinicio
`Outbox<T>` es genérico (`persistBatch`, `fetchPending`, `markAck`) y **cada dispositivo emisor tiene el suyo**, en su propio
directorio bajo `<salida>/outbox` (o `--outbox=<dir>`):
```
outbox/macro/MACRO-T-101/<loteId>.json       un outbox de lotes por Macrometer (80)
outbox/terminal/CUAD-03/<reporteId>.json     un outbox de reportes por terminal de campo (CUAD-0x)
```
Cada mensaje se guarda con escritura atómica antes de enviarse y se borra al confirmarse. Al arrancar, **cada dispositivo
retoma solo sus pendientes** (cada Macrometer sus lotes; cada FieldTerminal sus reportes). Los terminales se crean desde
la lista configurada (`--cuadrillas`), no descubriendo carpetas; una carpeta de `outbox/terminal/` que no esté en la lista se
ignora con una advertencia. Backoff exponencial
`--reintento-inicial-ms` ×2 hasta `--reintento-max-ms`. Al terminar se espera hasta `--espera-final` s las
confirmaciones; lo que no se confirme queda en su outbox (y en el registro como `SIN_CONFIRMAR`).

**Misma regla de respuesta para lotes y reportes:** 200 ⇒ resuelto; 4xx salvo 408 y 429 ⇒ rechazo permanente, sin
reintentos (se registra `RECHAZADO` y el mensaje sale del outbox); 408, 429, 5xx o error de red ⇒ reintento con backoff
hasta recibir confirmación. Hay pruebas para ambos.

## Registro de emitidos
`<salida>/registro-emitidos.csv`: `id,dispositivo,codigo,emitidoEn,confirmadoEn,intentos,resultado` (`ACEPTADO`,
`DUPLICADO`, `RECHAZADO` o `SIN_CONFIRMAR`). Incluye datagramas y reportes (en estos, `dispositivo` es el medidor o,
si no hay, el transformador, y `codigo` es el `tipoEventoCampo`). Sirve para conciliar pérdidas (filas sin
confirmar) y latencias (`confirmadoEn − emitidoEn`). El resumen final imprime p50/p95/máx.
