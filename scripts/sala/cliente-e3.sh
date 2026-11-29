#!/usr/bin/env bash
# Cliente de medición de E3 (latencia de notificación): inicia sesión con los operadores de config/usuarios.csv y registra
# cada cambio de estado que les llega (SSE en el distribuido; polling con el intervalo de la consola real en el monolito).
# Uso: scripts/sala/cliente-e3.sh --objetivo=monolito|distribuido --corrida=NOMBRE [--duracion=N] [--listo=archivo]
#                                 [--operadores=N] [--esperados=archivo.csv]
#
# Córralo en la máquina del simulador (la latencia resta el emitidoEn del simulador al instante de recepción de este cliente).
# Salida: DIR_SALIDAS/NOMBRE/e3/recepciones.csv y resumen-e3.txt/.csv. --listo crea un archivo cuando los operadores ya
# recibieron su línea base: arranque el simulador después. Se detiene con SIGTERM/Ctrl-C (escribe el resumen) o con --duracion.

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
set -euo pipefail
cargar_env
objetivo=""; corrida=""; extra=()
while [ "$#" -gt 0 ]; do
  case "$1" in
    --objetivo=*) objetivo="${1#*=}"; shift ;;
    --corrida=*) corrida="${1#*=}"; shift ;;
    --duracion=*|--listo=*|--operadores=*|--esperados=*|--polling-ms=*) extra+=("$1"); shift ;;
    -h|--help|--ayuda) sed -n '2,/^$/p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) fallar "Opción desconocida: $1 (use --help)" ;;
  esac
done
[ -n "$objetivo" ] && [ -n "$corrida" ] || fallar "Faltan --objetivo y --corrida"

case "$objetivo" in
  distribuido) url="http://${IP_COD:?falta IP_COD}:$PUERTO_HTTP_COD" ;;
  monolito)    url="http://${IP_MONOLITO:?falta IP_MONOLITO}:$PUERTO_HTTP_MONOLITO" ;;
  *) fallar "--objetivo debe ser monolito o distribuido" ;;
esac
esperar_http "$url/login" 30 "consola de $objetivo"

construir :cliente-medicion:installDist
salida="$DIR_SALIDAS/$corrida/e3"
mkdir -p "$salida"
export JAVA_OPTS="${JAVA_OPTS_CLIENTE_E3:--Xmx1g} -Duser.timezone=UTC"   # aparte del simulador: corren juntos en P5
exec "$REPO_DIR/src/cliente-medicion/build/install/cliente-medicion/bin/cliente-medicion" \
  "--backend=$objetivo" "--url=$url" "--salida=$salida" "--data=$REPO_DIR/data" "${extra[@]}"
