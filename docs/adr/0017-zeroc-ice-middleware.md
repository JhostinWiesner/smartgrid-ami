# 0017 ZeroC Ice como middleware RPC en la arquitectura distribuida

- Estado: Aceptado
- Fecha: 2026-11-27

## Contexto
Los nodos distribuidos (`Ingestion`, `TelemetryProcessing`, `COD`, `OperativeStorage`, `Analytics`, `Worker`) necesitan comunicarse remotamente con contratos tipados, llamadas síncronas (confirmación de lotes, consultas) y callbacks asíncronos (Observer entre `StatePublisher` y `MonitoringObserver`).

## Decisión
- Se adopta **ZeroC Ice (`com.zeroc:ice:3.7.10`)** con compilación de contratos Slice (`.ice` en `src/contratos-ice/slice/`) mediante `slice2java` en el build de Gradle (`:contratos-ice`). Los contratos son **una sola fuente compartida**: de ellos generan código el simulador, el monolito y el distribuido. La variable `SLICE2JAVA` permite indicar la ruta del compilador.
- Se combina con **Apache Kafka (`3.7.1`)** y **Spring Kafka** como Message Broker desacoplado entre `Ingestion` y `TelemetryProcessing`.

## Alternativas consideradas
- Usar solo Kafka sin Ice: descartado porque el diagrama de despliegue exige interfaces RPC explícitas (`submitDatagramBatch`, `subscribe`/`notifyStateChange`, `PersistenceService`, `ReportsCoordinator`).
- Usar gRPC: descartado porque los requisitos y el toolchain Java 17 del proyecto están definidos específicamente para ZeroC Ice.

## Consecuencias
- Los contratos remotos quedan centralizados y versionados en `src/contratos-ice/slice/*.ice` (antes en `src/arquitectura-distribuida/slice/`; el módulo `common-ice` pasó a ser `contratos-ice`).
- El monolito también recibe por Ice (servant `TelemetryIngestor` síncrono, ADR 0009 y 0016), de modo que ambos backends se miden con el mismo transporte.
- `Ingestion` se ejecuta como proceso Java 17 puro con Ice (sin Spring Boot), mientras `Processing`, `COD` y `OperativeStorage` usan Spring Boot + Ice.
