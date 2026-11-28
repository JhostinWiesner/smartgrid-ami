#!/usr/bin/env bash
# Opciones y bucles comunes de los scripts p1 a p6. Se usa con `source` después de definir los valores por defecto de la prueba.

source "$(dirname "${BASH_SOURCE[0]}")/lib-pruebas.sh"

# Valores por defecto comunes (cada prueba los sobrescribe antes de llamar a leer_opciones_prueba).
IMPLS="mono dist"
REPETICIONES=3
REP_DESDE=1
DESCARTAR=60
DUR_SOBRESCRITA=""
VEL_SOBRESCRITA=""
K_SOBRESCRITO=""
ESPERA_FINAL="${ESPERA_FINAL:-120}"
EXTRA_CORRIDA=()
OPCIONES_PROPIAS=()

leer_opciones_prueba() {
  while [ "$#" -gt 0 ]; do
    case "$1" in
      --impl=mono) IMPLS="mono" ;;
      --impl=dist) IMPLS="dist" ;;
      --impl=ambas) IMPLS="mono dist" ;;
      --repeticiones=*) REPETICIONES="${1#*=}" ;;
      --rep-desde=*) REP_DESDE="${1#*=}" ;;
      --descartar=*) DESCARTAR="${1#*=}" ;;
      --duracion=*) DUR_SOBRESCRITA="${1#*=}" ;;
      --velocidad=*) VEL_SOBRESCRITA="${1#*=}" ;;
      --k=*|--niveles-k=*) K_SOBRESCRITO="${1#*=}" ;;
      --espera-final=*) ESPERA_FINAL="${1#*=}" ;;
      --sobrescribir) EXTRA_CORRIDA+=("--sobrescribir") ;;
      -h|--help|--ayuda) sed -n '2,/^$/p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
      *) OPCIONES_PROPIAS+=("$1") ;;
    esac
    shift
  done
}

# Opciones comunes para el encabezado de ayuda de cada prueba.
AYUDA_COMUN="# Opciones comunes: --impl=mono|dist|ambas (por defecto ambas), --repeticiones=3, --rep-desde=1, --descartar=60,
#   --duracion=S, --velocidad=V, --k=N (o --niveles-k=\"10 50\"), --espera-final=120, --sobrescribir"

# correr IMPL PRUEBA CONFIG REP argumentos-de-corrida...: llama a corrida.sh con lo común.
correr() {
  local impl="$1" prueba="$2" config="$3" rep="$4"; shift 4
  "$PRUEBAS_DIR/corrida.sh" --impl="$impl" --prueba="$prueba" --config="$config" --rep="$rep" --descartar="$DESCARTAR" \
    --espera-final="$ESPERA_FINAL" "${EXTRA_CORRIDA[@]}" "$@"
}

# Agrega los resultados de la prueba (una fila por corrida y promedios por configuración).
agregar_resultados() {   # prueba
  mkdir -p "$DIR_SALIDAS/$1"
  "$PYTHON" "$PRUEBAS_DIR/agregar.py" "$DIR_SALIDAS" "$1" "$DIR_SALIDAS/$1" || aviso "No se pudieron agregar los resultados de $1"
}

# repeticiones: REP_DESDE .. REP_DESDE+REPETICIONES-1
repeticiones() { seq "$REP_DESDE" "$((REP_DESDE + REPETICIONES - 1))"; }
