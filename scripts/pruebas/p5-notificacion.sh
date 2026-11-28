#!/usr/bin/env bash
# P5 Notificación (E3): el cliente de los 30 operadores (docs/cliente-medicion.md) mientras el simulador emite
# --evento=LAST_GASP@<seg>:<transformador> y TAMPER_ALARM en las cuatro zonas, con carga nominal (k=1) y con --k=50. Mide la
# latencia emisión → recepción p95/p99, el 100 % de la zona notificada y 0 de otras zonas. 3 repeticiones × 2 cargas × 2
# implementaciones = 12 corridas.
# Uso: scripts/pruebas/p5-notificacion.sh [opciones comunes]
#
# Opciones comunes: --impl=mono|dist|ambas (por defecto ambas), --repeticiones=3, --rep-desde=1, --descartar=60,
#   --duracion=S (600), --velocidad=V, --espera-final=120, --sobrescribir
# Resultado: DIR_SALIDAS/<impl>-p5-<carga>-r<n>/ (carga: nominal, k50) con e3/recepciones.csv y e3/resumen-e3.txt, y
# DIR_SALIDAS/p5/ (corridas-p5.csv con las columnas e3_*, promedios-p5.csv).

source "$(dirname "${BASH_SOURCE[0]}")/lib-p.sh"
set -euo pipefail
cargar_env
leer_opciones_prueba "$@"
[ "${#OPCIONES_PROPIAS[@]}" -eq 0 ] || fallar "Opción desconocida: ${OPCIONES_PROPIAS[0]}"
duracion="${DUR_SOBRESCRITA:-600}"; velocidad="${VEL_SOBRESCRITA:-1}"
# Un Last Gasp (corte) por zona y un TAMPER por zona, repartidos en la corrida (segundos simulados)
eventos=("--evento=LAST_GASP@60:T-101" "--evento=TAMPER_ALARM@90:SM-0010"
         "--evento=LAST_GASP@120:T-201" "--evento=TAMPER_ALARM@150:SM-0170"
         "--evento=LAST_GASP@180:T-301" "--evento=TAMPER_ALARM@210:SM-0330"
         "--evento=LAST_GASP@240:T-401" "--evento=TAMPER_ALARM@270:SM-0490")
if [ -n "$K_SOBRESCRITO" ]; then cargas="$K_SOBRESCRITO"; else cargas="1 50"; fi

for impl in $IMPLS; do
  for rep in $(repeticiones); do
    for k in $cargas; do
      nombre="k$k"; [ "$k" = "1" ] && nombre="nominal"
      correr "$impl" p5 "$nombre" "$rep" --k="$k" --velocidad="$velocidad" --intervalo=30 --duracion="$duracion" \
        --processing=2 --ingestion=1 --cliente-e3 "${eventos[@]}"
    done
  done
done

agregar_resultados p5
info "P5 terminada: $DIR_SALIDAS/p5/"
