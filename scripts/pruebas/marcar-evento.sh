#!/usr/bin/env bash
# Marca un instante en el archivo de eventos de una corrida (para lo que se hace a mano, p. ej. el despliegue de P6).
# Uso: scripts/pruebas/marcar-evento.sh CORRIDA EVENTO [detalle]       (EVENTO: DESPLIEGUE_INICIO, DESPLIEGUE_FIN, ...)

source "$(dirname "${BASH_SOURCE[0]}")/lib-pruebas.sh"
set -euo pipefail
cargar_env
[ "$#" -ge 2 ] || fallar "Uso: marcar-evento.sh CORRIDA EVENTO [detalle]"
mkdir -p "$DIR_SALIDAS/$1"
marcar_evento "$DIR_SALIDAS/$1/eventos.csv" "$2" "${3:-}"
info "Evento $2 marcado en $DIR_SALIDAS/$1/eventos.csv"
