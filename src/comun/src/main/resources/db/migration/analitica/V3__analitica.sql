-- ADR 0015 — Analítica (R7): año histórico y resultados del balance.
CREATE SCHEMA IF NOT EXISTS analitica;

-- Año piloto (756.864.000 filas). Sin clave primaria ni índices: se carga con COPY y se recorre
-- completo (ADR 0006, 0010). Particiones mensuales: el CSV viene ordenado por mes.
CREATE TABLE analitica.lectura_historica (
    dispositivo_id        text NOT NULL,
    transformador_id      text NOT NULL,
    ts                    timestamptz NOT NULL,
    voltaje_rms           real NOT NULL,
    potencia_w            integer NOT NULL,      -- kW × 1000, exacto (ADR 0006)
    energia_acumulada_kwh numeric(12,2) NOT NULL,
    codigo_evento         text NOT NULL
) PARTITION BY RANGE (ts);

-- Ambos límites se calculan en UTC: sumar interval '1 month' dependería de la zona de la sesión.
DO $$
DECLARE
    m int;
BEGIN
    FOR m IN 1..12 LOOP
        EXECUTE format(
            'CREATE TABLE analitica.lectura_historica_2025_%s PARTITION OF analitica.lectura_historica '
            'FOR VALUES FROM (%L) TO (%L)',
            lpad(m::text, 2, '0'),
            make_timestamptz(2025, m, 1, 0, 0, 0, 'UTC'),
            make_timestamptz(2025 + m / 12, m % 12 + 1, 1, 0, 0, 0, 'UTC'));
    END LOOP;
END $$;

-- Una fila por corrida del análisis: permite comparar monolito y distribuido (escenario QAW 5).
CREATE TABLE analitica.ejecucion (
    ejecucion_id    uuid PRIMARY KEY,
    implementacion  text NOT NULL CHECK (implementacion IN ('MONOLITO', 'DISTRIBUIDO')),
    trabajadores    integer NOT NULL,
    lecturas        bigint,
    inicio          timestamptz NOT NULL,
    fin             timestamptz
);

-- Resultado parcial por dispositivo y mes (lo que entrega cada worker en el Master-Worker).
CREATE TABLE analitica.energia_mensual (
    ejecucion_id    uuid NOT NULL REFERENCES analitica.ejecucion,
    dispositivo_id  text NOT NULL,
    mes             date NOT NULL,               -- primer día del mes
    suma_potencia_w bigint NOT NULL,
    lecturas        integer NOT NULL,
    energia_kwh     numeric(14,2) NOT NULL,
    PRIMARY KEY (ejecucion_id, dispositivo_id, mes)
);

CREATE TABLE analitica.balance_transformador (
    ejecucion_id            uuid NOT NULL REFERENCES analitica.ejecucion,
    transformador_id        text NOT NULL,
    circuito_id             text NOT NULL,
    mes                     date NOT NULL,
    energia_inyectada_kwh   numeric(14,2) NOT NULL,
    energia_registrada_kwh  numeric(14,2) NOT NULL,
    perdidas_kwh            numeric(14,2) NOT NULL,
    porcentaje_perdidas     numeric(6,2) NOT NULL,
    clasificacion           text NOT NULL,
    calidad                 text NOT NULL DEFAULT 'COMPLETO',  -- INCOMPLETO, SIN_DATOS_MACROMEDIDOR
    PRIMARY KEY (ejecucion_id, transformador_id, mes)
);

-- Suma campo a campo de sus transformadores (ADR 0006).
CREATE TABLE analitica.balance_circuito (
    ejecucion_id            uuid NOT NULL REFERENCES analitica.ejecucion,
    circuito_id             text NOT NULL,
    mes                     date NOT NULL,
    energia_inyectada_kwh   numeric(14,2) NOT NULL,
    energia_registrada_kwh  numeric(14,2) NOT NULL,
    perdidas_kwh            numeric(14,2) NOT NULL,
    porcentaje_perdidas     numeric(6,2) NOT NULL,
    PRIMARY KEY (ejecucion_id, circuito_id, mes)
);

CREATE TABLE analitica.critico (
    ejecucion_id      uuid NOT NULL REFERENCES analitica.ejecucion,
    tipo_elemento     text NOT NULL CHECK (tipo_elemento IN ('TRANSFORMADOR', 'CIRCUITO')),
    elemento_id       text NOT NULL,
    primer_mes        date NOT NULL,
    meses_alto_riesgo integer NOT NULL,
    PRIMARY KEY (ejecucion_id, tipo_elemento, elemento_id)
);
