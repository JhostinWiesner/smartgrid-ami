# 0011 Kafka en la arquitectura distribuida

- Estado: Propuesto
- Fecha: 2026-11-24

## Contexto
La arquitectura distribuida debe absorber ráfagas y priorizar eventos críticos (Last Gasp).

## Decisión
Kafka en modo KRaft con 3 brokers, replication.factor=3, acks=all, min.insync.replicas=2, productor idempotente. Tópicos: `telemetria`, `eventos-criticos` (separado para que los Last Gasp no esperen detrás de las ráfagas), `reportes-campo`, `estado-red` (compactado) y `reglas-clasificacion` (compactado). Clave de partición: `transformer_id`. Commit del offset después de persistir (at-least-once + receptor idempotente). Pendiente: decidir frente a ZeroC Ice.

## Alternativas consideradas
- RabbitMQ: más simple y con prioridades, pero peor orden con varios consumidores y sin relectura.

## Consecuencias
- Entrega at-least-once: la persistencia debe ser idempotente por el `id` del datagrama.
- Operar 3 brokers añade complejidad de despliegue.
