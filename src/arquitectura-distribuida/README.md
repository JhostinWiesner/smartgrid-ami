# Arquitectura Distribuida — Smart Grid AMI

## Requisitos

- JDK 17 (toolchain en Gradle)
- ZeroC Ice (`slice2java` 3.7.10 instalado en `/usr/local/bin/slice2java` o en `PATH`)
- Docker (para Kafka KRaft, PostgreSQL 16.6 y pruebas con Testcontainers)

## Compilar y ejecutar pruebas

Desde la raíz del repositorio:

```bash
./gradlew :arquitectura-distribuida:common-ice:build \
          :arquitectura-distribuida:broker-config:build \
          :arquitectura-distribuida:ingestion:test \
          :arquitectura-distribuida:processing:test \
          :arquitectura-distribuida:cod:test \
          :arquitectura-distribuida:operative-storage:test
```

## Ejecución local paso a paso

1. **Levantar Kafka y PostgreSQL:**

   ```bash
   docker compose -f docker/distribuido/docker-compose.yml up -d
   ```

2. **(Opcional) Arrancar OperativeStorage (si `processing` usará `persistence-mode=ice`):**

   ```bash
   ./gradlew :arquitectura-distribuida:operative-storage:bootRun
   ```

3. **Arrancar TelemetryProcessing:**

   ```bash
   ./gradlew :arquitectura-distribuida:processing:bootRun
   ```
   Para usar `OperativeStorage` vía Ice en lugar de JDBC directo:
   ```bash
   SMARTGRID_PERSISTENCE_MODE=ice ./gradlew :arquitectura-distribuida:processing:bootRun
   ```

4. **Arrancar Ingestion:**

   ```bash
   ./gradlew :arquitectura-distribuida:ingestion:run
   ```

5. **Arrancar COD:**

   ```bash
   ./gradlew :arquitectura-distribuida:cod:bootRun
   ```
   Consola disponible en `http://localhost:8081/consola` (usuarios de desarrollo en `comun/.../usuarios.csv`, ej. `op01` / `op01-dev`, `admin` / `admin-dev`).
