#!/usr/bin/env bash
# DataWarehouse de R7: PostgreSQL 16.6 propio (solo esquema analitica) con Docker Compose, perfil dw.
# Uso: scripts/sala/datawarehouse.sh   (corre en la máquina IP_BD_DW)
#
# Es una base aparte de la del tiempo real (ADR 0019). La precarga del año (precarga-distribuido.sh) y los workers la usan.

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
set -euo pipefail
cargar_env
leer_opciones_rol "$@"
[ -n "$IP_BD_DW" ] || fallar "Falta IP_BD_DW (o IP_ANALYTICS) en sala.env"
chequeo_previo "$PUERTO_BD_DW"
verificar_docker

export PUERTO_BD_DW
COMPOSE=(docker compose -f "$REPO_DIR/docker/distribuido/docker-compose.yml" --profile dw)
info "Levantando el DataWarehouse (PostgreSQL 16.6, puerto $PUERTO_BD_DW)"
"${COMPOSE[@]}" up -d --wait --wait-timeout 180 dw
esperar_puerto 127.0.0.1 "$PUERTO_BD_DW" 90 "PostgreSQL del DataWarehouse"
esperar_puerto "$IP_BD_DW" "$PUERTO_BD_DW" 10 "PostgreSQL del DataWarehouse (IP de sala)"
info "Listo: DataWarehouse en $IP_BD_DW:$PUERTO_BD_DW"
