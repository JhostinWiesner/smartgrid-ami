#!/usr/bin/env bash
# P1 Escalones de carga (E1): --k=10, 50, 100 --velocidad=1 --intervalo=30 --duracion=600, con --semilla=42. El distribuido en la
# configuración de referencia (2 instancias de Processing, 1 de Ingestion, 1 broker). Mide throughput por segundo, latencia de
# procesamiento p50/p95/p99 y pérdida. 3 repeticiones × 3 niveles × 2 implementaciones = 18 corridas.
# Uso: scripts/pruebas/p1-escalones.sh [opciones comunes]
#
# Opciones comunes: --impl=mono|dist|ambas (por defecto ambas), --repeticiones=3, --rep-desde=1, --descartar=60,
#   --duracion=S, --velocidad=V, --niveles-k="10 50 100", --espera-final=120, --sobrescribir
# Resultado: DIR_SALIDAS/<impl>-p1-k<k>-r<n>/ por corrida y DIR_SALIDAS/p1/ con corridas-p1.csv, promedios-p1.csv y la carga de
# saturación de cada repetición (primer escalón en que el throughput deja de crecer o la p95 supera 1 s).

source "$(dirname "${BASH_SOURCE[0]}")/lib-p.sh"
set -euo pipefail
cargar_env
leer_opciones_prueba "$@"
[ "${#OPCIONES_PROPIAS[@]}" -eq 0 ] || fallar "Opción desconocida: ${OPCIONES_PROPIAS[0]}"
niveles="${K_SOBRESCRITO:-10 50 100}"; duracion="${DUR_SOBRESCRITA:-600}"; velocidad="${VEL_SOBRESCRITA:-1}"

for impl in $IMPLS; do
  for rep in $(repeticiones); do
    for k in $niveles; do
      correr "$impl" p1 "k$k" "$rep" --k="$k" --velocidad="$velocidad" --intervalo=30 --duracion="$duracion" \
        --processing=2 --ingestion=1
    done
  done
done

agregar_resultados p1
for impl in $IMPLS; do
  for rep in $(repeticiones); do
    corridas=(); for k in $niveles; do corridas+=("$(nombre_corrida "$impl" p1 "k$k" "$rep")"); done
    "$REPO_DIR/scripts/metricas/escalones.sh" saturacion "${corridas[@]}" | tee "$DIR_SALIDAS/p1/saturacion-$impl-r$rep.txt" || true
  done
done
info "P1 terminada: $DIR_SALIDAS/p1/"
