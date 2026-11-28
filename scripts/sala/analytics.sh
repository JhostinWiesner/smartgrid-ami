#!/usr/bin/env bash
# Nodo Analytics (ReportsCoordinator, ReportsService y migraciones del DataWarehouse). Necesita el DataWarehouse.
# Uso: scripts/sala/analytics.sh [--primer-plano]
#
# Los workers (worker.sh) piden tareas a este nodo y la COD (cod.sh) le consulta los resultados.

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
set -euo pipefail
cargar_env
leer_opciones_rol "$@"
: "${IP_ANALYTICS:?falta IP_ANALYTICS en sala.env}"
chequeo_previo "$PUERTO_ICE_ANALYTICS"
esperar_puerto "$IP_BD_DW" "$PUERTO_BD_DW" 30 "PostgreSQL del DataWarehouse"

construir :arquitectura-distribuida:analytics:bootJar
export SMARTGRID_DATA_DIR="$REPO_DIR/data"
export SMARTGRID_DW_URL="$(url_bd "$IP_BD_DW" "$PUERTO_BD_DW")"
export SMARTGRID_ANALYTICS_ICE_ENDPOINTS="tcp -h 0.0.0.0 -p $PUERTO_ICE_ANALYTICS"
export SMARTGRID_ANALYTICS_TASK_TIMEOUT_MS="$ANALYTICS_TASK_TIMEOUT_MS"
lanzar analytics "$PUERTO_ICE_ANALYTICS" "$JAVA_BIN" $JAVA_OPTS_BACKEND -Duser.timezone=UTC \
  -jar "$REPO_DIR/src/arquitectura-distribuida/analytics/build/libs/analytics.jar"
