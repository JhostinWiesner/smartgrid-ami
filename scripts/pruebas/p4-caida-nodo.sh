#!/usr/bin/env bash
# P4 Caída de un nodo (E2, E6): --k=50; a mitad de la corrida, SIGKILL al monolito o a una de las dos instancias de Processing;
# el instante se marca en eventos.csv (FALLA). Durante la falla el simulador emite LAST_GASP y TAMPER_ALARM, que deben quedar
# registrados una vez. Mide pérdida, throughput durante la falla, tiempo de recuperación y que la recepción siga aceptando lotes.
# 3 repeticiones × 2 implementaciones = 6 corridas.
# Uso: scripts/pruebas/p4-caida-nodo.sh [opciones comunes] [--instancia-caida=2] [--reiniciar-tras=SEG]
#
# El monolito se vuelve a arrancar a los 30 s (--reiniciar-tras); la instancia de Processing no se reinicia: la otra toma sus
# particiones tras el rebalanceo. Opciones comunes: --impl=mono|dist|ambas (por defecto ambas), --repeticiones=3, --rep-desde=1,
#   --descartar=60, --duracion=S (600; la falla es a la mitad), --velocidad=V, --k=50, --espera-final=120, --sobrescribir
# Resultado: DIR_SALIDAS/<impl>-p4-k50-r<n>/ y DIR_SALIDAS/p4/ (corridas-p4.csv, promedios-p4.csv). En metricas/resumen.csv:
# recuperacion*, recepcion_hueco_*, conc_faltantes y conc_criticos_*.

source "$(dirname "${BASH_SOURCE[0]}")/lib-p.sh"
set -euo pipefail
cargar_env
leer_opciones_prueba "$@"
caida=2; reiniciar=""
for o in "${OPCIONES_PROPIAS[@]:-}"; do
  case "$o" in
    "") ;;
    --instancia-caida=*) caida="${o#*=}" ;;
    --reiniciar-tras=*) reiniciar="${o#*=}" ;;
    *) fallar "Opción desconocida: $o" ;;
  esac
done
k="${K_SOBRESCRITO:-50}"; duracion="${DUR_SOBRESCRITA:-600}"; velocidad="${VEL_SOBRESCRITA:-1}"
falla=$((duracion / 2))
# eventos críticos emitidos durante la falla (segundos simulados): Last Gasp y TAMPER en zonas distintas
criticos=("--evento=LAST_GASP@$((falla + 5)):T-301" "--evento=TAMPER_ALARM@$((falla + 20)):SM-0170"
          "--evento=LAST_GASP@$((falla + 35)):T-401" "--evento=TAMPER_ALARM@$((falla + 50)):SM-0330")

for impl in $IMPLS; do
  for rep in $(repeticiones); do
    if [ "$impl" = "mono" ]; then
      nodo="monolito@$falla"
    else
      nodo="processing:$caida@$falla"
    fi
    correr "$impl" p4 "k$k" "$rep" --k="$k" --velocidad="$velocidad" --intervalo=30 --duracion="$duracion" \
      --processing=2 --ingestion=1 --matar="$nodo" ${reiniciar:+--reiniciar-tras="$reiniciar"} "${criticos[@]}"
  done
done

agregar_resultados p4
info "P4 terminada: $DIR_SALIDAS/p4/"
