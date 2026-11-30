# Smart Grid AMI — guía para agentes

## Propósito y alcance
Sistema que recibe telemetría AMI (medidores inteligentes y macromedidores), calcula el estado de la
red (R4) y el balance energético mensual con pérdidas no técnicas (R7). **Alcance: solo R4 y R7.**
Dos backends con el mismo comportamiento externo: `monolito-base` (línea base síncrona, sin colas ni
Observer) y `arquitectura-distribuida` (con patrones). Proyecto de Ingeniería de Software IV.

## Estructura
- `src/comun` — lógica de dominio pura (Java, sin Spring, sin red ni BD), compartida por ambos backends.
- `src/simulador-ami` — generador de carga (Java puro, `HttpClient`, Jackson y ZeroC Ice, sin Spring).
- `src/contratos-ice` — contratos Slice compartidos (ADR 0017). `src/cliente-medicion` — cliente de consola para medir E3.
- `src/monolito-base` — backend síncrono (línea base experimental).
- `src/arquitectura-distribuida` — backend con patrones.
- `data/` — CSV de topología, referencia y muestras. `model/` — modelos. `docker/` — infraestructura.
- `scripts/` — `sala/` (despliegue), `metricas/` y `pruebas/` (P1–P7).
- `docs/` — `arquitectura.md`, `contrato-datagrama.md`, `adr/`, `diagramas/`, `anexo-iag/`.

## Requisitos y comandos
- **JDK 17 obligatorio** (toolchain; no Java 21, por compatibilidad con ZeroC Ice). Si Gradle no lo
  detecta, agregar `org.gradle.java.installations.paths=<ruta JDK 17>` en
  `%USERPROFILE%\.gradle\gradle.properties` (el del usuario, nunca el del repo).
- Build y pruebas: `./gradlew build` — Pruebas de un módulo: `./gradlew :comun:test`
- Ejecutar el simulador: `./gradlew :simulador-ami:run --args="--help"` (ver [docs/simulador.md](docs/simulador.md))

## Reglas para agentes
1. **NUNCA leer `telemetria_ami_piloto.csv` (47 GB).** No está en el repo; está denegado en
   `.claude/settings.json`. Usar `data/muestras/`.
2. **La lógica de dominio va en `comun`.** Los backends solo orquestan (E/S, transporte, persistencia).
3. `comun` y `simulador-ami` no usan Spring. Spring Boot solo en los backends (ADR 0002).
4. Energía en `BigDecimal` (kWh). Tiempo en UTC (`Instant`); presentación en America/Bogota (ADR 0005).
5. Reglas de dominio decididas (ADR 0006–0008): no cambiarlas; si hay un problema, avisar al usuario.
6. Tabla código de evento → estado y severidad: en archivo de configuración, no en condicionales.
7. Toda dependencia nueva requiere un ADR.
8. Si una decisión no está en los ADR ni en este archivo, preguntar antes de decidir.
9. Desarrollo guiado por pruebas; si una fila de referencia no coincide, reportar, no ajustar la regla.
10. Commits pequeños en español (`feat:`, `test:`, `docs:`, `chore:`). No hacer push sin pedirlo.
11. Al cerrar una fase: actualizar "Estado actual" y `docs/anexo-iag/registro-prompts.md`.

## Documentación
- Contrato: [docs/contrato-datagrama.md](docs/contrato-datagrama.md) · Arquitectura: [docs/arquitectura.md](docs/arquitectura.md)
- Simulador: [docs/simulador.md](docs/simulador.md) · Monolito: [docs/monolito.md](docs/monolito.md) ·
  Distribuido: [src/arquitectura-distribuida/README.md](src/arquitectura-distribuida/README.md) · Cliente E3: [docs/cliente-medicion.md](docs/cliente-medicion.md)
- Salas: [despliegue](docs/despliegue-sala.md) · [plan experimental](docs/plan-experimental.md) · [pruebas](docs/pruebas-sala.md) ·
  [guía del distribuido](docs/guia-distribuido.md) · resultados en `resultados/104m/`
- Decisiones: [índice de ADR](docs/adr/README.md) (única fuente del listado) · [Calidad de datos](docs/calidad-datos.md)

## Estado actual (actualizar en cada PR)
| Módulo | Estado | Responsable | Notas |
|---|---|---|---|
| comun | Fases 1 y 3 (75 pruebas en verde) | JhostinWiesner | Energía por integral (ADR 0006); retención (ADR 0008); vatios exactos, coordenadas, usuarios, migraciones V1 a V7 y cargador de cuadrillas que corrige el medidor inconsistente |
| simulador-ami | Fase 2 completa, en `main` (61 pruebas en verde) | JhostinWiesner | FieldTerminal por cuadrilla (con MaintenanceApp y Outbox propios), cortes por macromedidor y por terminal; ver docs/simulador.md |
| monolito-base | Fase 3 cerrada, en `main` (129 pruebas en verde con Docker): recepción por HTTP y por ZeroC Ice (servant síncrono, `contratos-ice`), reportes, consola, precarga, análisis, Docker, métricas y extremo a extremo | JhostinWiesner | Ver docs/monolito.md; pruebas con Testcontainers (necesita Docker) |
| contratos-ice | Contratos Slice compartidos (Telemetry, StateObserver, Persistence; Analytics en esbozo) | Compartido | ZeroC Ice 3.7.10 (ADR 0017); necesita `slice2java` |
| cliente-medicion | Cliente de E3 (8 pruebas en verde) | JhostinWiesner | Ver docs/cliente-medicion.md |
| arquitectura-distribuida | Ingestion, Kafka, TelemetryProcessing, OperativeStorage y COD implementados; R7 (Analytics, Worker, DataWarehouse y ETL, ADR 0019) implementado y probado con la muestra: analytics 14 pruebas, worker 5, COD 23; medido en la sala 104M (P1 a P5 y P7, ver `resultados/104m/`); OperativeStorage configura su thread pool de Ice | Alejandro Murillo | ZeroC Ice + Kafka (ADR 0011, 0017); ver src/arquitectura-distribuida/README.md |
| scripts / pruebas | scripts/sala (despliegue), scripts/metricas, scripts/pruebas (P1–P7) y cliente-medicion (E3) | JhostinWiesner | Ver docs/despliegue-sala.md, plan-experimental.md y pruebas-sala.md; P1 a P5 y P7 corridas en la sala 104M con ambas implementaciones (resultados en `resultados/104m/`); P6 no se ejecutó (se reporta por conteo) |
| docs / ADR | ADR 0000–0019 y contrato | JhostinWiesner | ADR 0011 aceptado (un broker en el laboratorio); contrato con la correspondencia Ice; ADR 0008 con el desempate por instante |
