#!/usr/bin/env bash
# slice2java dentro de un contenedor, para máquinas sin zeroc-ice-compilers (p. ej. la sala 104M, sin sudo).
# Gradle lo usa con SLICE2JAVA=<ruta de este script>; scripts/sala/lib.sh lo pone solo si no hay slice2java en el PATH.
# La primera vez construye la imagen (docker/slice2java, necesita internet); después solo la reutiliza.
set -euo pipefail
IMAGEN="${SLICE2JAVA_IMAGEN:-smartgrid/slice2java:3.7}"
REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
if ! docker image inspect "$IMAGEN" >/dev/null 2>&1; then
  echo "Construyendo la imagen $IMAGEN (solo la primera vez)..." >&2
  docker build -q -t "$IMAGEN" "$REPO/docker/slice2java" >&2
fi
# Gradle pasa rutas absolutas dentro del repositorio: se monta en la misma ruta y se escribe con el usuario actual.
exec docker run --rm -u "$(id -u):$(id -g)" -v "$REPO:$REPO" -w "$REPO" "$IMAGEN" "$@"
