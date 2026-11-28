#!/usr/bin/env bash
# Simulador AMI contra el monolito o el distribuido, por Ice (la misma condición de transporte para ambos).
# Uso: scripts/sala/simulador.sh --objetivo=monolito|distribuido --corrida=NOMBRE [--transporte=ice|http] [-- opciones]
#
# Todo lo que va después de -- se pasa al simulador (--k, --velocidad, --duracion, --semilla, --evento, ...; ver
# docs/simulador.md). La salida (outbox y registro-emitidos.csv) queda en DIR_SALIDAS/NOMBRE, fuera de la carpeta
# compartida del dataset, y el log en DIR_LOGS. Con el distribuido el proxy encadena todas las instancias de Ingestion.

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
set -euo pipefail
cargar_env
objetivo=""; corrida=""; transporte="ice"; extra=()
while [ "$#" -gt 0 ]; do
  case "$1" in
    --objetivo=*) objetivo="${1#*=}"; shift ;;
    --corrida=*) corrida="${1#*=}"; shift ;;
    --transporte=*) transporte="${1#*=}"; shift ;;
    -h|--help|--ayuda) sed -n '2,/^$/p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    --) shift; extra=("$@"); break ;;
    *) fallar "Opción desconocida: $1 (use --help)" ;;
  esac
done
[ -n "$objetivo" ] && [ -n "$corrida" ] || fallar "Faltan --objetivo y --corrida"
chequeo_previo

args=("--data=$REPO_DIR/data" "--corrida=$corrida" "--salida=$DIR_SALIDAS/$corrida")
case "$objetivo:$transporte" in
  monolito:ice)
    esperar_puerto "$IP_MONOLITO" "$PUERTO_ICE_MONOLITO" 15 "Ice del monolito"
    args+=("--transporte=ice" "--ice-proxy=TelemetryIngestor:tcp -h $IP_MONOLITO -p $PUERTO_ICE_MONOLITO") ;;
  monolito:http)
    esperar_puerto "$IP_MONOLITO" "$PUERTO_HTTP_MONOLITO" 15 "HTTP del monolito"
    args+=("--transporte=http" "--url=http://$IP_MONOLITO:$PUERTO_HTTP_MONOLITO") ;;
  distribuido:ice)
    for e in $INGESTION; do esperar_puerto "${e%%:*}" "${e##*:}" 15 "Ingestion"; done
    args+=("--transporte=ice" "--ice-proxy=$(proxy_ingestion_encadenado "$INGESTION")") ;;
  *) fallar "Combinación no válida: --objetivo=$objetivo --transporte=$transporte" ;;
esac

construir :simulador-ami:installDist
mkdir -p "$DIR_SALIDAS/$corrida"
log="$DIR_LOGS/simulador-$corrida.log"
info "Simulador ($objetivo, $transporte): ${args[*]} ${extra[*]:-}"
export JAVA_OPTS="$JAVA_OPTS_SIMULADOR -Duser.timezone=UTC"
set +e
"$REPO_DIR/src/simulador-ami/build/install/simulador-ami/bin/simulador-ami" "${args[@]}" "${extra[@]}" 2>&1 | tee "$log"
codigo="${PIPESTATUS[0]}"
info "Simulador terminó con código $codigo; salida en $DIR_SALIDAS/$corrida"
exit "$codigo"
