# 0011 Kafka en la arquitectura distribuida

- Estado: Aceptado
- Fecha: 2026-11-24 (aceptado el 2026-11-27, con la implementación)

## Contexto
La arquitectura distribuida debe absorber ráfagas y priorizar eventos críticos (Last Gasp). Las llamadas remotas
síncronas y el Observer van por ZeroC Ice (ADR 0017); hace falta además una cola durable entre Ingestion y
TelemetryProcessing (`BrokerQueue` en el diagrama).

## Decisión
- Kafka 3.7.1 en modo KRaft como implementación de `BrokerQueue`, con Spring Kafka en TelemetryProcessing.
- Tópicos: `telemetria` (8 particiones), `eventos-criticos` (4, separado para que los Last Gasp y las alarmas de manipulación
  no esperen detrás de las ráfagas; los códigos que van aquí los marca la columna `ruta_prioritaria` de `estados-evento.csv`,
  ADR 0008) y `reportes-campo` (4). Clave de partición: `transformer_id`.
- Productor idempotente (`acks=all`, `enable.idempotence=true`). El consumidor confirma el offset solo después de persistir
  (`AckMode.MANUAL_IMMEDIATE`): at-least-once + persistencia idempotente por `datagrama_id`.
- Las instancias de TelemetryProcessing comparten el grupo `telemetry-processing-group` (Competing Consumers).
- Despliegue en el laboratorio: **un solo broker, factor de replicación 1** (`docker/distribuido/docker-compose.yml`,
  `broker-config/kafka/topics.sh`). El objetivo de producción es 3 brokers con `replication.factor=3` y
  `min.insync.replicas=2`; no se despliega en las salas.
- No se implementan los tópicos `estado-red` y `reglas-clasificacion` propuestos inicialmente: el Observer va por Ice.

## Alternativas consideradas
- RabbitMQ: más simple y con prioridades, pero peor orden con varios consumidores y sin relectura.
- Solo ZeroC Ice sin cola: descartado; la ingesta quedaría acoplada al ritmo del procesamiento (QAW-1, QAW-6).

## Consecuencias
- Entrega at-least-once: la persistencia debe ser idempotente por el `id` del datagrama.
- Kafka persiste en disco: una caída de TelemetryProcessing no pierde lotes confirmados; se reprocesan desde el último offset.
- Con un solo broker, el broker es punto único de falla en el laboratorio: si cae, Ingestion no puede confirmar lotes y los
  emisores los retienen en su Outbox hasta que vuelva. E6 no incluye la caída del broker.
- El paralelismo de TelemetryProcessing tiene como techo el número de particiones (8 en `telemetria`).
- Para desplegar en varias máquinas, `KAFKA_ADVERTISED_LISTENERS` debe anunciar la IP del nodo del broker, no `localhost`.
