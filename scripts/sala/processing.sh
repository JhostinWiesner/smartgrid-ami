#!/usr/bin/env bash
# Nodo TelemetryProcessing (consume Kafka → pipeline → PostgreSQL → StatePublisher Ice). Una o más instancias
# (lista PROCESSING en sala.env); todas comparten el grupo de consumidores y cada una tiene su propio endpoint Ice.
# Uso: scripts/sala/processing.sh [--instancia N] [--primer-plano]
#
# Necesita Kafka y PostgreSQL del distribuido; con PROCESSING_PERSISTENCE_MODE=ice también OperativeStorage.

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
set -euo pipefail
cargar_env
leer_opciones_rol "$@"
entrada="$(elegir_instancia "$PROCESSING" "$INSTANCIA")"
puerto="${entrada##*:}"
chequeo_previo "$puerto"
esperar_puerto "$IP_BROKER" "$PUERTO_KAFKA" 30 "Kafka"
esperar_puerto "$IP_BD_DISTRIBUIDO" "$PUERTO_BD_DISTRIBUIDO" 30 "PostgreSQL del distribuido"
if [ "$PROCESSING_PERSISTENCE_MODE" = "ice" ]; then
  esperar_puerto "${IP_OPERATIVE_STORAGE:?falta IP_OPERATIVE_STORAGE}" "$PUERTO_ICE_STORAGE" 30 "OperativeStorage"
fi

construir :arquitectura-distribuida:processing:bootJar
export SMARTGRID_DATA_DIR="$REPO_DIR/data"
export SMARTGRID_KAFKA_BOOTSTRAP="$IP_BROKER:$PUERTO_KAFKA"
export SMARTGRID_DB_URL="$(url_bd "$IP_BD_DISTRIBUIDO" "$PUERTO_BD_DISTRIBUIDO")"
export SMARTGRID_DB_POOL="$DB_POOL"
export SMARTGRID_PROCESSING_ICE_ENDPOINTS="tcp -h 0.0.0.0 -p $puerto"
export SMARTGRID_PROCESSING_CONCURRENCY="$PROCESSING_CONCURRENCY"
export SMARTGRID_PERSISTENCE_MODE="$PROCESSING_PERSISTENCE_MODE"
export SMARTGRID_OPERATIVE_STORAGE_PROXY="PersistenceService:tcp -h ${IP_OPERATIVE_STORAGE:-127.0.0.1} -p $PUERTO_ICE_STORAGE"
lanzar "processing-$puerto" "$puerto" "$JAVA_BIN" $JAVA_OPTS_BACKEND -Duser.timezone=UTC \
  -jar "$REPO_DIR/src/arquitectura-distribuida/processing/build/libs/processing.jar"
