#!/usr/bin/env bash
# Funciones de la orquestación de las pruebas P1–P6 (docs/plan-experimental.md). Se usa con `source`.
# Se corre desde UNA máquina de control (la del simulador); las demás se manejan por ssh con el mismo repositorio y el mismo
# sala.env. Si todas las IP son locales (prueba en una sola máquina) no se usa ssh.

PRUEBAS_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck disable=SC1091
source "$PRUEBAS_DIR/../metricas/lib-metricas.sh"

REPO_REMOTO="${REPO_REMOTO:-$REPO_DIR}"
SSH_OPTS="${SSH_OPTS:--o BatchMode=yes -o ConnectTimeout=5 -o StrictHostKeyChecking=accept-new}"
SEMILLA="${SEMILLA:-42}"

# ------------------------------------------------------------------------------------------------ ejecución en los nodos
# en_nodo IP comando...: en esa máquina (local si la IP es de esta máquina; si no, por ssh desde la raíz del repositorio).
en_nodo() {
  local ip="$1"; shift
  local cmd="$*"
  if es_ip_local "$ip"; then
    (cd "$REPO_DIR" && bash -c "$cmd")
  else
    # shellcheck disable=SC2086
    ssh $SSH_OPTS ${SSH_USUARIO:+$SSH_USUARIO@}"$ip" \
      "cd '$REPO_REMOTO' && SALA_ENV='${SALA_ENV:-$REPO_REMOTO/scripts/sala/sala.env}' SALTAR_BUILD='${SALTAR_BUILD:-}' bash -c $(printf '%q' "$cmd")"
  fi
}

# Máquinas que participan según la implementación (sin repetir).
nodos_de() {   # impl: mono|dist
  local e
  if [ "$1" = "mono" ]; then
    echo "$IP_MONOLITO"
  else
    { echo "$IP_BROKER"; for e in $INGESTION $PROCESSING; do echo "${e%%:*}"; done; echo "${IP_COD:-}"
      [ "$PROCESSING_PERSISTENCE_MODE" = "ice" ] && echo "${IP_OPERATIVE_STORAGE:-}"; } | awk 'NF && !visto[$0]++'
  fi
  echo "${IP_SIMULADOR:-}"
}

nodos_unicos() { nodos_de "$1" | awk 'NF && !visto[$0]++'; }

# marcar_evento ARCHIVO EVENTO [detalle]: agrega una fila instante,evento,detalle al archivo de eventos de la corrida.
marcar_evento() {
  local archivo="$1" evento="$2" detalle="${3:-}"
  [ -s "$archivo" ] || echo "instante,evento,detalle" > "$archivo"
  echo "$(instante_utc),$evento,$detalle" >> "$archivo"
}

# ------------------------------------------------------------------------------------------------ construcción
CONSTRUIDO=0
construir_todo() {   # impl
  [ "$CONSTRUIDO" = "1" ] && return
  local ip tareas=":simulador-ami:installDist :cliente-medicion:installDist"
  if [ "$1" = "mono" ]; then tareas="$tareas :monolito-base:bootJar"; else
    tareas="$tareas :arquitectura-distribuida:ingestion:installDist :arquitectura-distribuida:processing:bootJar :arquitectura-distribuida:cod:bootJar :arquitectura-distribuida:operative-storage:bootJar"
  fi
  for ip in $(nodos_unicos "$1"); do
    info "Construyendo en $ip"
    SALTAR_BUILD="" en_nodo "$ip" "scripts/sala/gradle.sh ${GRADLE_ARGS:-} $tareas -q" || fallar "Falló la construcción en $ip"
  done
  CONSTRUIDO=1
  export SALTAR_BUILD=1
}

# ------------------------------------------------------------------------------------------------ estado del sistema
limpiar_bd() {   # objetivo: monolito|distribuido
  bd_conexion "$1"
  psql_bd < "$REPO_DIR/docker/postgres/reiniciar-operacion.sql"
  info "Datos de tiempo real limpios en la base del $1"
}

detener_distribuido() {
  local i=0 e
  for e in $PROCESSING; do i=$((i + 1)); en_nodo "${e%%:*}" "scripts/sala/detener.sh processing --instancia $i" >/dev/null 2>&1 || true; done
  i=0
  for e in $INGESTION; do i=$((i + 1)); en_nodo "${e%%:*}" "scripts/sala/detener.sh ingestion --instancia $i" >/dev/null 2>&1 || true; done
  en_nodo "${IP_COD:?falta IP_COD}" "scripts/sala/detener.sh cod" >/dev/null 2>&1 || true
}

# reiniciar_sistema IMPL PROCESSING INGESTION: deja el sistema limpio y arriba con esa configuración.
reiniciar_sistema() {
  local impl="$1" nproc="${2:-2}" ning="${3:-1}" i e
  if [ "$impl" = "mono" ]; then
    local salud="http://$IP_MONOLITO:$PUERTO_HTTP_MONOLITO/actuator/health"
    if ! curl -fs -o /dev/null --max-time 3 "$salud"; then
      en_nodo "$IP_MONOLITO" "scripts/sala/monolito.sh"
    fi
    en_nodo "$IP_MONOLITO" "docker compose -f docker/monolito/docker-compose.yml stop app" >/dev/null
    limpiar_bd monolito
    en_nodo "$IP_MONOLITO" "docker compose -f docker/monolito/docker-compose.yml start app" >/dev/null
    esperar_http "$salud" 180 "monolito"
    esperar_puerto "$IP_MONOLITO" "$PUERTO_ICE_MONOLITO" 30 "Ice del monolito"
    return
  fi
  detener_distribuido
  if ! puerto_responde "$IP_BROKER" "$PUERTO_KAFKA"; then en_nodo "$IP_BROKER" "scripts/sala/broker-y-base.sh"; fi
  en_nodo "$IP_BROKER" "scripts/sala/reiniciar-topicos.sh"
  limpiar_bd distribuido
  [ "$PROCESSING_PERSISTENCE_MODE" = "ice" ] && ! puerto_responde "$IP_OPERATIVE_STORAGE" "$PUERTO_ICE_STORAGE" \
    && en_nodo "$IP_OPERATIVE_STORAGE" "scripts/sala/operative-storage.sh"
  i=0
  for e in $PROCESSING; do
    i=$((i + 1)); [ "$i" -le "$nproc" ] || break
    en_nodo "${e%%:*}" "scripts/sala/processing.sh --instancia $i"
  done
  i=0
  for e in $INGESTION; do
    i=$((i + 1)); [ "$i" -le "$ning" ] || break
    en_nodo "${e%%:*}" "scripts/sala/ingestion.sh --instancia $i"
  done
  en_nodo "$IP_COD" "PROCESSING_USADAS=$nproc scripts/sala/cod.sh"
}

# Espera a que no lleguen más lecturas a la base (el distribuido persiste después de confirmar al emisor).
esperar_drenado() {   # objetivo
  local anterior=-1 n estable=0 t=0
  bd_conexion "$1"
  while [ "$estable" -lt "${DRENADO_ESTABLE_S:-10}" ] && [ "$t" -lt 400 ]; do
    n="$(psql_bd -A -t -c "SELECT count(*) FROM operacion.lectura" | tr -d ' ')"
    if [ "$n" = "$anterior" ]; then estable=$((estable + 1)); else estable=0; fi
    anterior="$n"; t=$((t + 1)); sleep 1
  done
  [ "$estable" -ge "${DRENADO_ESTABLE_S:-10}" ] && info "Base estable con $anterior lecturas" || aviso "La base seguía recibiendo lecturas tras 240 s"
}

# ------------------------------------------------------------------------------------------------ registro de la corrida
# escribir_config ARCHIVO clave=valor...: config.env de la corrida (instancias de cada nodo, configuración y commit de cada máquina)
# desfase_ms IP: reloj de esa máquina menos el de esta, en ms. La máquina remota imprime su hora 5 veces por una sola
# conexión ssh y aquí se anota la hora de llegada de cada línea; se toma la mayor diferencia (la de menor demora de ida,
# una fracción de ms en la red interna). Corrige lo que el chequeo contra NTP no ve: el desfase ENTRE el simulador
# (emitido_en) y la base (persistido_en), que es el que entra en la latencia de procesamiento.
desfase_ms() {
  local ip="$1"
  if es_ip_local "$ip"; then echo "0.0"; return; fi
  # shellcheck disable=SC2086
  ssh $SSH_OPTS ${SSH_USUARIO:+$SSH_USUARIO@}"$ip" 'for i in 1 2 3 4 5; do date +%s%N; sleep 0.2; done' 2>/dev/null |
    while read -r remoto; do echo $(( remoto - $(date +%s%N) )); done |
    sort -n | tail -1 | awk '{ printf "%.1f", $1 / 1e6 }'
}

escribir_config() {
  local archivo="$1" impl="$2" nproc="$3" ning="$4"; shift 4
  local ip
  {
    echo "# $(instante_utc)"
    for par in "$@"; do echo "$par"; done
    # desfase del reloj de la base respecto del simulador (esta máquina): latencia real ≈ medida − DESFASE_BD_MS
    if [ "$impl" = "mono" ]; then ip="$IP_MONOLITO"; else ip="$IP_BD_DISTRIBUIDO"; fi
    echo "DESFASE_BD_MS=$(desfase_ms "$ip" || echo "")"
    if [ "$impl" = "mono" ]; then
      echo "INSTANCIAS_MONOLITO=1"
      echo "INSTANCIAS_BROKER=0"; echo "INSTANCIAS_INGESTION=0"; echo "INSTANCIAS_PROCESSING=0"; echo "INSTANCIAS_COD=0"
    else
      echo "INSTANCIAS_MONOLITO=0"
      echo "INSTANCIAS_BROKER=1"
      echo "INSTANCIAS_INGESTION=$ning"
      echo "INSTANCIAS_PROCESSING=$nproc"
      echo "INSTANCIAS_COD=1"
      echo "INSTANCIAS_OPERATIVE_STORAGE=$([ "$PROCESSING_PERSISTENCE_MODE" = "ice" ] && echo 1 || echo 0)"
      echo "INGESTION_DUPLICADA_POR_SATURACION=$([ "$ning" -gt 1 ] && echo si || echo no)"
    fi
    echo "ICE_POOL_SIZE=$ICE_POOL_SIZE"
    echo "ICE_POOL_SIZE_MAX=$ICE_POOL_SIZE_MAX"
    echo "PROCESSING_CONCURRENCY=$PROCESSING_CONCURRENCY"
    echo "PROCESSING_PERSISTENCE_MODE=$PROCESSING_PERSISTENCE_MODE"
    echo "DB_POOL=$DB_POOL"
    echo "JAVA_OPTS_BACKEND=\"$JAVA_OPTS_BACKEND\""
    echo "COMMIT=$(git -C "$REPO_DIR" rev-parse HEAD)"
    echo "GIT_SUCIO=$([ -n "$(git -C "$REPO_DIR" status --porcelain 2>/dev/null)" ] && echo si || echo no)"
    for ip in $(nodos_unicos "$impl"); do
      echo "COMMIT_$(echo "$ip" | tr '.:' '__')=$(en_nodo "$ip" 'git rev-parse HEAD' 2>/dev/null || echo desconocido)"
    done
  } > "$archivo"
}

iniciar_recursos() {   # impl corrida
  local ip
  for ip in $(nodos_unicos "$1"); do
    en_nodo "$ip" "scripts/metricas/muestrear-recursos.sh iniciar --corrida=$2 --intervalo=${INTERVALO_RECURSOS:-5}" >/dev/null 2>&1 \
      || aviso "No se pudo iniciar el muestreo de recursos en $ip"
  done
}

detener_recursos() {   # impl corrida
  local ip destino="$DIR_SALIDAS/$2/recursos"
  for ip in $(nodos_unicos "$1"); do
    en_nodo "$ip" "scripts/metricas/muestrear-recursos.sh detener --corrida=$2" >/dev/null 2>&1 \
      || aviso "No se pudo detener el muestreo de recursos en $ip"
    if ! es_ip_local "$ip"; then
      mkdir -p "$destino"
      # shellcheck disable=SC2086
      scp $SSH_OPTS -rq "${SSH_USUARIO:+$SSH_USUARIO@}$ip:$DIR_SALIDAS/$2/recursos/." "$destino/" 2>/dev/null \
        || aviso "No se pudieron traer los recursos de $ip"
    fi
  done
}

# nombre_corrida IMPL PRUEBA CONFIG REPETICION → mono-p1-k50-r2
nombre_corrida() { echo "$1-$2-$3-r$4"; }

objetivo_de() { [ "$1" = "mono" ] && echo monolito || echo distribuido; }
