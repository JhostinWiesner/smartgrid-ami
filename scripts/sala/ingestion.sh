#!/usr/bin/env bash
# Nodo Ingestion (recepción por Ice → validación → Kafka). Una o más instancias (lista INGESTION en sala.env).
# Uso: scripts/sala/ingestion.sh [--instancia N] [--primer-plano]
#
# Sin --instancia usa la entrada de INGESTION cuya IP es la de esta máquina. Necesita Kafka (IP_BROKER).

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
set -euo pipefail
cargar_env
leer_opciones_rol "$@"
entrada="$(elegir_instancia "$INGESTION" "$INSTANCIA")"
puerto="${entrada##*:}"
chequeo_previo "$puerto"
esperar_puerto "$IP_BROKER" "$PUERTO_KAFKA" 30 "Kafka"

construir :arquitectura-distribuida:ingestion:installDist
export SMARTGRID_DATA_DIR="$REPO_DIR/data"
export SMARTGRID_KAFKA_BOOTSTRAP="$IP_BROKER:$PUERTO_KAFKA"
export SMARTGRID_INGESTION_ENDPOINTS="tcp -h 0.0.0.0 -p $puerto"
export SMARTGRID_ICE_POOL_SIZE="$ICE_POOL_SIZE" SMARTGRID_ICE_POOL_SIZE_MAX="$ICE_POOL_SIZE_MAX"
export JAVA_OPTS="$JAVA_OPTS_BACKEND -Duser.timezone=UTC"
lanzar "ingestion-$puerto" "$puerto" "$REPO_DIR/src/arquitectura-distribuida/ingestion/build/install/ingestion/bin/ingestion"
