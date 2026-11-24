# Arquitectura — visión general (esqueleto)

> Documento en construcción. Cada decisión está en un ADR; aquí solo se resume y se enlaza.

## Contexto
Telemetría AMI de 640 medidores inteligentes y 80 macromedidores (uno por transformador; 4 circuitos)
llega cada 30 s. El sistema calcula el estado de la red (R4) y el balance energético mensual con
pérdidas no técnicas (R7). Alcance: solo R4 y R7. Contrato de entrada: [contrato-datagrama.md](contrato-datagrama.md).

## Dos backends con el mismo comportamiento externo
| Backend | Rol | ADR |
|---|---|---|
| `monolito-base` | Línea base: un proceso, llamadas síncronas, sin colas ni Observer; consola por polling | [0009](adr/0009-monolito-sincrono-polling.md) |
| `arquitectura-distribuida` | Con patrones: cola/Kafka, Observer/SSE, nivelación de carga | [0011](adr/0011-kafka-arquitectura-distribuida.md), [0013](adr/0013-persistenceapi-limite-conocido.md) |

## Módulos
| Módulo | Responsabilidad | ADR |
|---|---|---|
| `comun` | Lógica de dominio pura compartida | [0003](adr/0003-modulo-comun.md), [0006](adr/0006-metodo-energia-mensual.md), [0007](adr/0007-umbral-y-criticos.md), [0008](adr/0008-codigos-evento-y-estados.md) |
| `simulador-ami` | Generador de carga (k de escala, outbox, escenarios) | [0012](adr/0012-dispositivos-sinteticos-y-precarga.md) |
| `monolito-base` | Backend síncrono | [0002](adr/0002-spring-boot-en-backends.md), [0010](adr/0010-persistencia-jdbc-copy-flyway.md) |
| `arquitectura-distribuida` | Backend distribuido | [0002](adr/0002-spring-boot-en-backends.md), [0010](adr/0010-persistencia-jdbc-copy-flyway.md) |

## Nodos (por detallar)
Emisores (simulador, terminales de campo) → backend (recepción, validación, estado, persistencia) →
PostgreSQL 16 → nodo de analítica (R7) → COD (interfaz de usuario, autenticación y permisos;
[0014](adr/0014-resultados-r7-hacia-cod.md)).

## Decisiones transversales
- Java 17 / Gradle multimódulo: [0001](adr/0001-java17-gradle-multimodulo.md)
- Dataset fuera del repositorio: [0004](adr/0004-dataset-fuera-del-repositorio.md)
- Tiempo en UTC, presentación en America/Bogota: [0005](adr/0005-tiempo-utc.md)

## Pendiente
Diagramas en `diagramas/`; vistas de despliegue y escenarios de calidad (QAW).
