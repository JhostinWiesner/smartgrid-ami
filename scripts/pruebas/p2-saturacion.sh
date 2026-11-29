#!/usr/bin/env bash
# P2 Saturación y escalado (E1): --k=100 --velocidad=0 (lo más rápido posible), con --semilla=42; monolito, distribuido con 1
# instancia de Processing y distribuido con 2 (Ingestion fija en 1; solo se duplica si se satura antes, con
# --ingestion-duplicada, y queda anotado en config.env). Mide el throughput máximo sostenido y el escalado =
# máx(2) ÷ máx(1) − 1. 3 repeticiones × 3 configuraciones = 9 corridas.
# Uso: scripts/pruebas/p2-saturacion.sh [opciones comunes] [--ingestion-duplicada]
#
# Opciones comunes: --impl=mono|dist|ambas (por defecto ambas), --repeticiones=3, --rep-desde=1, --descartar=60,
#   --duracion=S (3600 simulados: 8,64 millones de lecturas, ~1 min real con el monolito), --k=100, --espera-final=120, --sobrescribir
# Resultado: DIR_SALIDAS/<impl>-p2-<config>-r<n>/ (config: k100-max, k100-max-proc1, k100-max-proc2) y DIR_SALIDAS/p2/ con
# corridas-p2.csv, promedios-p2.csv y escalado.txt.

source "$(dirname "${BASH_SOURCE[0]}")/lib-p.sh"
set -euo pipefail
cargar_env
leer_opciones_prueba "$@"
ning=1
for o in "${OPCIONES_PROPIAS[@]:-}"; do
  case "$o" in
    "") ;;
    --ingestion-duplicada) ning=2 ;;
    *) fallar "Opción desconocida: $o" ;;
  esac
done
k="${K_SOBRESCRITO:-100}"; duracion="${DUR_SOBRESCRITA:-3600}"
sufijo=""; [ "$ning" -gt 1 ] && sufijo="-ing2"

for rep in $(repeticiones); do
  for impl in $IMPLS; do
    if [ "$impl" = "mono" ]; then
      correr mono p2 "k$k-max" "$rep" --k="$k" --velocidad=0 --intervalo=30 --duracion="$duracion"
    else
      correr dist p2 "k$k-max-proc1$sufijo" "$rep" --k="$k" --velocidad=0 --intervalo=30 --duracion="$duracion" --processing=1 --ingestion="$ning"
      correr dist p2 "k$k-max-proc2$sufijo" "$rep" --k="$k" --velocidad=0 --intervalo=30 --duracion="$duracion" --processing=2 --ingestion="$ning"
    fi
  done
done

agregar_resultados p2
if echo "$IMPLS" | grep -q dist; then
  una=""; dos=""
  for rep in $(repeticiones); do
    una="${una:+$una,}$(nombre_corrida dist p2 "k$k-max-proc1$sufijo" "$rep")"
    dos="${dos:+$dos,}$(nombre_corrida dist p2 "k$k-max-proc2$sufijo" "$rep")"
  done
  {
    echo "# escalado = máx(2 instancias de Processing) ÷ máx(1) − 1 (throughput medio sostenido, sin los primeros ${DESCARTAR} s)"
    "$REPO_DIR/scripts/metricas/escalones.sh" escalado --una="$una" --dos="$dos" --por=max
    "$REPO_DIR/scripts/metricas/escalones.sh" escalado --una="$una" --dos="$dos" --por=media | sed 's/^/(medias) /'
  } | tee "$DIR_SALIDAS/p2/escalado.txt"
fi
info "P2 terminada: $DIR_SALIDAS/p2/"
