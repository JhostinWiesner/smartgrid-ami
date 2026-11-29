#!/usr/bin/env bash
# P1 Escalones de carga (E1): k=100 fijo y el simulador acelerado por escalones, --velocidad=1, 10, 30, 60 y 100, con
# --intervalo=30 y --semilla=42. La carga ofrecida es 24 · k · v datagramas/s de promedio (720 · k dispositivos cada 30 s
# simulados): 2.400, 24.000, 72.000, 144.000 y 240.000/s. Con k solo (velocidad 1) ni k=100 se acercaba a la capacidad del
# monolito en la 104M (~160.000 lecturas/s medida en P2), así que los escalones suben la velocidad.
# Cada escalón dura --duracion segundos REALES (120 por defecto; el simulador corre 120 · v s simulados) y se descartan los
# primeros --descartar (20 por defecto). El distribuido en la configuración de referencia (2 Processing, 1 Ingestion,
# 1 broker). Mide throughput por segundo, latencia de procesamiento p50/p95/p99, pérdida y tráfico de red.
# 3 repeticiones × 5 escalones × 2 implementaciones = 30 corridas.
# Uso: scripts/pruebas/p1-escalones.sh [opciones comunes] [--niveles-v="1 10 30 60 100"]
#
# Opciones comunes: --impl=mono|dist|ambas (por defecto ambas), --repeticiones=3, --rep-desde=1, --descartar=20,
#   --duracion=S (segundos reales por escalón), --k=100, --velocidad=V (un solo escalón), --espera-final=120, --sobrescribir
# Resultado: DIR_SALIDAS/<impl>-p1-k<k>-v<v>-r<n>/ por corrida y DIR_SALIDAS/p1/ con corridas-p1.csv, promedios-p1.csv y la
# carga de saturación de cada repetición (primer escalón en que el throughput deja de crecer o la p95 supera 1 s).

source "$(dirname "${BASH_SOURCE[0]}")/lib-p.sh"
set -euo pipefail
cargar_env
DESCARTAR=20
NIVELES_V="1 10 30 60 100"
leer_opciones_prueba "$@"
for o in "${OPCIONES_PROPIAS[@]}"; do
  case "$o" in
    --niveles-v=*) NIVELES_V="${o#*=}" ;;
    *) fallar "Opción desconocida: $o" ;;
  esac
done
k="${K_SOBRESCRITO:-100}"; real="${DUR_SOBRESCRITA:-120}"; niveles="${VEL_SOBRESCRITA:-$NIVELES_V}"
case "$k" in *" "*) fallar "P1 usa un solo k (--k=N); los escalones son de velocidad (--niveles-v)" ;; esac

for impl in $IMPLS; do
  for rep in $(repeticiones); do
    for v in $niveles; do
      [ "$v" != "0" ] || fallar "--velocidad=0 es P2 (al máximo ritmo), no un escalón de P1"
      simulados="$(awk -v r="$real" -v v="$v" 'BEGIN { printf "%d", r * v }')"
      correr "$impl" p1 "k$k-v$v" "$rep" --k="$k" --velocidad="$v" --intervalo=30 --duracion="$simulados" \
        --processing=2 --ingestion=1
    done
  done
done

agregar_resultados p1
for impl in $IMPLS; do
  for rep in $(repeticiones); do
    corridas=(); for v in $niveles; do corridas+=("$(nombre_corrida "$impl" p1 "k$k-v$v" "$rep")"); done
    "$REPO_DIR/scripts/metricas/escalones.sh" saturacion "${corridas[@]}" | tee "$DIR_SALIDAS/p1/saturacion-$impl-r$rep.txt" || true
  done
done
info "P1 terminada: $DIR_SALIDAS/p1/"
