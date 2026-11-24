-- ADR 0015 — Catálogo de la red, operadores y asignaciones.
-- Los datos los carga la aplicación al arrancar (CSV de data/ y config/operadores.csv), con upsert.
CREATE SCHEMA IF NOT EXISTS catalogo;

CREATE TABLE catalogo.circuito (
    circuito_id     text PRIMARY KEY,            -- MT-01
    nombre          text NOT NULL,
    subestacion_id  text NOT NULL,
    zona            text NOT NULL,               -- una zona por circuito en el piloto
    tension_kv      numeric(5,1) NOT NULL
);

CREATE TABLE catalogo.transformador (
    transformador_id text PRIMARY KEY,           -- T-101
    circuito_id      text NOT NULL REFERENCES catalogo.circuito,
    macromedidor_id  text NOT NULL UNIQUE,       -- MACRO-T-101
    capacidad_kva    numeric(7,1) NOT NULL,
    latitud          double precision NOT NULL,
    longitud         double precision NOT NULL,
    barrio           text
);

-- Solo dispositivos reales. Los sintéticos SYN-* no se registran (ADR 0012).
CREATE TABLE catalogo.dispositivo (
    dispositivo_id   text PRIMARY KEY,           -- SM-0001 o MACRO-T-101
    transformador_id text NOT NULL REFERENCES catalogo.transformador,
    tipo             text NOT NULL CHECK (tipo IN ('MEDIDOR', 'MACROMEDIDOR')),
    tipo_usuario     text,                       -- solo medidores
    latitud          double precision,
    longitud         double precision,
    estrato          smallint
);

CREATE TABLE catalogo.operador (
    operador_id      text PRIMARY KEY,           -- OP-01 … OP-30
    nombre           text NOT NULL
);

-- Zonas asignadas a cada ingeniero operador (vista por zona, escenario QAW 3).
CREATE TABLE catalogo.asignacion (
    operador_id      text NOT NULL REFERENCES catalogo.operador,
    circuito_id      text NOT NULL REFERENCES catalogo.circuito,
    PRIMARY KEY (operador_id, circuito_id)
);
CREATE INDEX asignacion_circuito_idx ON catalogo.asignacion (circuito_id);
