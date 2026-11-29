#!/usr/bin/env bash
# P3 Red inestable (E2): corte de red de los macromedidores y corte del terminal de campo, con carga nominal (el piloto: k=1,
# velocidad=1, 24 datagramas/s) y --semilla=42. El corte dura CORTE_SEG segundos (por defecto 30, el máximo del estímulo de
# E2) desde el segundo 60, y durante el corte se emiten señales críticas:
#   corte-red:      T-101, T-102 y T-103 sin red; TAMPER_ALARM en SM-0010 (T-102) a los 70 s y LAST_GASP de T-103 a los 75 s
#                   (vuelve la alimentación 30 s después).
#   corte-terminal: CUAD-03 sin red; reporte de fraude DERIVACION_CLANDESTINA_BYPASS en T-102/SM-0010 a los 75 s.
# No usa los escenarios corte-red/corte-terminal del simulador (cortes de 120 s, para demostración); los arma con --corte-red y
# --evento. Mide entrega 100 %, duplicados 0 y el tiempo desde la recuperación de la red (60 + CORTE_SEG) hasta registrar lo
# retenido. 3 repeticiones × 2 escenarios × 2 implementaciones = 12 corridas.
# Uso: scripts/pruebas/p3-red-inestable.sh [opciones comunes]
#
# Opciones comunes: --impl=mono|dist|ambas (por defecto ambas), --repeticiones=3, --rep-desde=1, --descartar=60,
#   --duracion=S (600), --velocidad=V, --espera-final=120, --sobrescribir
# Resultado: DIR_SALIDAS/<impl>-p3-<escenario>-r<n>/ y DIR_SALIDAS/p3/ (corridas-p3.csv, promedios-p3.csv). En metricas/
# retenidos.csv: lecturas y reportes retenidos y segundos entre la recuperación y su registro.

source "$(dirname "${BASH_SOURCE[0]}")/lib-p.sh"
set -euo pipefail
cargar_env
leer_opciones_prueba "$@"
[ "${#OPCIONES_PROPIAS[@]}" -eq 0 ] || fallar "Opción desconocida: ${OPCIONES_PROPIAS[0]}"
duracion="${DUR_SOBRESCRITA:-600}"; velocidad="${VEL_SOBRESCRITA:-1}"; k="${K_SOBRESCRITO:-1}"
inicio=60; corte="${CORTE_SEG:-30}"
[ "$corte" -ge 20 ] || fallar "CORTE_SEG debe ser al menos 20 (los eventos críticos van a los 70 y 75 s)"
# --recuperacion-seg se mide en segundos reales desde la primera emisión; los cortes van en segundos simulados.
[ "$velocidad" != "0" ] || fallar "P3 necesita --velocidad mayor que 0 (con 0 el corte se resuelve al instante)"
recuperacion="$(awk -v s=$((inicio + corte)) -v v="$velocidad" 'BEGIN { printf "%d", s / v }')"
args_corte_red=(--sim="--corte-red=T-101,T-102,T-103@${inicio}+${corte}"
  --evento="TAMPER_ALARM@70:SM-0010" --evento="LAST_GASP@75:T-103+30")
args_corte_terminal=(--evento="CORTE_TERMINAL@${inicio}:CUAD-03+${corte}"
  --evento="REPORTE@75:DERIVACION_CLANDESTINA_BYPASS:T-102:SM-0010:CUAD-03" --sim="--fraude=T-102")

for impl in $IMPLS; do
  for rep in $(repeticiones); do
    for escenario in corte-red corte-terminal; do
      if [ "$escenario" = corte-red ]; then args=("${args_corte_red[@]}"); else args=("${args_corte_terminal[@]}"); fi
      correr "$impl" p3 "$escenario" "$rep" "${args[@]}" --k="$k" --velocidad="$velocidad" --intervalo=30 \
        --duracion="$duracion" --processing=2 --ingestion=1 --recuperacion-seg="$recuperacion"
    done
  done
done

agregar_resultados p3
info "P3 terminada: $DIR_SALIDAS/p3/"
