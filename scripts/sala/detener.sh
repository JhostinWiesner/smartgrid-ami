#!/usr/bin/env bash
# Detiene un rol arrancado con los scripts de sala.
# Uso: scripts/sala/detener.sh ROL [--instancia N] [--kill]
#   ROL: ingestion, processing, cod, operative-storage, analytics, worker, monolito, broker-y-base, datawarehouse
#   --kill: SIGKILL en vez de SIGTERM (simula la caída de un nodo; ver scripts/pruebas/matar.sh)

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
set -euo pipefail
cargar_env
[ "$#" -ge 1 ] || fallar "Uso: detener.sh ROL [--instancia N] [--kill]"
rol="$1"; shift
senal=TERM; inst=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --kill) senal=KILL; shift ;;
    --instancia) inst="$2"; shift 2 ;;
    --instancia=*) inst="${1#*=}"; shift ;;
    *) fallar "Opción desconocida: $1" ;;
  esac
done
nombre="$(detener_rol "$rol" "$senal" "$inst")"
info "$nombre detenido (SIG$senal)"
