#!/usr/bin/env bash
# Carga de saturación y escalado a partir de las métricas de varias corridas (usa DIR_SALIDAS/CORRIDA/metricas/resumen.csv).
# Uso: scripts/metricas/escalones.sh saturacion CORRIDA1 CORRIDA2 ...      (en orden de carga creciente: k=10, 50, 100, ...)
#      scripts/metricas/escalones.sh escalado --una=C1,C2 --dos=C3,C4 [--por=max|media]   (corridas con 1 y con 2 instancias)
#
# saturación: primer escalón en que el throughput deja de crecer (menos de 5 % sobre el anterior, --crecimiento-minimo) o la
#             p95 de la latencia supera 1 s (--p95-ms).
# escalado:   (throughput máximo con 2 instancias ÷ con 1) − 1.

source "$(dirname "${BASH_SOURCE[0]}")/lib-metricas.sh"
set -euo pipefail
cargar_env
orden="${1:-}"; shift || true
resumen() { echo "$(dir_corrida "$1")/metricas/resumen.csv"; }
case "$orden" in
  saturacion)
    corridas=(); opciones=()
    for a in "$@"; do case "$a" in --*) opciones+=("$a") ;; *) corridas+=("$a") ;; esac; done
    [ "${#corridas[@]}" -ge 1 ] || fallar "Indique las corridas en orden de carga creciente"
    archivos=(); for c in "${corridas[@]}"; do archivos+=("$(resumen "$c")"); done
    "$PYTHON" "$METRICAS_DIR/escalones.py" saturacion "${archivos[@]}" "${opciones[@]}" ;;
  escalado)
    una=""; dos=""; por="max"
    for a in "$@"; do case "$a" in --una=*) una="${a#*=}" ;; --dos=*) dos="${a#*=}" ;; --por=*) por="${a#*=}" ;; *) fallar "Opción desconocida: $a" ;; esac; done
    [ -n "$una" ] && [ -n "$dos" ] || fallar "Faltan --una y --dos"
    lista() { local out="" c; for c in ${1//,/ }; do out="${out:+$out,}$(resumen "$c")"; done; echo "$out"; }
    "$PYTHON" "$METRICAS_DIR/escalones.py" escalado --una "$(lista "$una")" --dos "$(lista "$dos")" --por "$por" ;;
  -h|--help|--ayuda|"") sed -n '2,/^$/p' "$0" | sed 's/^# \{0,1\}//' ;;
  *) fallar "Orden desconocida: $orden (saturacion o escalado)" ;;
esac
