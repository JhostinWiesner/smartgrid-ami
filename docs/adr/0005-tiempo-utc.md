# 0005 Tiempo en UTC, presentación en America/Bogota

- Estado: Aceptado
- Fecha: 2026-11-24

## Contexto
El dataset trae timestamps `YYYY-MM-DD HH24:MI:SS` sin zona.

## Decisión
Se guarda y transmite en UTC (`Instant`, ISO-8601 con `Z`). Los timestamps sin zona del dataset se interpretan como UTC. La presentación (consola, reportes) convierte a America/Bogota.

## Alternativas consideradas
- Guardar hora local: ambigüedad y errores en los límites de mes.

## Consecuencias
- Los límites de mes del cálculo (ADR 0006) son meses UTC.
- La capa de presentación debe convertir explícitamente.
