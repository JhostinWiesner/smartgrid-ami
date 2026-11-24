# Smart Grid AMI — guía para agentes

## Propósito y alcance
Sistema que recibe telemetría AMI (medidores inteligentes y macromedidores), calcula el estado de la
red (R4) y el balance energético mensual con pérdidas no técnicas (R7). **Alcance: solo R4 y R7.**
Dos backends con el mismo comportamiento externo: `monolito-base` (línea base síncrona, sin colas ni
Observer) y `arquitectura-distribuida` (con patrones). Proyecto de Ingeniería de Software IV.

## Estructura
- `src/comun` — lógica de dominio pura (Java, sin Spring, sin red ni BD), compartida por ambos backends.
- `src/simulador-ami` — generador de carga (Java puro, `HttpClient`, Jackson, sin Spring).
- `src/monolito-base` — backend síncrono (línea base experimental).
- `src/arquitectura-distribuida` — backend con patrones.
- `data/` — CSV de topología, referencia y muestras. `model/` — modelos. `docker/` — infraestructura.
- `docs/` — `arquitectura.md`, `contrato-datagrama.md`, `adr/`, `diagramas/`, `anexo-iag/`.

## Requisitos y comandos
- **JDK 17 obligatorio** (toolchain; no Java 21, por compatibilidad con ZeroC Ice). Si Gradle no lo
  detecta, agregar `org.gradle.java.installations.paths=<ruta JDK 17>` en
  `%USERPROFILE%\.gradle\gradle.properties` (el del usuario, nunca el del repo).
- Build y pruebas: `./gradlew build` — Pruebas de un módulo: `./gradlew :comun:test`
- Ejecutar el simulador: `./gradlew :simulador-ami:run --args="..."`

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
- ADR (plantilla [0000](docs/adr/0000-plantilla.md)):
  [0001 Java 17/Gradle](docs/adr/0001-java17-gradle-multimodulo.md) ·
  [0002 Spring en backends](docs/adr/0002-spring-boot-en-backends.md) ·
  [0003 Módulo comun](docs/adr/0003-modulo-comun.md) ·
  [0004 Dataset fuera del repo](docs/adr/0004-dataset-fuera-del-repositorio.md) ·
  [0005 Tiempo UTC](docs/adr/0005-tiempo-utc.md) ·
  [0006 Energía mensual](docs/adr/0006-metodo-energia-mensual.md) ·
  [0007 Umbral 10 % y críticos](docs/adr/0007-umbral-y-criticos.md) ·
  [0008 Códigos y estados](docs/adr/0008-codigos-evento-y-estados.md) ·
  [0009 Monolito síncrono](docs/adr/0009-monolito-sincrono-polling.md) ·
  [0010 JDBC/COPY/Flyway](docs/adr/0010-persistencia-jdbc-copy-flyway.md) ·
  [0011 Kafka](docs/adr/0011-kafka-arquitectura-distribuida.md) ·
  [0012 Experimentos](docs/adr/0012-dispositivos-sinteticos-y-precarga.md) ·
  [0013 PersistenceAPI](docs/adr/0013-persistenceapi-limite-conocido.md) ·
  [0014 Resultados R7 a la COD](docs/adr/0014-resultados-r7-hacia-cod.md)

## Estado actual (actualizar en cada PR)
| Módulo | Estado | Responsable | Notas |
|---|---|---|---|
| comun | Esqueleto (Fase 0) | JhostinWiesner | Fase 1: modelo, estado, balance |
| simulador-ami | Esqueleto (Fase 0) | JhostinWiesner | Fase 2: generador de carga |
| monolito-base | Placeholder | Por asignar | Compila; sin implementar |
| arquitectura-distribuida | Placeholder | Por asignar | Compila; sin implementar |
| docs / ADR | ADR 0000–0014 y contrato (Fase 0) | JhostinWiesner | ADR 0011 en estado Propuesto |
