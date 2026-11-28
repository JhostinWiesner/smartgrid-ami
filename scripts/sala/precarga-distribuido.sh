#!/usr/bin/env bash
# ETL-Ingestor: carga el año completo (756.864.000 filas) en el DataWarehouse con COPY. Se hace una sola vez y su tiempo se
# reporta aparte del análisis (ADR 0012).
# Uso: scripts/sala/precarga-distribuido.sh RUTA_TELEMETRIA_CSV [--truncar]
#
# El archivo (47 GB) no está en el repositorio (ADR 0004): pase la ruta en la carpeta compartida (solo lectura).
# Con --truncar vacía antes la tabla; sin él se niega si ya tiene datos. Imprime «PRECARGA OK: <filas> filas, <s> s».

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
set -euo pipefail
cargar_env
[ "$#" -ge 1 ] || fallar "Uso: precarga-distribuido.sh RUTA_TELEMETRIA_CSV [--truncar]"
csv="$1"; shift
truncar=false
[ "${1:-}" = "--truncar" ] && truncar=true
[ -r "$csv" ] || fallar "No se puede leer $csv"
chequeo_previo
esperar_puerto "$IP_BD_DW" "$PUERTO_BD_DW" 30 "PostgreSQL del DataWarehouse"

construir :arquitectura-distribuida:analytics:bootJar
export SMARTGRID_DATA_DIR="$REPO_DIR/data"
export SMARTGRID_DW_URL="$(url_bd "$IP_BD_DW" "$PUERTO_BD_DW")"
export SPRING_PROFILES_ACTIVE=precarga
export TELEMETRIA_CSV="$csv"
export PRECARGA_TRUNCAR="$truncar"
info "Precarga de $csv en $SMARTGRID_DW_URL (truncar=$truncar)"
"$JAVA_BIN" $JAVA_OPTS_BACKEND -Duser.timezone=UTC \
  -jar "$REPO_DIR/src/arquitectura-distribuida/analytics/build/libs/analytics.jar" 2>&1 | tee "$DIR_LOGS/precarga-distribuido-$(date -u +%Y%m%dT%H%M%SZ).log"
