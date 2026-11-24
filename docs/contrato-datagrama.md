# Contrato del datagrama AMI

Contrato lógico entre emisores (simulador, terminales de campo) y backends. **No depende del
transporte**: HTTP/JSON hoy; el mismo cuerpo puede viajar por Kafka o Ice. Versión: `v1`.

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
| `codigoEvento` | string | `NORMAL`, `VOLTAGE_SAG`, `OVERLOAD`, `LAST_GASP`, `TAMPER_ALARM` (extensible por configuración) |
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

## Lote de datagramas
```json
{
  "loteId": "9b2e5f10-1c7a-4a0e-b5a3-6d8c3f2e7a10",
  "emitidoEn": "2025-01-01T00:00:00.500Z",
  "datagramas": [ { "...": "datagrama" }, { "...": "datagrama" } ]
}
```
`datagramas` no vacío. El tamaño máximo lo fija el backend (por defecto 1000).

## Reporte de campo
Enviado por terminales de campo de las cuadrillas (tipos de `eventos_cuadrillas.csv`).
| Campo | Tipo | Descripción |
|---|---|---|
| `id` | UUID | Identificador del reporte (idempotencia) |
| `cuadrillaId` | string | Código de cuadrilla (en el CSV figura como `tecnico_id`) |
| `transformadorId` | string | `T-xxx` |
| `medidorId` | string \| null | Medidor involucrado, si aplica |
| `tipoEvento` | string | Tipo de evento reportado |
| `prioridad` | string | Prioridad |
| `estadoAtencion` | string | Estado de la atención |
| `fechaHora` | string ISO-8601 UTC | Instante del evento |
| `emitidoEn` | string ISO-8601 UTC | Instante de emisión |

```json
{
  "id": "0d4a7c52-5e1b-4f7e-8a21-9c3b6e5d1f08",
  "cuadrillaId": "CUAD-03",
  "transformadorId": "T-101",
  "medidorId": "SM-0002",
  "tipoEvento": "fusible primario fundido",
  "prioridad": "Alta",
  "estadoAtencion": "NORMALIZADO",
  "fechaHora": "2025-01-14T09:30:00Z",
  "emitidoEn": "2025-01-14T09:30:02Z"
}
```
`tipoEvento` es texto libre (los del CSV); `fechaHora` del CSV no trae zona y se interpreta como UTC.
El `id` UUID lo genera el emisor; `id_reporte` del CSV (p. ej. `REP-2025-0104`) no se transmite.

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
- **aceptado**: válido y registrado por primera vez.
- **duplicado**: `id` ya recibido; se ignora sin error (idempotencia, entrega at-least-once). El emisor
  debe tratarlo como confirmado.
- **rechazado**: inválido (campo faltante, dispositivo/transformador desconocido, formato) y no se
  reintenta. Un datagrama sin `id` legible se informa con `id: null`.

Errores del lote completo: `400` (JSON inválido o lote vacío/demasiado grande), `503` (no disponible;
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
- El estado de un dispositivo es el de su último datagrama (ADR 0008).
