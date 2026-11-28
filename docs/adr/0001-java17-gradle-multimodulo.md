# 0001 Java 17 y Gradle Groovy multimódulo

- Estado: Aceptado
- Fecha: 2026-11-24

## Contexto
El sistema usa ZeroC Ice, que limita la versión de Java soportada. Se necesitan varios módulos que comparten código (`comun`) con un build reproducible.

## Decisión
Java 17 como toolchain (no Java 21). Gradle con Groovy DSL y wrapper. `settings.gradle` en la raíz incluye `comun`, `simulador-ami`, `monolito-base` y `arquitectura-distribuida` y fija `projectDir` en `src/<módulo>`. Cada desarrollador configura la ruta de su JDK 17 en el `gradle.properties` del usuario, no en el del repositorio. CI con `actions/setup-java` 17.

## Actualización (2026-11-28)
Módulos actuales en `settings.gradle` (cada uno con `projectDir` en `src/<módulo>`): `comun`, `contratos-ice` (ADR 0017),
`simulador-ami`, `cliente-medicion`, `monolito-base` y `arquitectura-distribuida`, esta última con los subproyectos
`broker-config`, `ingestion`, `processing`, `cod` y `operative-storage`. La decisión no cambia.

## Alternativas consideradas
- Java 21: descartado por compatibilidad con ZeroC Ice.
- Maven: descartado; se prefiere Gradle por multimódulo y toolchains.
- Gradle Kotlin DSL: descartado; el equipo usa Groovy.

## Consecuencias
- Requiere JDK 17 instalado localmente.
- Sin hilos virtuales; la concurrencia usa `ScheduledExecutorService` o pools.
- Toda dependencia nueva requiere su propio ADR.
