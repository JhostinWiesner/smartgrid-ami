# Arquitectura Distribuida — Smart Grid AMI

## Requisitos

- JDK 17 (toolchain en Gradle)
- ZeroC Ice (`slice2java` 3.7.10 instalado en `/usr/local/bin/slice2java` o en `PATH`)
- Docker (para Kafka KRaft, PostgreSQL 16.6 y pruebas con Testcontainers)

## Compilar y ejecutar pruebas

Desde la raíz del repositorio:

```bash
./gradlew :contratos-ice:build \
          :arquitectura-distribuida:broker-config:build \
          :arquitectura-distribuida:ingestion:test \
          :arquitectura-distribuida:processing:test \
          :arquitectura-distribuida:cod:test \
          :arquitectura-distribuida:operative-storage:test
```

## Varias máquinas (salas)

Con varias máquinas todo endpoint y proxy se configura por variable de entorno (`SMARTGRID_KAFKA_BOOTSTRAP`,
`KAFKA_ADVERTISED_HOST`, `SMARTGRID_DB_URL`, `SMARTGRID_INGESTION_ENDPOINTS`, `SMARTGRID_PROCESSING_ICE_ENDPOINTS`,
`SMARTGRID_OPERATIVE_STORAGE_PROXY`, `SMARTGRID_STATE_PUBLISHER_PROXIES`, `SMARTGRID_COD_ICE_PUBLISHED_ENDPOINTS`, ...). Los
scripts de `scripts/sala/` las arman desde un `sala.env`; ver [docs/despliegue-sala.md](../../docs/despliegue-sala.md).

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

## Métricas

COD: `GET /actuator/metrics/cod.sse.clientes` (administrador). Processing e Ingestion escriben un resumen de sus contadores en el
log cada `SMARTGRID_METRICAS_LOG_SEG` segundos (30 por defecto) y al apagar. Ver [ADR 0018](../../docs/adr/0018-metricas-distribuido.md).
