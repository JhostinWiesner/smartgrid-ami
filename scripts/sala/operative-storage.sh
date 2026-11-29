#!/usr/bin/env bash
# Nodo OperativeStorage (PersistenceService Ice delante de PostgreSQL). Solo se usa con PROCESSING_PERSISTENCE_MODE=ice.
# Uso: scripts/sala/operative-storage.sh [--primer-plano]

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
set -euo pipefail
cargar_env
leer_opciones_rol "$@"
chequeo_previo "$PUERTO_ICE_STORAGE"
esperar_puerto "$IP_BD_DISTRIBUIDO" "$PUERTO_BD_DISTRIBUIDO" 30 "PostgreSQL del distribuido"

construir :arquitectura-distribuida:operative-storage:bootJar
export SMARTGRID_DB_URL="$(url_bd "$IP_BD_DISTRIBUIDO" "$PUERTO_BD_DISTRIBUIDO")"
export SMARTGRID_DB_POOL="$DB_POOL"
export SMARTGRID_ICE_POOL_SIZE="$ICE_POOL_SIZE" SMARTGRID_ICE_POOL_SIZE_MAX="$ICE_POOL_SIZE_MAX"
export SMARTGRID_OPERATIVE_STORAGE_ICE_ENDPOINTS="tcp -h 0.0.0.0 -p $PUERTO_ICE_STORAGE"
lanzar operative-storage "$PUERTO_ICE_STORAGE" "$JAVA_BIN" $JAVA_OPTS_BACKEND -Duser.timezone=UTC \
  -jar "$REPO_DIR/src/arquitectura-distribuida/operative-storage/build/libs/operative-storage.jar"
