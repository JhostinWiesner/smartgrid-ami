# Smart Grid AMI — monolith vs. distributed architecture, measured

Real-time telemetry for a smart-meter (AMI) pilot of 720 devices in Cali, Colombia: the system tracks the state of the grid for
30 control-room operators (R4) and computes monthly energy balances and non-technical losses (theft) over a full year of data (R7).

It is built **twice on purpose**: a synchronous monolith as the experimental baseline, and a distributed architecture with
Broker, asynchronous queuing, reliable messaging, Observer, MVC and Master-Worker. Both were load-tested on the same
10-machine lab with the same simulator, so the difference in the numbers comes from the architecture.

Team project for Software Engineering IV at Universidad Icesi (2026), by Isabella Candado, Alejandro Murillo and Jhostin Wiesner.
The documentation is in Spanish ([README en español](README.es.md)).

## Architecture

```mermaid
flowchart LR
  SIM["AMI simulator<br/>meters, transformer meters,<br/>field terminals + outbox"] -->|ZeroC Ice| ING["Ingestion<br/>proxy + idempotent receiver"]
  ING -->|publish| K[("Kafka<br/>partitioned by transformer")]
  K -->|consume| P["TelemetryProcessing ×2<br/>pipes and filters"]
  P -->|Ice| OS["OperativeStorage<br/>facade + repository"] --> DB[("PostgreSQL")]
  P -->|Ice, Observer| COD["Control room (COD)<br/>MVC + SSE map"] -->|SSE| OPS["30 operators<br/>by zone"]
  COD -->|start analysis| AN["Analytics<br/>master"]
  AN <-->|tasks / partial results| W["Workers ×N"] --> DW[("Data warehouse<br/>756M readings")]
```

- **Reliable messaging:** each device keeps an outbox and retries with the same batch id; ingestion and the database deduplicate,
  so delivery is at-least-once on the wire and effectively-once in storage.
- **Competing consumers:** Kafka partitions by transformer, which keeps per-transformer order while two processing instances
  share the load and take over each other's partitions on failure.
- **Push, not poll:** state changes reach only the operators of the affected zone through a remote Observer and Server-Sent Events.
- **Master-Worker:** the yearly analysis is split into 12 monthly tasks that workers pull when idle.

Shared domain logic (energy, balance, loss classification) lives in one module, `comun`, used by both implementations.
19 architecture decision records are in [`docs/adr`](docs/adr/README.md).

## Results

Measured on identical machines (Intel Core i9-14900K, 31 GiB, 1 Gb/s LAN), 2 repetitions per configuration
([raw data and per-run metrics](resultados/README.md)).

| Measure | Monolith | Distributed |
| --- | --- | --- |
| Max throughput (240,000 datagrams/s offered) | 167,628 readings/s | 153,134 readings/s |
| p95 processing latency at 144,000/s | 426 ms | 474 ms |
| Throughput gain from 1 to 2 processing instances | n/a (single process) | +53 % |
| Data lost or duplicated, all tests | 0 | 0 |
| A processing node is killed at 72,000/s | stops receiving for 33 s | keeps receiving; back to full capacity in ~48 s |
| Alert latency to operators under load (p95) | 1,241 ms | 494 ms |
| Yearly analysis of 756.9M readings | 437 s | 372 s (1 worker) · 233 s (4 workers) |

![Throughput per load step](resultados/104m/graficas/p1-throughput.png)
![Killing a processing node](resultados/104m/graficas/p4-falla.png)

**What the first measurement taught us.** The first distributed run capped at ~55,000 readings/s no matter the load, and adding a
processing instance gained 0.4 %. CPU was idle everywhere and the backlog sat in Kafka; a run with direct JDBC writes reached
144,000/s, which pointed at the hop to the storage service. Its ZeroC Ice adapter never configured a thread pool, so Ice
served every call from both processing instances on a single thread. Configuring the pool (8–32 threads) nearly tripled throughput.
Both measurements are kept in [`resultados/104m`](resultados/README.md).

## Repository

| Path | Contents |
| --- | --- |
| `src/comun` | Domain logic shared by both implementations (plain Java) |
| `src/simulador-ami` | Open-loop load generator: meters, transformer meters, field terminals, outage and fraud scenarios |
| `src/contratos-ice` | Slice contracts shared by the simulator and both backends |
| `src/monolito-base` | Baseline: one Spring Boot process, synchronous Ice servant, polling console |
| `src/arquitectura-distribuida` | Ingestion, processing, storage, control room, analytics and worker services |
| `src/cliente-medicion` | Simulated operators that measure alert latency |
| `scripts/` | Multi-machine deployment, test orchestration (P1–P7), metrics and charts |
| `docs/` | Architecture, ADRs, data contract, experimental plan, UML diagrams |

## Running it

Requirements: JDK 17, Docker, and `slice2java` 3.7.10 (or `scripts/sala/slice2java-docker.sh`, which runs it in a container).

```bash
./gradlew build
docker compose -f docker/monolito/docker-compose.yml up -d --build    # monolith on :8080
./gradlew :simulador-ami:run --args="--help"
```

The distributed services run step by step as described in
[`src/arquitectura-distribuida/README.md`](src/arquitectura-distribuida/README.md). The one-year dataset (47 GB) is not in
the repository; `data/` holds the topology, reference results and samples.

## Tech

Java 17 · Gradle · Spring Boot · ZeroC Ice · Apache Kafka · PostgreSQL 16 · Docker · Testcontainers · Python (metrics)
