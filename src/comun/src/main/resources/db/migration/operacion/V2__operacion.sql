-- ADR 0015 — Operación en tiempo real (R4): lecturas recibidas, eventos y estado de la red.
-- Sin claves foráneas hacia el catálogo: admite sintéticos SYN-* y evita el costo de verificar cada
-- inserción. La validación de dispositivos (RF1.2) la hace Topologia en memoria.
CREATE SCHEMA IF NOT EXISTS operacion;

CREATE TABLE operacion.lectura (
    datagrama_id          uuid PRIMARY KEY,      -- idempotencia: INSERT … ON CONFLICT DO NOTHING
    lote_id               uuid NOT NULL,
    dispositivo_id        text NOT NULL,
    transformador_id      text NOT NULL,
    ts                    timestamptz NOT NULL,  -- instante de la medición (UTC)
    voltaje_rms           numeric(6,1) NOT NULL,
    potencia_w            integer NOT NULL,      -- kW × 1000, exacto (ADR 0006)
    energia_acumulada_kwh numeric(14,3) NOT NULL,
    codigo_evento         text NOT NULL,
    emitido_en            timestamptz NOT NULL,  -- reloj del emisor
    recibido_en           timestamptz NOT NULL,  -- lo fija el backend al recibir el lote
    persistido_en         timestamptz NOT NULL DEFAULT clock_timestamp()  -- hora real de la fila, no de la transacción
);

-- Solo códigos distintos de NORMAL y reportes de campo (si no, tendría el volumen de lectura).
CREATE TABLE operacion.evento (
    evento_id          uuid PRIMARY KEY,         -- id del datagrama o del reporte de campo
    origen             text NOT NULL CHECK (origen IN ('DATAGRAMA', 'REPORTE_CAMPO')),
    dispositivo_id     text,
    transformador_id   text NOT NULL,
    codigo             text NOT NULL,            -- codigoEvento o tipoEventoCampo
    desconocido        boolean NOT NULL DEFAULT false,  -- código no configurado (ADR 0008)
    categoria          text,
    prioridad          text NOT NULL,
    estado_resultante  text NOT NULL,
    cuadrilla_id       text,
    referencia_externa text,
    ocurrido_en        timestamptz NOT NULL,
    registrado_en      timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX evento_transformador_idx ON operacion.evento (transformador_id, ocurrido_en);

-- Estado vigente; se escribe solo cuando cambia.
CREATE TABLE operacion.estado_actual (
    tipo_elemento   text NOT NULL CHECK (tipo_elemento IN ('DISPOSITIVO', 'TRANSFORMADOR', 'CIRCUITO')),
    elemento_id     text NOT NULL,
    estado          text NOT NULL,
    desde           timestamptz NOT NULL,
    actualizado_en  timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (tipo_elemento, elemento_id)
);

-- Historial de cambios: alimenta la consola y permite verificar la latencia del escenario QAW 3.
CREATE TABLE operacion.cambio_estado (
    cambio_id        bigserial PRIMARY KEY,
    tipo_elemento    text NOT NULL,
    elemento_id      text NOT NULL,
    estado_anterior  text,
    estado_nuevo     text NOT NULL,
    causa_id         uuid,                       -- datagrama o reporte que lo provocó
    ocurrido_en      timestamptz NOT NULL,
    registrado_en    timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX cambio_estado_elemento_idx ON operacion.cambio_estado (tipo_elemento, elemento_id, registrado_en);
