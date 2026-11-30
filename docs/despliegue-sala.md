# Despliegue en las salas

Cómo correr el monolito y la arquitectura distribuida en varias máquinas (Ubuntu 24.04, Java 17, Gradle, Docker) para las
mediciones de [arquitectura.md](arquitectura.md) §2 y §7. El repositorio se clona en cada máquina y **todas usan el mismo
`scripts/sala/sala.env`**. Los scripts están en `scripts/sala/` (bash).

## Requisitos por máquina
- JDK 17 (no 21: compatibilidad con ZeroC Ice), Git, Gradle wrapper del repositorio (`./gradlew`).
- **`slice2java` 3.7.10** (compilador de Slice de ZeroC): el build de `:contratos-ice` lo llama. En Ubuntu 24.04:
  `wget https://download.zeroc.com/ice/3.7/ubuntu24.04/ice-repo-3.7_1.0.0_all.deb && sudo dpkg -i ice-repo-3.7_1.0.0_all.deb &&
  sudo apt update && sudo apt install zeroc-ice-compilers`. Si queda en otra ruta: `export SLICE2JAVA=/ruta/slice2java`.
  **Sin sudo** (sala 104M): no hace falta instalarlo. Si `slice2java` no está en el PATH, los scripts de `scripts/sala/` usan
  `scripts/sala/slice2java-docker.sh`, que corre el compilador en un contenedor (imagen `docker/slice2java`, se construye la
  primera vez y necesita internet). Para compilar a mano: `SLICE2JAVA=$PWD/scripts/sala/slice2java-docker.sh ./gradlew build`.
- Docker (broker/base y monolito) y `chrony` (reloj; ver más abajo). Si la sala no tiene internet, descargue antes las
  dependencias de Gradle y las imágenes (`apache/kafka:3.7.1`, `postgres:16.6`, `eclipse-temurin:17.0.13_11-jre`) y use
  `GRADLE_ARGS="--offline"` en `sala.env`.
- Los **logs y las salidas** se escriben en un disco local (`DIR_LOGS`, `DIR_SALIDAS`), nunca en la carpeta compartida del
  dataset: los scripts se niegan a arrancar si esos directorios están debajo de `CARPETA_DATASET`.

## Qué corre en cada máquina

| Máquina | Rol | Script | Qué arranca | Puertos |
|---|---|---|---|---|
| `IP_BROKER` | Broker y base | `broker-y-base.sh` | Kafka 3.7.1 (KRaft, un broker, replicación 1) y PostgreSQL 16.6 del distribuido (Docker) | 9092 (Kafka), 5434 (PostgreSQL) |
| `INGESTION` (2 o más) | Ingestion | `ingestion.sh` | `TelemetryIngestor` Ice → validación → Kafka | 10000 (Ice) |
| `PROCESSING` (2 o más) | TelemetryProcessing | `processing.sh` | Consume Kafka (grupo compartido), persiste, `StatePublisher` Ice | 10001 (Ice) |
| `IP_OPERATIVE_STORAGE` | OperativeStorage | `operative-storage.sh` | `PersistenceService` Ice (solo con `PROCESSING_PERSISTENCE_MODE=ice`) | 10003 (Ice) |
| `IP_COD` | COD | `cod.sh` | Consola (SSE), `MonitoringObserver` Ice, usuarios y R7 (`/consola/r7`); se suscribe a **todas** las instancias de Processing | 8081 (HTTP), 10002 (Ice) |
| `IP_BD_DW` | DataWarehouse | `datawarehouse.sh` | PostgreSQL 16.6 propio del análisis anual (Docker, perfil `dw`) | 5435 |
| `IP_ANALYTICS` | Analytics | `analytics.sh` | `ReportsCoordinator` y `ReportsService` Ice (R7) | 10004 (Ice) |
| `WORKERS` (1 o más) | Worker | `worker.sh` | `AnalyticsWorker`: pide tareas y lee del DataWarehouse | — |
| `IP_MONOLITO` | Monolito | `monolito.sh` | Aplicación y su PostgreSQL (Docker Compose) | 10000 (Ice), 8080 (HTTP), 5433 (PostgreSQL) |
| `IP_SIMULADOR` | Simulador | `simulador.sh` | Genera la carga contra el monolito o el distribuido | — |

El **monolito** y el **distribuido** no corren a la vez en la misma medición: se mide uno y luego el otro, con el mismo
simulador y la misma semilla. Cada instancia de Ingestion y de Processing tiene su propio endpoint (`ip:puerto` en
`sala.env`); si dos comparten máquina, se les da puertos distintos y se arrancan con `--instancia N`.

## `sala.env`
En la sala 104M copie `scripts/sala/sala.env.104m` (ver "Equipos de la sala 104M"). En otra sala, copie
`scripts/sala/sala.env.ejemplo` a `scripts/sala/sala.env` (no se versiona) y complete las IP de cada máquina, las
listas `INGESTION` y `PROCESSING` y la configuración que se anota con cada corrida: `ICE_POOL_SIZE` / `ICE_POOL_SIZE_MAX`
(`Ice.ThreadPool.Server.Size/SizeMax` de Ingestion, OperativeStorage y el monolito), `PROCESSING_CONCURRENCY`, `PROCESSING_PERSISTENCE_MODE`
y `DB_POOL`. Todo endpoint y proxy llega a las aplicaciones por variable de entorno, que los scripts arman desde este
archivo; nada queda fijo en `localhost`:

| Variable | Quién la lee | Qué es |
|---|---|---|
| `SMARTGRID_KAFKA_BOOTSTRAP` | Ingestion, Processing | `ip:9092` del broker |
| `KAFKA_ADVERTISED_HOST` | docker compose del broker | IP que anuncia Kafka a los demás nodos (`KAFKA_ADVERTISED_LISTENERS`) |
| `SMARTGRID_DB_URL` (`_USER`, `_PASSWORD`, `_POOL`) | Processing, OperativeStorage, COD, monolito | URL JDBC de la base |
| `SMARTGRID_INGESTION_ENDPOINTS` | Ingestion | `tcp -h 0.0.0.0 -p <puerto>` |
| `SMARTGRID_PROCESSING_ICE_ENDPOINTS` | Processing | endpoint Ice propio de cada instancia |
| `SMARTGRID_OPERATIVE_STORAGE_PROXY`, `SMARTGRID_PERSISTENCE_MODE` | Processing | proxy del `PersistenceService` y modo `jdbc`/`ice` |
| `SMARTGRID_OPERATIVE_STORAGE_ICE_ENDPOINTS` | OperativeStorage | endpoint Ice |
| `SMARTGRID_DW_URL` (`_USER`, `_PASSWORD`) | Analytics, Worker | URL JDBC del DataWarehouse |
| `SMARTGRID_ANALYTICS_ICE_ENDPOINTS`, `SMARTGRID_ANALYTICS_TASK_TIMEOUT_MS` | Analytics | endpoint Ice y plazo de una tarea |
| `SMARTGRID_ANALYTICS_PROXY`, `SMARTGRID_WORKER_ID` | Worker | proxy del `ReportsCoordinator` e id del worker |
| `SMARTGRID_REPORTS_SERVICE_PROXY` | COD | proxy del `ReportsService` (R7) |
| `SMARTGRID_STATE_PUBLISHER_PROXIES` | COD | lista (separada por comas) de `StatePublisher` de cada Processing |
| `SMARTGRID_COD_ICE_ENDPOINTS`, `SMARTGRID_COD_ICE_PUBLISHED_ENDPOINTS` | COD | endpoint Ice del observer y el que anuncia (con la IP del COD) |
| `SMARTGRID_ICE_ENDPOINTS`, `SMARTGRID_ICE_POOL_SIZE`, `_SIZE_MAX` | monolito | endpoint Ice y thread pool |
| `SMARTGRID_ICE_POOL_SIZE`, `_SIZE_MAX` | Ingestion, OperativeStorage | thread pool (`Ice.ThreadPool.Server`); sin él Ice usa un solo hilo y serializa las llamadas (en OperativeStorage, las de todo Processing) |

## Chequeo previo
Cada script de rol lo corre antes de arrancar (`scripts/sala/chequeo-previo.sh` lo hace solo). Aborta si:
1. **Java** no es 17.
2. **El reloj** no está sincronizado o se desvía más de `LIMITE_DESFASE_MS` (10 ms) respecto del NTP (`chronyc tracking`, o
   `timedatectl timesync-status`). Las latencias cruzan máquinas (el simulador marca `emitidoEn` y la base marca
   `persistido_en`), así que el desfase se suma al resultado. Instale `chrony` y espere a que sincronice
   (`chronyc tracking`). Con todas las IP locales (prueba en una sola máquina) no se exige.
3. **El disco** de `DIR_LOGS`, `DIR_SALIDAS` o el repositorio tiene menos de `MIN_DISCO_GB` libres.
4. **Un puerto** que el rol va a abrir ya está en uso.

Además cada rol **valida que sus dependencias respondan** (Kafka, PostgreSQL, OperativeStorage) antes de arrancar y espera a
que su propio puerto responda después. Con contenedores se espera el health de Docker o de la aplicación (`/actuator/health`
del monolito), porque `docker-proxy` acepta conexiones en el puerto publicado antes de que la aplicación esté lista.

## Orden de arranque
1. **Todas las máquinas:** `git clone`, `cp scripts/sala/sala.env.ejemplo scripts/sala/sala.env` y ajustar,
   `scripts/sala/pruebas/probar-lib.sh` (prueba de los scripts) y `scripts/sala/chequeo-previo.sh`.
2. **Distribuido:**
   1. `broker-y-base.sh` (broker y base).
   2. `operative-storage.sh` (solo con modo `ice`).
   3. `processing.sh` en cada máquina de `PROCESSING`.
   4. `ingestion.sh` en cada máquina de `INGESTION`.
   5. `cod.sh`.
   6. `simulador.sh --objetivo=distribuido ...` en la máquina del simulador.
   7. **R7 (análisis anual):** `datawarehouse.sh`, `precarga-distribuido.sh RUTA_CSV` (una sola vez; su tiempo se reporta aparte),
      `analytics.sh` y `worker.sh` en cada máquina de `WORKERS`; el COD debe arrancar con `IP_ANALYTICS` definida. Después,
      como `analista`, lanzar el análisis desde `/consola/r7` o con `POST /api/v1/analisis`.
3. **Monolito:** `monolito.sh` y `simulador.sh --objetivo=monolito ...`.

El COD puede arrancar antes que Processing: reintenta la suscripción cada 5 s (`SMARTGRID_SUBSCRIBE_RETRY_MS`) y vuelve a pedir el
estado completo cada vez, así que una instancia que se cae y vuelve se registra sola.

## Cómo verificar cada nodo
| Nodo | Verificación |
|---|---|
| Broker | `docker compose -f docker/distribuido/docker-compose.yml exec kafka sh -c "/opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list"` muestra `telemetria`, `eventos-criticos` y `reportes-campo`; `nc -vz IP_BROKER 9092` desde otra máquina |
| PostgreSQL | `docker compose ... exec db pg_isready -U smartgrid`; desde otra máquina `nc -vz IP_BD 5434` |
| Ingestion | `nc -vz IP 10000`; el log (`DIR_LOGS/ingestion-<puerto>.log`) dice «Nodo Ingestion iniciado … (thread pool 8..32)» |
| Processing | `nc -vz IP 10001`; el log muestra las particiones asignadas (`partitions assigned`); con dos instancias se reparten las 16 (8 de `telemetria`, 4 de `eventos-criticos` y 4 de `reportes-campo`) |
| OperativeStorage | `nc -vz IP 10003` |
| DataWarehouse | `nc -vz IP_BD_DW 5435`; `PRECARGA OK: 756864000 filas` al terminar la precarga |
| Analytics | `nc -vz IP_ANALYTICS 10004`; el log dice «Analytics activo en [...]» |
| Worker | el log dice «Worker worker-N registrado; esperando tareas» y, con un análisis en curso, «tarea M01 (mes 1) entregada» |
| COD | `curl -s -o /dev/null -w '%{http_code}' http://IP_COD:8081/login` da 200; el log dice «COD [cod-1] suscrito a StatePublisher [...]» una vez por instancia de Processing |
| Monolito | `curl -s http://IP_MONOLITO:8080/actuator/health` y `nc -vz IP_MONOLITO 10000` |
| Extremo a extremo | `simulador.sh --objetivo=... --corrida=prueba -- --k=1 --duracion=60 --velocidad=10`: `aceptados = emitidos` y `sin confirmar = 0` |

## Métricas
- **COD:** `/actuator/metrics/cod.sse.clientes` (solo administrador, con sesión; `/actuator/health` es abierto).
- **Processing:** el log (`DIR_LOGS/processing-*.log`) escribe cada 30 s (`SMARTGRID_METRICAS_LOG_SEG`) y al apagar
  «Métricas Processing: lotes=… aceptados=… duplicados=… desconocidos=… lote_medio_ms=…».
- **Ingestion:** el log escribe «Métricas Ingestion: aceptados=… duplicados=… rechazados=… desconocidos=… errores_broker=…».
- Ver [ADR 0018](adr/0018-metricas-distribuido.md).

## Detener y reiniciar
`scripts/sala/detener.sh ROL [--instancia N] [--kill]` (SIGTERM, o SIGKILL con `--kill`). Cada rol guarda su pid en
`DIR_LOGS/<rol>.pid` y su log en `DIR_LOGS/<rol>-<fecha>.log` (con un enlace `<rol>.log`). La caída forzada de un nodo
durante una prueba se hace con `scripts/pruebas/matar.sh` (ver [pruebas-sala.md](pruebas-sala.md)).

## Equipos de la sala 104M

Asignación del 2026-11-28 (configuración en [`scripts/sala/sala.env.104m`](../scripts/sala/sala.env.104m)). Las dos
implementaciones corren en la **104M** (IAsLab 3): todas sus máquinas son iguales (Intel Core i9-14900K, 24 núcleos y 32
hilos, 31 GiB, NVMe de 1,9 TB, Ubuntu 24.04) y es la sala a la que tiene acceso todo el equipo. Se eligieron máquinas sin
contenedores de otros equipos: la mayoría de las demás tiene un `ray-worker` (nodo de un clúster Ray ajeno) que puede
ocupar la CPU en cualquier momento.

| Máquina | IP interna | Rol | Puertos |
|---|---|---|---|
| 104m12 | 10.0.0.112 | Simulador y control (de aquí salen los ssh de `scripts/pruebas/`) | — |
| 104m16 | 10.0.0.116 | Monolito y su PostgreSQL | 10000, 8080, 5433 |
| 104m03 | 10.0.0.103 | Broker Kafka y PostgreSQL del distribuido | 9092, 5434 |
| 104m04 | 10.0.0.104 | Ingestion | 10000 |
| 104m05 | 10.0.0.105 | TelemetryProcessing 1 y Worker 1 | 10001 |
| 104m06 | 10.0.0.106 | TelemetryProcessing 2 y Worker 2 | 10001 |
| 104m08 | 10.0.0.108 | OperativeStorage (`PROCESSING_PERSISTENCE_MODE=ice`, como en el diagrama) | 10003 |
| 104m09 | 10.0.0.109 | COD | 8081, 10002 |
| 104m30 | 10.0.0.130 | Analytics y DataWarehouse | 10004, 5435 |
| 104m24 | 10.0.0.124 | Worker 3 | — |
| 104m26 | 10.0.0.126 | Worker 4 | — |
| 104m01 | 10.0.0.101 | Reserva: segunda Ingestion (solo si se satura en P2) | 10000 |

- **Un solo simulador** para las dos implementaciones (las corridas son sucesivas, nunca a la vez).
- **Workers 1 y 2** en las máquinas de Processing: el análisis anual (E5/P7) no corre junto con las pruebas de carga.
- **Red interna, no ZeroTier.** Cada máquina tiene `10.0.0.(100 + n)` en la red interna y `10.0.1.(100 + n)` en
  ZeroTier. ZeroTier se usa solo para entrar desde fuera; las mediciones van por la red interna (ZeroTier cifra y suma
  latencia y CPU). La 205M comparte la misma red interna (`10.0.0.61`–`.82`).
- **Se descartó la red `192.168.7.x` (10 Gb/s).** Varias máquinas tienen una segunda tarjeta en esa red, pero no todas
  (falta en 104m05, m24 y m30) y no es más rápida para nuestro tráfico: ping medio desde 104m12 de 1,2–1,4 ms contra
  0,8–1,1 ms en la `10.0.0.x` (2026-11-28). La carga máxima (k = 100) es menos de 1 MB/s, así que 1 Gb/s sobra.
- En 104m03–m08 escucha un servicio del sistema en el 8080 (de otro usuario, sin carga); no estorba porque esos roles no
  usan el 8080. El monolito va en 104m16, que lo tiene libre.
- `slice2java` está instalado solo en algunas máquinas (104m01, m26 y otras); donde falta, todo build de los scripts
  (`scripts/sala/gradle.sh`) lo corre en Docker
  (`scripts/sala/slice2java-docker.sh`).

### Preparación (una vez)
La cuenta `usuario` es **compartida con otros equipos**: no deje credenciales personales y use carpetas propias.

1. **Llave entre máquinas**, en 104m12: `ssh-keygen -t ed25519 -f ~/.ssh/id_smartgrid -N "" -C smartgrid-ami` y
   `ssh-copy-id -i ~/.ssh/id_smartgrid.pub usuario@<ip>` para cada IP de la tabla. Compruebe con
   `ssh -i ~/.ssh/id_smartgrid -o BatchMode=yes usuario@<ip> hostname`. Si responde `Permission denied (publickey,...)` aunque
   la llave esté en `~/.ssh/authorized_keys`, la carpeta personal tiene permiso de escritura para el grupo u otros
   (`drwxrw-rw-`, pasó en 104m03–m08) y ssh ignora la llave: `chmod go-w ~` en esa máquina.
2. **Repositorio privado sin poder subir cambios.** Deploy key de solo lectura creada en 104m12
   (`~/.ssh/id_github_smartgrid`, agregada en GitHub → Settings → Deploy keys **sin** "Allow write access") y copiada con `scp`
   a cada máquina. En cada una:
   ```bash
   git -c core.sshCommand="ssh -i ~/.ssh/id_github_smartgrid -o StrictHostKeyChecking=accept-new" \
     clone git@github.com:JhostinWiesner/smartgrid-ami.git ~/smartgrid-ami-murillos
   cd ~/smartgrid-ami-murillos
   git config core.sshCommand "ssh -i ~/.ssh/id_github_smartgrid"
   git remote set-url --push origin NO_PUSH
   cp scripts/sala/sala.env.104m scripts/sala/sala.env
   ```
   Si el puerto 22 hacia GitHub está bloqueado: `ssh://git@ssh.github.com:443/JhostinWiesner/smartgrid-ami.git`.
3. **Chequeo previo de todas las máquinas**, desde 104m12: `scripts/sala/en-todas.sh --chequeo` (cada máquina con los
   puertos que abre su rol; deben estar libres, así que se corre con todo detenido).
   El chequeo contra NTP tiene un límite de 50 ms: timesyncd oscila (la 104m12 llegó a 24 ms y detuvo dos corridas) y sin
   sudo no se puede instalar chrony. Lo que importa para la latencia de procesamiento es el desfase entre el simulador y la
   base: cada corrida lo mide por ssh (`desfase_ms` en `scripts/pruebas/lib-pruebas.sh`, error de una fracción de ms) y lo
   guarda en `config.env` como `DESFASE_BD_MS` (latencia real ≈ medida − `DESFASE_BD_MS`). La latencia de E3 no depende
   del reloj: el cliente de los operadores corre en la misma máquina que el simulador.

### Cargar el dataset anual (una sola vez)
El archivo `telemetria_ami_piloto.csv` (47.345.864.645 bytes, 756.864.000 filas) lo entrega la asignatura y **no está en el repositorio**
(ADR 0004): en la 205M está en 205m05 (solo lectura); en la 104M ya está en `/var/tmp/smartgrid-murillos-datos/`
de **104m30** (DataWarehouse del distribuido) y de **104m16** (monolito). No lo abra ni lo copie a otra carpeta compartida: se lee solo
con los programas de precarga (AGENTS.md, regla 1). `/var/tmp` se limpia solo, así que quien necesite repetir la carga debe comprobar que
el archivo sigue ahí (`ls -l`) antes de empezar.

Todo desde 104m12. La precarga se niega si la tabla ya tiene datos (para rehacerla: `PRECARGA_TRUNCAR=true` en el monolito o `--truncar` en
el distribuido) y su tiempo se reporta aparte del análisis (ADR 0012).

**Monolito (104m16).** Copia el CSV desde 104m30 (si falta) y lo carga con `COPY` en `analitica.lectura_historica`:
```bash
ssh -i ~/.ssh/id_smartgrid usuario@10.0.0.116
mkdir -p /var/tmp/smartgrid-murillos-datos /var/tmp/smartgrid-murillos-logs
rsync -P usuario@10.0.0.130:/var/tmp/smartgrid-murillos-datos/telemetria_ami_piloto.csv /var/tmp/smartgrid-murillos-datos/
cd ~/smartgrid-ami-murillos
nohup docker compose -f docker/monolito/docker-compose.yml run --rm   -e SPRING_PROFILES_ACTIVE=precarga -e TELEMETRIA_CSV=/telemetria/telemetria_ami_piloto.csv   -v /var/tmp/smartgrid-murillos-datos:/telemetria:ro app   > /var/tmp/smartgrid-murillos-logs/precarga-mono-$(date +%Y%m%dT%H%M).log 2>&1 &
tail -f /var/tmp/smartgrid-murillos-logs/precarga-mono-*.log      # al final: PRECARGA OK: 756864000 filas, <s> s
```
104m16 no tiene la llave `id_smartgrid` (solo la de GitHub), así que `rsync` pide la contraseña de `usuario` (no la escriba en archivos) o se
conecta con `ssh -A` y agente. Si el CSV ya está en 104m16, omita el `rsync`. `docker compose run` levanta solo la base (`db`, servicio del que depende `app`), así que no hace falta arrancar antes el monolito.

**Distribuido (104m30).** El CSV ya está en la misma máquina de la base:
```bash
ssh -i ~/.ssh/id_smartgrid usuario@10.0.0.130
cd ~/smartgrid-ami-murillos
scripts/sala/datawarehouse.sh                                       # PostgreSQL del DataWarehouse (5435), si no está arriba
nohup scripts/sala/precarga-distribuido.sh /var/tmp/smartgrid-murillos-datos/telemetria_ami_piloto.csv   > /var/tmp/smartgrid-murillos-logs/precarga-distribuido-$(date +%Y%m%dT%H%M).log 2>&1 &
```
**Tiempos medidos (2026-11-29, 104M):** monolito 805,4 s y distribuido 811,9 s, ambos con `PRECARGA OK: 756864000 filas`. Una cifra distinta
de filas es un fallo, no un caso para seguir.

**Al terminar el proyecto**, borre el CSV de ambas máquinas (`rm /var/tmp/smartgrid-murillos-datos/telemetria_ami_piloto.csv`): son 47 GB
en una cuenta compartida.

### En cada sesión (desde 104m12)
`scripts/sala/en-todas.sh` ejecuta algo en todas las máquinas de `sala.env` y antepone a cada línea el nombre y los roles de
la máquina (`--lista` muestra la asignación).

1. **Turnos.** El simulador (104m12) es compartido: nunca corran dos pruebas a la vez. Avisen al equipo al empezar y al
   terminar.
2. **Que una prueba larga no se corte si se cae la conexión ssh.** La 104m12 no tiene `tmux` y sin sudo no se puede
   instalar. Si `command -v screen` responde, use `screen -S smartgrid` (salir sin detener: `Ctrl+A` y luego `D`; volver:
   `screen -r smartgrid`). Si no, lance la prueba con `nohup` y siga su log:
   ```bash
   log=/var/tmp/smartgrid-murillos-logs/p1-$(date +%Y%m%dT%H%M).log
   nohup scripts/pruebas/p1-escalones.sh --impl=mono > "$log" 2>&1 &
   tail -f "$log"        # Ctrl+C deja de mirar el log; la prueba sigue
   ```
3. **Actualizar** el repositorio y `sala.env` en todas: `scripts/sala/en-todas.sh --actualizar` (`git pull` y copia de
   `sala.env.104m`; todas deben quedar en el mismo commit).
4. **Máquinas libres**: `scripts/sala/en-todas.sh --libres` (carga, memoria usada y contenedores). Si aparece carga o
   contenedores nuevos de otro equipo, espere o cambie la máquina en `sala.env.104m`.
5. **Pruebas**: `scripts/pruebas/pN-*.sh` (ver [pruebas-sala.md](pruebas-sala.md)).
6. **Al terminar, copie los resultados a su PC** (la cuenta es compartida y `/var/tmp` se limpia sola):
   `scp -r usuario@10.0.1.112:/var/tmp/smartgrid-murillos-salidas ./salidas-sala`. Al repositorio solo van los agregados
   (`corridas-pN.csv`, `promedios-pN.csv`); las salidas crudas, a la carpeta compartida del equipo.

**Al terminar el proyecto:** borre la deploy key en GitHub, `rm ~/.ssh/id_github_smartgrid*` en cada máquina y la línea
`smartgrid-ami` de `~/.ssh/authorized_keys` (`sed -i '/ smartgrid-ami$/d' ~/.ssh/authorized_keys`).

## Cosas que conviene saber
- **Una sola base para el distribuido:** Processing, OperativeStorage y COD comparten PostgreSQL y aplican el mismo conjunto
  de migraciones (`catalogo`, `operacion` y `organizacion`). Si una base ya existía con otro conjunto, se recrea
  (`docker compose -f docker/distribuido/docker-compose.yml down -v`).
- **Estado en memoria de Processing:** cada instancia mantiene su caché del estado y la carga al arrancar. Tras un rebalanceo,
  una instancia que recibe un transformador que antes atendía otra usa su caché (que puede estar atrasada) para el estado del
  circuito; el estado del circuito es eventual (arquitectura.md §6).
- **Datos entre corridas:** `docker/postgres/reiniciar-operacion.sql` limpia los datos de tiempo real; los scripts de
  `scripts/pruebas/` lo hacen solos. Reinicie también la caché del estado (reinicie Processing o el monolito).
