#!/usr/bin/env bash
# Nodo Worker de R7 (AnalyticsWorker). Una o más instancias (lista WORKERS en sala.env, entradas "ip:n").
# Uso: scripts/sala/worker.sh [--instancia N] [--primer-plano]
#
# Pide tareas a Analytics y lee del DataWarehouse la partición de cada mes. Sin --instancia usa la entrada de WORKERS
# cuya IP es la de esta máquina; el número después de ":" da el id del worker (worker-N).

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
set -euo pipefail
cargar_env
leer_opciones_rol "$@"
: "${IP_ANALYTICS:?falta IP_ANALYTICS en sala.env}"
entrada="$(elegir_instancia "$WORKERS" "$INSTANCIA")"
numero="${entrada##*:}"
chequeo_previo
esperar_puerto "$IP_ANALYTICS" "$PUERTO_ICE_ANALYTICS" 30 "Analytics"
esperar_puerto "$IP_BD_DW" "$PUERTO_BD_DW" 30 "PostgreSQL del DataWarehouse"

construir :arquitectura-distribuida:worker:installDist
export SMARTGRID_ANALYTICS_PROXY="ReportsCoordinator:tcp -h $IP_ANALYTICS -p $PUERTO_ICE_ANALYTICS"
export SMARTGRID_DW_URL="$(url_bd "$IP_BD_DW" "$PUERTO_BD_DW")"
export SMARTGRID_WORKER_ID="worker-$numero"
export JAVA_OPTS="$JAVA_OPTS_BACKEND -Duser.timezone=UTC"
lanzar "worker-$numero" "-" "$REPO_DIR/src/arquitectura-distribuida/worker/build/install/worker/bin/worker"
