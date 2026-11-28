#!/usr/bin/env bash
# Chequeo previo de una máquina de la sala: Java 17, reloj sincronizado (aborta si el desfase supera
# LIMITE_DESFASE_MS, 10 ms por defecto), espacio en disco y puertos libres.
# Uso: scripts/sala/chequeo-previo.sh [puerto ...]     (los puertos son los que el rol va a abrir)

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
set -euo pipefail
cargar_env
SALTAR_CHEQUEO=0 chequeo_previo "$@"
info "Chequeo previo correcto"
