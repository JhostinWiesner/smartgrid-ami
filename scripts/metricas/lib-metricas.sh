#!/usr/bin/env bash
# Funciones comunes de los scripts de métricas. Se usa con `source`. Reutiliza la configuración de scripts/sala/sala.env.

METRICAS_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck disable=SC1091
source "$METRICAS_DIR/../sala/lib.sh"

# Python para los análisis (python3 de Ubuntu; solo biblioteca estándar).
PYTHON="${PYTHON:-python3}"

# bd_conexion OBJETIVO → BD_HOST, BD_PUERTO y el compose que la contiene (para ejecutar psql dentro del contenedor)
bd_conexion() {
  case "$1" in
    distribuido) BD_HOST="$IP_BD_DISTRIBUIDO"; BD_PUERTO="$PUERTO_BD_DISTRIBUIDO"
                 BD_COMPOSE="$REPO_DIR/docker/distribuido/docker-compose.yml" ;;
    monolito)    BD_HOST="${IP_MONOLITO:?falta IP_MONOLITO}"; BD_PUERTO="$PUERTO_BD_MONOLITO"
                 BD_COMPOSE="$REPO_DIR/docker/monolito/docker-compose.yml" ;;
    *) fallar "--objetivo debe ser monolito o distribuido" ;;
  esac
}

es_ip_local() {
  case "$1" in 127.*|localhost) return 0 ;; esac
  mi_ips | grep -qx "$1"
}

# psql_bd [argumentos de psql]: ejecuta psql contra la base del objetivo (stdin pasa tal cual). Usa, en este orden:
# $METRICAS_PSQL (para pruebas), psql local, el contenedor de la base si es local, o una imagen postgres:16.6 de Docker.
_psql_bd() {
  if [ -n "${METRICAS_PSQL:-}" ]; then
    # shellcheck disable=SC2086
    $METRICAS_PSQL "$@"
  elif command -v psql >/dev/null 2>&1; then
    PGPASSWORD=smartgrid PGOPTIONS="-c TimeZone=UTC" psql -h "$BD_HOST" -p "$BD_PUERTO" -U smartgrid -d smartgrid \
      -X -q -v ON_ERROR_STOP=1 "$@"
  elif es_ip_local "$BD_HOST" && docker compose -f "$BD_COMPOSE" ps -q db 2>/dev/null | grep -q .; then
    docker compose -f "$BD_COMPOSE" exec -T -e PGOPTIONS="-c TimeZone=UTC" db psql -U smartgrid -d smartgrid \
      -X -q -v ON_ERROR_STOP=1 "$@"
  else
    docker run --rm -i --network host -e PGPASSWORD=smartgrid -e PGOPTIONS="-c TimeZone=UTC" postgres:16.6 \
      psql -h "$BD_HOST" -p "$BD_PUERTO" -U smartgrid -d smartgrid -X -q -v ON_ERROR_STOP=1 "$@"
  fi
}

# Sin retornos de carro (el psql de Windows los agrega) para que los CSV sean iguales en todas partes.
psql_bd() { _psql_bd "$@" | sed "s/[[:space:]]*$//"; }

# Carpeta de salida de una corrida: DIR_SALIDAS/CORRIDA
dir_corrida() { echo "$DIR_SALIDAS/$1"; }
