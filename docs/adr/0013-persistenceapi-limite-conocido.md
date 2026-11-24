# 0013 Trade-off aceptado: PersistenceAPI como límite conocido

- Estado: Aceptado
- Fecha: 2026-11-24

## Contexto
En la arquitectura distribuida la escritura pasa por un único componente de persistencia.

## Decisión
PersistenceAPI es una sola instancia sin estado. La cola nivela las ráfagas (queue-based load leveling), así que solo debe sostener la tasa promedio, pero fija el techo de throughput: sumar procesadores no lo sube. Se mide dónde satura y se reporta.

## Alternativas consideradas
- Escalar PersistenceAPI horizontalmente: fuera del alcance del proyecto.

## Consecuencias
El techo de throughput es un resultado conocido y documentado del experimento.
