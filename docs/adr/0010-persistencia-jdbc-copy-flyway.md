# 0010 JDBC + COPY + Flyway + PostgreSQL 16 (sin JPA)

- Estado: Aceptado
- Fecha: 2026-11-24

## Contexto
Se persisten millones de filas de telemetría y el análisis anual debe recorrer el año completo.

## Decisión
Persistencia con JDBC (JdbcTemplate/JdbcClient) con inserciones por lotes, carga masiva con COPY (CopyManager de PgJDBC), migraciones con Flyway, PostgreSQL 16. El análisis anual lee con un cursor en streaming (fetchSize con autocommit en falso) para no cargar el año en memoria.

## Alternativas consideradas
- JPA/Hibernate: lento para millones de filas.

## Consecuencias
- Más SQL explícito, a cambio de control del rendimiento.
- PgJDBC y Flyway quedan aceptados como dependencias por este ADR.
