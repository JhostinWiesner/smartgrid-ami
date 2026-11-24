# 0009 Monolito síncrono sin colas, consola por polling

- Estado: Aceptado
- Fecha: 2026-11-24

## Contexto
El enunciado exige una línea base en un único proceso, sin colas ni distribución de carga.

## Decisión
Recepción → validación → persistencia → estado en llamadas síncronas en memoria. La consola consulta el estado cada 1–2 s (polling).

## Alternativas consideradas
- SSE u Observer en la consola: metería un patrón en la línea base.

## Consecuencias
La diferencia de latencia con el distribuido (SSE + Observer) se mide en el escenario QAW 3.
