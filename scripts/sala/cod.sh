#!/usr/bin/env bash
# Nodo COD (consola con SSE, MonitoringObserver Ice y usuarios). Se suscribe a TODAS las instancias de Processing
# (lista PROCESSING en sala.env) y se vuelve a suscribir periódicamente a las que no respondan.
# Uso: scripts/sala/cod.sh [--primer-plano]
#
# Consola: http://IP_COD:PUERTO_HTTP_COD/consola (usuarios en docs/monolito.md). Necesita PostgreSQL del distribuido.
# R7 (/consola/r7) usa el nodo Analytics si IP_ANALYTICS está definida en sala.env; sin él, la API de R7 contesta 503.

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
set -euo pipefail
cargar_env
leer_opciones_rol "$@"
chequeo_previo "$PUERTO_ICE_COD" "$PUERTO_HTTP_COD"
esperar_puerto "$IP_BD_DISTRIBUIDO" "$PUERTO_BD_DISTRIBUIDO" 30 "PostgreSQL del distribuido"
# Processing puede arrancar después (el COD reintenta); solo se avisa de las que no responden ahora.
for e in $PROCESSING; do
  puerto_responde "${e%%:*}" "${e##*:}" || aviso "Processing $e no responde todavía (el COD reintentará)"
done

construir :arquitectura-distribuida:cod:bootJar
export SMARTGRID_DATA_DIR="$REPO_DIR/data"
export SMARTGRID_DB_URL="$(url_bd "$IP_BD_DISTRIBUIDO" "$PUERTO_BD_DISTRIBUIDO")"
export SMARTGRID_DB_POOL="$DB_POOL"
export SMARTGRID_COD_PUERTO="$PUERTO_HTTP_COD"
export SMARTGRID_COD_ICE_ENDPOINTS="tcp -h 0.0.0.0 -p $PUERTO_ICE_COD"
export SMARTGRID_COD_ICE_PUBLISHED_ENDPOINTS="tcp -h ${IP_COD:?falta IP_COD} -p $PUERTO_ICE_COD"
export SMARTGRID_STATE_PUBLISHER_PROXIES="$(lista_proxies_ice StatePublisher "$PROCESSING")"
export SMARTGRID_POLLING_MS=1000
[ -z "$IP_ANALYTICS" ] || export SMARTGRID_REPORTS_SERVICE_PROXY="ReportsService:tcp -h $IP_ANALYTICS -p $PUERTO_ICE_ANALYTICS"
lanzar cod "$PUERTO_HTTP_COD" "$JAVA_BIN" $JAVA_OPTS_BACKEND -Duser.timezone=UTC \
  -jar "$REPO_DIR/src/arquitectura-distribuida/cod/build/libs/cod.jar"
