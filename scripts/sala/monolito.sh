#!/usr/bin/env bash
# Monolito: la aplicación y su PostgreSQL (docker compose, una sola máquina). Recibe por Ice (puerto
# PUERTO_ICE_MONOLITO, el mismo contrato que Ingestion) y por HTTP (consola y pruebas).
# Uso: scripts/sala/monolito.sh
#
# El thread pool de Ice (ICE_POOL_SIZE / ICE_POOL_SIZE_MAX de sala.env) es la concurrencia de la línea base.

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
set -euo pipefail
cargar_env
leer_opciones_rol "$@"
chequeo_previo "$PUERTO_ICE_MONOLITO" "$PUERTO_HTTP_MONOLITO" "$PUERTO_BD_MONOLITO"
verificar_docker

construir :monolito-base:bootJar
export SMARTGRID_ICE_POOL_SIZE="$ICE_POOL_SIZE" SMARTGRID_ICE_POOL_SIZE_MAX="$ICE_POOL_SIZE_MAX"
export PUERTO_ICE_MONOLITO PUERTO_HTTP_MONOLITO PUERTO_BD_MONOLITO   # puertos publicados por docker compose
COMPOSE=(docker compose -f "$REPO_DIR/docker/monolito/docker-compose.yml")
info "Levantando el monolito y su base (thread pool Ice $ICE_POOL_SIZE..$ICE_POOL_SIZE_MAX)"
"${COMPOSE[@]}" up -d --build --wait --wait-timeout 180
esperar_puerto 127.0.0.1 "$PUERTO_BD_MONOLITO" 90 "PostgreSQL del monolito"
# la aplicación está lista cuando responde su health (el puerto publicado lo acepta docker-proxy antes)
esperar_http "http://127.0.0.1:$PUERTO_HTTP_MONOLITO/actuator/health" 180 "monolito"
esperar_puerto 127.0.0.1 "$PUERTO_ICE_MONOLITO" 30 "Ice del monolito"
( nohup "${COMPOSE[@]}" logs -f --no-color > "$DIR_LOGS/monolito.log" 2>&1 & echo $! > "$(archivo_pid monolito)" )
esperar_puerto "$IP_MONOLITO" "$PUERTO_ICE_MONOLITO" 10 "Ice del monolito (IP de sala)"
info "Listo: Ice en $IP_MONOLITO:$PUERTO_ICE_MONOLITO, HTTP en $IP_MONOLITO:$PUERTO_HTTP_MONOLITO"
