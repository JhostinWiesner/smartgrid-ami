#!/usr/bin/env bash
# Caída de un nodo (P4, E6): SIGKILL al monolito o a una instancia de Ingestion o de Processing en el segundo indicado, y anota el
# instante en el archivo de eventos de la corrida (instante,evento,detalle → FALLA,<nodo>).
# Uso: scripts/pruebas/matar.sh --rol=monolito|processing|ingestion [--instancia=N] --evento-archivo=ARCHIVO
#                              [--en=SEG] [--ref=ARCHIVO] [--reiniciar-tras=SEG]
#
#   --en=SEG            espera SEG segundos antes de matar (0 = ahora)
#   --ref=ARCHIVO       cuenta esos segundos desde que ARCHIVO (el registro-emitidos.csv de la corrida) tiene su primera fila,
#                       es decir, desde que el simulador empezó a emitir; sin --ref cuenta desde ahora
#   --reiniciar-tras=S  vuelve a arrancar el nodo S segundos después (REINICIO en el archivo de eventos): el monolito no se
#                       recupera solo; una instancia de Processing no hace falta reiniciarla (la otra toma sus particiones)
# Se corre desde la máquina de control; si el nodo es remoto usa ssh (SSH_USUARIO en sala.env).

source "$(dirname "${BASH_SOURCE[0]}")/lib-pruebas.sh"
set -euo pipefail
cargar_env
rol=""; instancia=""; archivo=""; en=0; ref=""; reiniciar=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --rol=*) rol="${1#*=}" ;;
    --instancia=*) instancia="${1#*=}" ;;
    --evento-archivo=*) archivo="${1#*=}" ;;
    --en=*) en="${1#*=}" ;;
    --ref=*) ref="${1#*=}" ;;
    --reiniciar-tras=*) reiniciar="${1#*=}" ;;
    -h|--help|--ayuda) sed -n '2,/^$/p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) fallar "Opción desconocida: $1 (use --help)" ;;
  esac
  shift
done
[ -n "$rol" ] && [ -n "$archivo" ] || fallar "Faltan --rol y --evento-archivo"
case "$rol" in monolito|processing|ingestion) ;; *) fallar "--rol debe ser monolito, processing o ingestion" ;; esac

# ip y nombre del nodo
case "$rol" in
  monolito) ip="$IP_MONOLITO"; nodo="monolito" ;;
  processing|ingestion)
    lista="$PROCESSING"; [ "$rol" = "ingestion" ] && lista="$INGESTION"
    entrada="$(elegir_instancia "$lista" "$instancia")"; ip="${entrada%%:*}"; nodo="$rol-${entrada##*:}" ;;
esac
inst_arg=""; [ -n "$instancia" ] && inst_arg="--instancia $instancia"

if [ -n "$ref" ]; then
  info "Esperando a que el simulador empiece a emitir ($ref)"
  for _ in $(seq 1 300); do [ -f "$ref" ] && [ "$(wc -l < "$ref")" -ge 2 ] && break; sleep 1; done
fi
if awk -v e="$en" 'BEGIN { exit !(e > 0) }'; then
  info "SIGKILL a $nodo en $en s"
  sleep "$en"
fi

mkdir -p "$(dirname "$archivo")"
marcar_evento "$archivo" FALLA "$nodo"   # el instante queda anotado justo antes de la señal
if [ "$rol" = "monolito" ]; then
  en_nodo "$ip" "scripts/sala/detener.sh monolito --kill" >/dev/null
else
  en_nodo "$ip" "scripts/sala/detener.sh $rol $inst_arg --kill" >/dev/null
fi
info "$nodo detenido con SIGKILL"

if [ -n "$reiniciar" ]; then
  info "Se reiniciará $nodo en $reiniciar s"
  sleep "$reiniciar"
  if [ "$rol" = "monolito" ]; then
    en_nodo "$ip" "docker compose -f docker/monolito/docker-compose.yml start app" >/dev/null
    esperar_http "http://$IP_MONOLITO:$PUERTO_HTTP_MONOLITO/actuator/health" 180 "monolito"
  else
    en_nodo "$ip" "SALTAR_BUILD=1 scripts/sala/$rol.sh $inst_arg" >/dev/null
  fi
  marcar_evento "$archivo" REINICIO "$nodo"
  info "$nodo reiniciado"
fi
