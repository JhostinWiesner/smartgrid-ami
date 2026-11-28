#!/usr/bin/env bash
# Ejecuta algo en TODAS las máquinas de sala.env (cada una una sola vez), desde la máquina de control, por ssh con
# SSH_OPTS y en REPO_REMOTO. Cada línea de salida lleva el nombre de la máquina y sus roles.
# Uso:
#   scripts/sala/en-todas.sh --actualizar   git pull y copia sala.env.<sala> a sala.env (SALA_ORIGEN, por defecto 104m)
#   scripts/sala/en-todas.sh --chequeo      chequeo previo con los puertos que abre cada rol (deben estar libres)
#   scripts/sala/en-todas.sh --libres       carga, memoria usada y contenedores (antes de cada sesión)
#   scripts/sala/en-todas.sh --lista        solo la lista de máquinas, roles y puertos
#   scripts/sala/en-todas.sh 'comando'      cualquier comando, desde la raíz del repositorio de cada máquina

source "$(dirname "${BASH_SOURCE[0]}")/../pruebas/lib-pruebas.sh"
set -euo pipefail
unset INGESTION_USADAS PROCESSING_USADAS WORKERS_USADOS   # todas las instancias declaradas, también las de reserva
cargar_env
[ "$#" -ge 1 ] || fallar "Uso: scripts/sala/en-todas.sh --actualizar | --chequeo | --libres | --lista | 'comando'"

declare -A ROLES PUERTOS
ORDEN=()
agregar() {   # ip rol [puertos...]
  local ip="$1" rol="$2"; shift 2
  [ -n "$ip" ] || return 0
  [ -n "${ROLES[$ip]+x}" ] || { ORDEN+=("$ip"); ROLES[$ip]=""; PUERTOS[$ip]=""; }
  case " ${ROLES[$ip]} " in *" $rol "*) ;; *) ROLES[$ip]="${ROLES[$ip]:+${ROLES[$ip]} }$rol" ;; esac
  local p
  for p in "$@"; do
    case " ${PUERTOS[$ip]} " in *" $p "*) ;; *) PUERTOS[$ip]="${PUERTOS[$ip]:+${PUERTOS[$ip]} }$p" ;; esac
  done
}
agregar "${IP_SIMULADOR:-}" simulador
agregar "${IP_MONOLITO:-}" monolito "$PUERTO_BD_MONOLITO" "$PUERTO_HTTP_MONOLITO" "$PUERTO_ICE_MONOLITO"
agregar "$IP_BROKER" broker "$PUERTO_KAFKA"
agregar "$IP_BD_DISTRIBUIDO" bd-distribuido "$PUERTO_BD_DISTRIBUIDO"
for e in $INGESTION; do agregar "${e%%:*}" ingestion "${e##*:}"; done
for e in $PROCESSING; do agregar "${e%%:*}" processing "${e##*:}"; done
if [ "$PROCESSING_PERSISTENCE_MODE" = "ice" ]; then agregar "${IP_OPERATIVE_STORAGE:-}" operative-storage "$PUERTO_ICE_STORAGE"; fi
agregar "${IP_COD:-}" cod "$PUERTO_HTTP_COD" "$PUERTO_ICE_COD"
agregar "${IP_ANALYTICS:-}" analytics "$PUERTO_ICE_ANALYTICS"
agregar "${IP_BD_DW:-}" datawarehouse "$PUERTO_BD_DW"
for e in $WORKERS; do agregar "${e%%:*}" "worker-${e##*:}"; done

if [ "$1" = "--lista" ]; then
  for ip in "${ORDEN[@]}"; do printf '%-16s %-40s puertos: %s\n' "$ip" "${ROLES[$ip]}" "${PUERTOS[$ip]:--}"; done
  exit 0
fi

fallos=0
for ip in "${ORDEN[@]}"; do
  case "$1" in
    --actualizar)
      origen="scripts/sala/sala.env.${SALA_ORIGEN:-104m}"
      cmd="git pull -q && cp '$origen' scripts/sala/sala.env && echo \"\$(git log --oneline -1)\"" ;;
    --chequeo)
      cmd="scripts/sala/chequeo-previo.sh ${PUERTOS[$ip]} 2>&1 | grep -E 'ERROR|OK puertos|correcto' | tail -1" ;;
    --libres)
      cmd='echo "carga $(cut -d" " -f1 /proc/loadavg) | mem usada $(free -g | awk "/Mem/{print \$3}")G | contenedores $(docker ps -q 2>/dev/null | wc -l)"' ;;
    *) cmd="$*" ;;
  esac
  if salida="$(en_nodo "$ip" "echo \"\$(hostname)\"; $cmd" 2>&1)"; then
    nombre="$(printf '%s\n' "$salida" | head -1)"
    printf '%-7s %-34s %s\n' "$nombre" "(${ROLES[$ip]})" "$(printf '%s\n' "$salida" | tail -n +2 | tr '\n' ' ')"
  else
    fallos=$((fallos + 1))
    printf '%-16s %-34s FALLÓ: %s\n' "$ip" "(${ROLES[$ip]})" "$(printf '%s\n' "$salida" | tail -2 | tr '\n' ' ')"
  fi
done
[ "$fallos" -eq 0 ] || fallar "$fallos máquina(s) con error"
