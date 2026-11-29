#!/usr/bin/env bash
# P2 Escalado (E1): la carga más alta de P1 (k=100, --velocidad=100: 240.000 datagramas/s, por encima de la capacidad
# medida del monolito) con el distribuido con 1 y con 2 instancias de Processing (Ingestion fija en 1; solo se duplica si se
# satura antes, con --ingestion-duplicada, y queda anotado en config.env). Mide el throughput máximo sostenido de cada
# configuración y el escalado = máx(2) ÷ máx(1) − 1. Con --impl=mono corre la misma carga en el monolito (su máximo ya sale
# del escalón v=100 de P1, así que normalmente no hace falta).
# Antes usaba --velocidad=0 (lo más rápido posible): el simulador, de lazo abierto, acumulaba en memoria todo lo pendiente
# y no se podía comparar con P1. Con --velocidad=0 explícito se conserva ese modo.
# Uso: scripts/pruebas/p2-saturacion.sh [opciones comunes] [--ingestion-duplicada]
#
# Opciones comunes: --impl=mono|dist|ambas (por defecto dist), --repeticiones=3, --rep-desde=1, --descartar=20,
#   --velocidad=100, --duracion=S (segundos REALES, 120 por defecto; con --velocidad=0, segundos simulados, 3600),
#   --k=100, --espera-final=120, --sobrescribir
# Resultado: DIR_SALIDAS/<impl>-p2-<config>-r<n>/ (config: k100-v100, k100-v100-proc1, k100-v100-proc2) y DIR_SALIDAS/p2/
# con corridas-p2.csv, promedios-p2.csv y escalado.txt.

source "$(dirname "${BASH_SOURCE[0]}")/lib-p.sh"
set -euo pipefail
cargar_env
IMPLS="dist"
DESCARTAR=20
leer_opciones_prueba "$@"
ning=1
for o in "${OPCIONES_PROPIAS[@]:-}"; do
  case "$o" in
    "") ;;
    --ingestion-duplicada) ning=2 ;;
    *) fallar "Opción desconocida: $o" ;;
  esac
done
k="${K_SOBRESCRITO:-100}"; v="${VEL_SOBRESCRITA:-100}"
if [ "$v" = "0" ]; then
  duracion="${DUR_SOBRESCRITA:-3600}"; nivel="max"
else
  duracion="$(awk -v r="${DUR_SOBRESCRITA:-120}" -v v="$v" 'BEGIN { printf "%d", r * v }')"; nivel="v$v"
fi
sufijo=""; [ "$ning" -gt 1 ] && sufijo="-ing2"

for rep in $(repeticiones); do
  for impl in $IMPLS; do
    if [ "$impl" = "mono" ]; then
      correr mono p2 "k$k-$nivel" "$rep" --k="$k" --velocidad="$v" --intervalo=30 --duracion="$duracion"
    else
      correr dist p2 "k$k-$nivel-proc1$sufijo" "$rep" --k="$k" --velocidad="$v" --intervalo=30 --duracion="$duracion" --processing=1 --ingestion="$ning"
      correr dist p2 "k$k-$nivel-proc2$sufijo" "$rep" --k="$k" --velocidad="$v" --intervalo=30 --duracion="$duracion" --processing=2 --ingestion="$ning"
    fi
  done
done

agregar_resultados p2
if echo "$IMPLS" | grep -q dist; then
  una=""; dos=""
  for rep in $(repeticiones); do
    una="${una:+$una,}$(nombre_corrida dist p2 "k$k-$nivel-proc1$sufijo" "$rep")"
    dos="${dos:+$dos,}$(nombre_corrida dist p2 "k$k-$nivel-proc2$sufijo" "$rep")"
  done
  {
    echo "# escalado = máx(2 instancias de Processing) ÷ máx(1) − 1 (throughput medio sostenido, sin los primeros ${DESCARTAR} s)"
    "$REPO_DIR/scripts/metricas/escalones.sh" escalado --una="$una" --dos="$dos" --por=max
    "$REPO_DIR/scripts/metricas/escalones.sh" escalado --una="$una" --dos="$dos" --por=media | sed 's/^/(medias) /'
  } | tee "$DIR_SALIDAS/p2/escalado.txt"
fi
info "P2 terminada: $DIR_SALIDAS/p2/"
