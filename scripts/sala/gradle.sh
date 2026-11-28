#!/usr/bin/env bash
# ./gradlew del repositorio con slice2java resuelto: si no está instalado (p. ej. sala 104M, sin sudo) y SLICE2JAVA no está
# definida, el compilador corre en Docker (scripts/sala/slice2java-docker.sh). Lo usan construir() de lib.sh y
# construir_todo() de scripts/pruebas/lib-pruebas.sh, así que todo build de los scripts pasa por aquí.
# Uso: scripts/sala/gradle.sh <tareas y opciones de gradle>
set -euo pipefail
SALA_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
if [ -z "${SLICE2JAVA:-}" ] && ! command -v slice2java >/dev/null 2>&1; then
  export SLICE2JAVA="$SALA_DIR/slice2java-docker.sh"
  echo "slice2java no está instalado en $(hostname): se usa $SLICE2JAVA" >&2
fi
cd "$SALA_DIR/../.."
exec ./gradlew "$@"
