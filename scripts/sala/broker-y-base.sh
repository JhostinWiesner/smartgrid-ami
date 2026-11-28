#!/usr/bin/env bash
# Broker y base del distribuido: Kafka (KRaft, un broker, factor de replicación 1) y PostgreSQL 16.6 con Docker Compose.
# Uso: scripts/sala/broker-y-base.sh   (corre en la máquina IP_BROKER)
#
# Anuncia la IP de sala.env como KAFKA_ADVERTISED_HOST, espera a que respondan Kafka y PostgreSQL y crea los tópicos
# (telemetria 8 particiones, eventos-criticos 4, reportes-campo 4). Logs de los contenedores: DIR_LOGS/broker-y-base.log.

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
set -euo pipefail
cargar_env
leer_opciones_rol "$@"
chequeo_previo "$PUERTO_KAFKA" "$PUERTO_BD_DISTRIBUIDO"
verificar_docker

export PUERTO_BD_DISTRIBUIDO
COMPOSE=(docker compose -f "$REPO_DIR/docker/distribuido/docker-compose.yml")
info "Levantando Kafka y PostgreSQL (KAFKA_ADVERTISED_HOST=$IP_BROKER)"
KAFKA_ADVERTISED_HOST="$IP_BROKER" "${COMPOSE[@]}" up -d --wait --wait-timeout 180   # espera los healthchecks de Kafka y PostgreSQL

esperar_puerto 127.0.0.1 "$PUERTO_KAFKA" 90 "Kafka"
esperar_puerto 127.0.0.1 "$PUERTO_BD_DISTRIBUIDO" 90 "PostgreSQL del distribuido"

crear_topico() {   # nombre particiones
  local intento
  for intento in $(seq 1 40); do
    MSYS2_ARG_CONV_EXCL="/opt/*" "${COMPOSE[@]}" exec -T kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 \
      --create --if-not-exists --topic "$1" --partitions "$2" --replication-factor 1 >/dev/null 2>&1 && return 0
    sleep 3
  done
  fallar "No se pudo crear el tópico $1"
}
info "Creando tópicos"
crear_topico telemetria 8
crear_topico eventos-criticos 4
crear_topico reportes-campo 4
"${COMPOSE[@]}" exec -T kafka sh -c "exec /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list"

# Verificación desde la red (lo que verán las demás máquinas): el puerto en la IP de sala.env
esperar_puerto "$IP_BROKER" "$PUERTO_KAFKA" 10 "Kafka (IP de sala)"
( nohup "${COMPOSE[@]}" logs -f --no-color > "$DIR_LOGS/broker-y-base.log" 2>&1 & echo $! > "$(archivo_pid broker-y-base)" )
info "Listo: Kafka en $IP_BROKER:$PUERTO_KAFKA, PostgreSQL en $IP_BD_DISTRIBUIDO:$PUERTO_BD_DISTRIBUIDO"
