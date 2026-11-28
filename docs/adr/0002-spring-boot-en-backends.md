# 0002 Spring Boot en los backends; comun y simulador sin Spring

- Estado: Aceptado
- Fecha: 2026-11-24

## Contexto
Los backends necesitan servidor HTTP, inyección y acceso a datos. `comun` debe poder reutilizarse en ambos y probarse sin contenedor; el simulador es una herramienta de carga que no debe añadir sobrecarga de framework.

## Decisión
Spring Boot solo en `monolito-base` y `arquitectura-distribuida`. `comun` y `simulador-ami` son Java puro (el simulador con `java.net.http.HttpClient` y Jackson).

## Alternativas consideradas
- Spring también en comun/simulador: acopla el dominio al framework y distorsiona la medición de carga.

## Consecuencias
- El dominio se prueba con JUnit sin contexto Spring.
- Los backends construyen sus beans a partir de las clases de `comun`.

## Actualización (2026-11-28)
El simulador usa también ZeroC Ice como transporte (ADR 0017); sigue sin Spring. La decisión no cambia.
