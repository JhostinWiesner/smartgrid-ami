#!/usr/bin/env bash
# P6 Nuevo tipo de evento (E4): script de apoyo. Corre la carga nominal (k=1, 15 minutos) mientras se despliega A MANO el cambio
# (un código de evento nuevo, hecho en una rama); al final, concilia. Mide la pérdida durante el despliegue; los componentes
# modificados, las líneas y las horas se cuentan a mano. Una corrida por implementación.
# Uso: scripts/pruebas/p6-nuevo-evento.sh --impl=mono|dist [opciones]
#
# Durante la corrida, en otra terminal:
#   scripts/pruebas/marcar-evento.sh <corrida> DESPLIEGUE_INICIO     (cuando empieza el despliegue)
#   scripts/pruebas/marcar-evento.sh <corrida> DESPLIEGUE_FIN        (cuando termina)
# Si el despliegue reinicia nodos, se arrancan con scripts/sala/*.sh (SALTAR_BUILD=0 para compilar la rama). La corrida
# registra el commit al empezar (COMMIT) y al terminar (COMMIT_FINAL) en config.env.
# Opciones: --impl=mono|dist (obligatoria), --duracion=S (900), --velocidad=V, --espera-final=180, --sobrescribir
# Resultado: DIR_SALIDAS/<impl>-p6-nominal-r1/ con metricas/ (conc_faltantes = lo perdido durante el despliegue).

source "$(dirname "${BASH_SOURCE[0]}")/lib-p.sh"
set -euo pipefail
cargar_env
IMPLS=""
leer_opciones_prueba "$@"
[ "${#OPCIONES_PROPIAS[@]}" -eq 0 ] || fallar "Opción desconocida: ${OPCIONES_PROPIAS[0]}"
[ -n "$IMPLS" ] && [ "$IMPLS" != "mono dist" ] || fallar "Indique --impl=mono o --impl=dist (una corrida por implementación)"
duracion="${DUR_SOBRESCRITA:-900}"; velocidad="${VEL_SOBRESCRITA:-1}"
ESPERA_FINAL="${ESPERA_FINAL_P6:-180}"

corrida="$(nombre_corrida "$IMPLS" p6 nominal 1)"
echo "Corrida: $corrida"
echo "Cuando empiece el despliegue:  scripts/pruebas/marcar-evento.sh $corrida DESPLIEGUE_INICIO"
echo "Cuando termine:                scripts/pruebas/marcar-evento.sh $corrida DESPLIEGUE_FIN"
correr "$IMPLS" p6 nominal 1 --k="${K_SOBRESCRITO:-1}" --velocidad="$velocidad" --intervalo=30 --duracion="$duracion" \
  --processing=2 --ingestion=1
agregar_resultados p6
info "P6 terminada: revise conc_faltantes en $DIR_SALIDAS/$corrida/metricas/resumen.txt"
