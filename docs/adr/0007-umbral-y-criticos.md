# 0007 Umbral del 10 % y definición de crítico

- Estado: Aceptado
- Fecha: 2026-11-24

## Contexto
R7 debe distinguir pérdidas técnicas de no técnicas y priorizar transformadores y circuitos.

## Decisión
%Pérdida > 10 → "ALTO RIESGO (Pérdidas no técnicas / Fraude severo)"; en otro caso "NORMAL (Pérdidas técnicas operativas)" (textos exactos). Transformador crítico: ALTO RIESGO en 2 o más meses consecutivos. Circuito crítico: contiene al menos un transformador crítico.

## Alternativas consideradas
- Umbral configurable por circuito: fuera de alcance.

## Consecuencias
- Umbral y textos viven en `comun` en un único lugar.
- Un mes aislado en ALTO RIESGO no vuelve crítico al transformador.
