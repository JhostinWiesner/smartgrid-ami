# Contrato del datagrama AMI

Contrato lógico entre emisores (simulador, terminales de campo) y backends. **No depende del
transporte**. Versión: `v1`. Transportes implementados: ZeroC Ice (`src/contratos-ice/slice/Telemetry.ice`, usado por el
distribuido, por el monolito y por el simulador con `--transporte=ice`) y HTTP/JSON (monolito, para pruebas y consola). Dentro del
distribuido, Ingestion reenvía los datagramas a Kafka. La correspondencia Ice está al final.

## Convenciones
- JSON UTF-8, nombres en camelCase.
- Todo instante es ISO-8601 en UTC con sufijo `Z` (ADR 0005), p. ej. `2025-01-01T00:00:00Z`.
- Nota R12: el requisito expresa el timestamp como `YYYY-MM-DD HH24:MI:SS` y el dataset lo trae así,
  sin zona; se **interpreta como UTC** y en este contrato se transmite en ISO-8601 UTC.
- `energiaAcumuladaKwh` es un decimal (el backend lo trata como `BigDecimal`); se envía como número JSON.

## Datagrama
| Campo | Tipo | Descripción |
|---|---|---|
| `id` | UUID (string) | Identificador único del datagrama; base de la idempotencia |
| `medidorId` | string | `SM-xxxx` o `MACRO-T-xxx` (el macromedidor usa su `macromedidor_id`) |
| `transformadorId` | string | `T-xxx` |
| `timestamp` | string ISO-8601 UTC | Instante de la medición |
| `voltajeRms` | number | Voltaje RMS (V) |
| `potenciaActivaKw` | number | Potencia activa (kW) |
| `energiaAcumuladaKwh` | number | Energía acumulada (kWh), creciente |
| `codigoEvento` | string | `NORMAL`, `VOLTAGE_SAG`, `OVERLOAD`, `LAST_GASP`, `TAMPER_ALARM`; extensible por configuración (ADR 0008). Un código no configurado **no** rechaza el datagrama |
| `emitidoEn` | string ISO-8601 UTC | Instante de emisión por el origen (para medir latencia) |

```json
{
  "id": "3f6c1b0e-8a5d-4c53-9d3e-2b7f0c1a9e41",
  "medidorId": "SM-0001",
  "transformadorId": "T-101",
  "timestamp": "2025-01-01T00:00:00Z",
  "voltajeRms": 119.8,
  "potenciaActivaKw": 0.42,
  "energiaAcumuladaKwh": 1523.417,
  "codigoEvento": "NORMAL",
  "emitidoEn": "2025-01-01T00:00:00.120Z"
}
```

## Dispositivos sintéticos (pruebas de carga, ADR 0012)
Para las pruebas de carga el simulador agrega medidores sintéticos (factor k) sobre transformadores existentes. Su
`medidorId` es `SYN-<transformadorId>-<nnnn>` (p. ej. `SYN-T-101-0007`): la ingesta los acepta si el transformador
existe y se pueden filtrar por el prefijo `SYN-`. No forman parte de la topología ni del balance.

## Lote de datagramas
```json
{
  "loteId": "9b2e5f10-1c7a-4a0e-b5a3-6d8c3f2e7a10",
  "emitidoEn": "2025-01-01T00:00:00.500Z",
  "datagramas": [ { "...": "datagrama" }, { "...": "datagrama" } ]
}
```
`datagramas` no vacío y **con un máximo de 1000 datagramas por lote (inclusive)**. Un lote mayor se rechaza completo con
`400`, que el emisor trata como rechazo permanente (sin reintentos) y perdería los datos: por eso los emisores no
deben superarlo. El simulador rechaza `--lote` mayor que 1000 y fragmenta los lotes de un transformador por encima de
ese tamaño (con k=100 un transformador emite 900 datagramas por intervalo: cabe en un lote).
El emisor arma un lote por transformador (el concentrador de cada transformador agrupa las lecturas de sus
medidores y de su macromedidor); si supera el tamaño máximo se fragmenta en varios lotes.

## Reporte de campo
Enviado por la terminal de campo de una cuadrilla. **No lleva texto libre ni prioridad** (R1): envía un
código de un catálogo cerrado y parametrizado (`eventos-campo.csv`, ADR 0008); el sistema asigna
categoría, prioridad y efecto sobre el estado. El `estado_atencion` del CSV de cuadrillas no se usa
(el ciclo de vida de alarmas está fuera del alcance: solo R4 y R7).

| Campo | Tipo | Descripción |
|---|---|---|
| `id` | UUID | Lo genera el emisor; base de la idempotencia |
| `cuadrillaId` | string | Código de cuadrilla (`CUAD-0x`; en el CSV figura como `tecnico_id`) |
| `transformadorId` | string | `T-xxx` |
| `medidorId` | string \| ausente | Medidor involucrado, si aplica |
| `tipoEventoCampo` | string | Código del catálogo (ver abajo) |
| `ocurridoEn` | string ISO-8601 UTC | Instante en que ocurrió el evento |
| `emitidoEn` | string ISO-8601 UTC | Instante de emisión |
| `referenciaExterna` | string \| ausente | Opcional: `id_reporte` del CSV cuando el simulador reproduce el dataset |
| `fechaOriginal` | string ISO-8601 UTC \| ausente | Opcional, solo trazabilidad: fecha histórica del CSV cuando el simulador reproduce el dataset (entonces `ocurridoEn` es el instante simulado de emisión). La ingesta la acepta y no la usa para calcular el estado |

`ocurridoEn` debe estar en la misma línea de tiempo que las lecturas: la ingesta descarta, para el estado vigente, lo
anterior al dato ya aplicado, así que un reporte con fecha posterior a las lecturas impediría que estas terminen el corte.

Catálogo inicial (configuración, no código): código → categoría, prioridad, estado resultante.

| Código | Categoría | Prioridad | Estado |
|---|---|---|---|
| `FUSIBLE_PRIMARIO_FUNDIDO` | técnico | Alta | CORTE |
| `SOBRECARGA_TERMICA_TRANSFORMADOR` | técnico | Media | ADVERTENCIA |
| `ACEITE_DIELECTRICO_DEGRADADO` | técnico | Media | ADVERTENCIA |
| `DERIVACION_CLANDESTINA_BYPASS` | fraude | Alta | SOSPECHA_FRAUDE |
| `DERIVACION_NO_AUTORIZADA_ACOMETIDA` | fraude | Alta | SOSPECHA_FRAUDE |
| `ACOMETIDA_INDUSTRIAL_INTERVENIDA` | fraude | Crítica | SOSPECHA_FRAUDE |
| `SELLO_ROTO_BORNERA_MANIPULADA` | fraude | Crítica | SOSPECHA_FRAUDE |
| `ADULTERACION_BORNERA_COMERCIAL` | fraude | Alta | SOSPECHA_FRAUDE |

```json
{
  "id": "0d4a7c52-5e1b-4f7e-8a21-9c3b6e5d1f08",
  "cuadrillaId": "CUAD-03",
  "transformadorId": "T-101",
  "medidorId": "SM-0002",
  "tipoEventoCampo": "FUSIBLE_PRIMARIO_FUNDIDO",
  "ocurridoEn": "2025-01-14T09:30:00Z",
  "emitidoEn": "2025-01-14T09:30:02Z",
  "referenciaExterna": "REP-2025-0104"
}
```
El `fecha_hora` del CSV no trae zona y se interpreta como UTC. Un `tipoEventoCampo` fuera del catálogo
se rechaza (a diferencia del código de evento de un datagrama, que nunca se rechaza).

## Endpoints
### `POST /api/v1/datagramas/lote`
Cuerpo: lote de datagramas. Cada datagrama se evalúa de forma independiente.

Respuesta `200 OK`:
```json
{
  "loteId": "9b2e5f10-1c7a-4a0e-b5a3-6d8c3f2e7a10",
  "aceptados": ["id1", "id2"],
  "duplicados": ["id3"],
  "rechazados": [ { "id": "id4", "motivo": "medidorId desconocido" } ]
}
```
- **aceptado**: válido y registrado por primera vez (incluye códigos de evento desconocidos: se
  persiste la lectura, se registra `CODIGO_DESCONOCIDO` con prioridad Media y no cambia el estado).
- **duplicado**: `id` ya recibido; se ignora sin error (idempotencia, entrega at-least-once). El emisor
  debe tratarlo como confirmado.
- **rechazado**: inválido (campo faltante, dispositivo/transformador inexistente, formato) y no se
  reintenta. Un datagrama sin `id` legible se informa con `id: null`.

Errores del lote completo: `400` (JSON inválido o lote vacío/demasiado grande), `415` (`Content-Type` distinto de
`application/json`: el emisor lo trata como **rechazo permanente**, sin reintentos, igual que un `400`), `503` (no disponible;
el emisor reintenta con backoff).

### `POST /api/v1/reportes-campo`
Cuerpo: un reporte de campo. Respuesta `200 OK`:
```json
{ "id": "0d4a7c52-5e1b-4f7e-8a21-9c3b6e5d1f08", "resultado": "ACEPTADO" }
```
`resultado` ∈ `ACEPTADO`, `DUPLICADO`, `RECHAZADO` (con `motivo` si es rechazado). Errores `400` y `503`
como arriba.

## Reglas
- Confirmación del emisor = estar en `aceptados` o `duplicados`; solo entonces sale de la outbox.
- El estado de un dispositivo **no** es simplemente el de su último datagrama: depende de la retención del código
  (`TRANSITORIO`, `HASTA_RESTABLECIMIENTO` o `PERSISTENTE`) y tiene una capa vigente y una persistente; el efectivo es el
  más severo de las dos (ADR 0008, «Retención del estado»).
- Desempate por instante: una lectura con el mismo instante que el estado vigente no lo termina; un reporte de campo con
  ese instante sí lo reemplaza (ADR 0008).
- Los dispositivos se validan contra la topología tal cual (sin normalizar ids); ver
  [calidad-datos.md](calidad-datos.md).

## Correspondencia con ZeroC Ice

`TelemetryIngestor.submitDatagramBatch(DatagramBatchDto)` y `submitFieldReport(FieldReportDto)` llevan los mismos campos
con nombres en inglés (`meterId`, `transformerId`, `voltageRms`, `activePowerKw`, `accumulatedEnergyKwh`, `eventCode`,
`emittedAt`; reporte: `crewId`, `fieldEventType`, `occurredAt`, `externalRef`, `originalDate`). Instantes como texto ISO-8601
UTC. Mismo límite de 1000 datagramas por lote.

| HTTP | Ice | Efecto en el emisor |
|---|---|---|
| 200 con resultados `ACEPTADO` / `DUPLICADO` / `RECHAZADO` | `BatchResponse` con `ACCEPTED` / `DUPLICATE` / `REJECTED` | Se resuelve el lote |
| 4xx (salvo 408 y 429) | `InvalidRequestException` | Rechazo permanente |
| 5xx, 408, 429 o error de red | `ServiceUnavailableException` o excepción local de Ice (conexión, timeout) | Reintento con backoff |

