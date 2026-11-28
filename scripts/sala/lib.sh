#!/usr/bin/env bash
# Funciones comunes de los scripts de sala. Se usa con `source` (no se ejecuta solo).
# Lee scripts/sala/sala.env (o el archivo de SALA_ENV) con las IP de cada máquina.

SALA_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "$SALA_DIR/../.." && pwd)"

info()  { printf '[%s] %s\n' "$(date -u +%H:%M:%S)" "$*"; }
aviso() { printf '[%s] AVISO: %s\n' "$(date -u +%H:%M:%S)" "$*" >&2; }
fallar() { printf '[%s] ERROR: %s\n' "$(date -u +%H:%M:%S)" "$*" >&2; exit 1; }

# ------------------------------------------------------------------------------------------------ configuración
# primeras_instancias "ip:p ip:p ip:p" N → las primeras N (toda la lista si N está vacío)
primeras_instancias() {
  local lista="$1" n="${2:-}" out="" e i=0
  if [ -z "$n" ]; then echo "$lista"; return; fi
  for e in $lista; do
    i=$((i + 1))
    [ "$i" -le "$n" ] && out="${out:+$out }$e"
  done
  echo "$out"
}

cargar_env() {
  local archivo="${SALA_ENV:-$SALA_DIR/sala.env}"
  [ -f "$archivo" ] || fallar "No existe $archivo. Copie scripts/sala/sala.env.ejemplo a sala.env y ajuste las IP."
  # shellcheck disable=SC1090
  source "$archivo"
  : "${IP_BROKER:?falta IP_BROKER en sala.env}"
  IP_BD_DISTRIBUIDO="${IP_BD_DISTRIBUIDO:-$IP_BROKER}"
  PUERTO_KAFKA="${PUERTO_KAFKA:-9092}"
  PUERTO_BD_DISTRIBUIDO="${PUERTO_BD_DISTRIBUIDO:-5434}"
  PUERTO_BD_MONOLITO="${PUERTO_BD_MONOLITO:-5433}"
  PUERTO_ICE_STORAGE="${PUERTO_ICE_STORAGE:-10003}"
  PUERTO_ICE_COD="${PUERTO_ICE_COD:-10002}"
  PUERTO_HTTP_COD="${PUERTO_HTTP_COD:-8081}"
  PUERTO_ICE_MONOLITO="${PUERTO_ICE_MONOLITO:-10000}"
  IP_ANALYTICS="${IP_ANALYTICS:-}"
  IP_BD_DW="${IP_BD_DW:-$IP_ANALYTICS}"
  PUERTO_BD_DW="${PUERTO_BD_DW:-5435}"
  PUERTO_ICE_ANALYTICS="${PUERTO_ICE_ANALYTICS:-10004}"
  ANALYTICS_TASK_TIMEOUT_MS="${ANALYTICS_TASK_TIMEOUT_MS:-120000}"
  PUERTO_HTTP_MONOLITO="${PUERTO_HTTP_MONOLITO:-8080}"
  ICE_POOL_SIZE="${ICE_POOL_SIZE:-8}"
  ICE_POOL_SIZE_MAX="${ICE_POOL_SIZE_MAX:-32}"
  PROCESSING_CONCURRENCY="${PROCESSING_CONCURRENCY:-4}"
  PROCESSING_PERSISTENCE_MODE="${PROCESSING_PERSISTENCE_MODE:-jdbc}"
  DB_POOL="${DB_POOL:-20}"
  JAVA_OPTS_BACKEND="${JAVA_OPTS_BACKEND:--Xms1g -Xmx2g}"
  JAVA_OPTS_SIMULADOR="${JAVA_OPTS_SIMULADOR:--Xms512m -Xmx2g}"
  DIR_LOGS="${DIR_LOGS:-/var/tmp/smartgrid-logs}"
  DIR_SALIDAS="${DIR_SALIDAS:-/var/tmp/smartgrid-salidas}"
  LIMITE_DESFASE_MS="${LIMITE_DESFASE_MS:-10}"
  MIN_DISCO_GB="${MIN_DISCO_GB:-10}"
  INGESTION="${INGESTION:-}"
  PROCESSING="${PROCESSING:-}"
  WORKERS="${WORKERS:-}"
  # Con INGESTION_USADAS / PROCESSING_USADAS = N solo se usan las primeras N instancias de la lista (los scripts de
  # pruebas cambian así la configuración de la corrida sin tocar sala.env)
  INGESTION="$(primeras_instancias "$INGESTION" "${INGESTION_USADAS:-}")"
  PROCESSING="$(primeras_instancias "$PROCESSING" "${PROCESSING_USADAS:-}")"
  WORKERS="$(primeras_instancias "$WORKERS" "${WORKERS_USADOS:-}")"
  export JAVA_HOME="${JAVA_HOME:-}"
  [ -z "$JAVA_HOME" ] && unset JAVA_HOME
  JAVA_BIN="${JAVA_HOME:+$JAVA_HOME/bin/}java"
  validar_directorios_locales
}

# Los logs y las salidas no pueden estar en la carpeta compartida del dataset.
validar_directorios_locales() {
  local d
  for d in "$DIR_LOGS" "$DIR_SALIDAS"; do
    if [ -n "${CARPETA_DATASET:-}" ]; then
      case "$d/" in
        "$CARPETA_DATASET"/*|"$CARPETA_DATASET") fallar "$d está dentro de la carpeta compartida del dataset ($CARPETA_DATASET); use un disco local" ;;
      esac
    fi
    mkdir -p "$d" 2>/dev/null || fallar "No se puede crear $d"
  done
}

# True si todas las IP de sala.env son de loopback: una sola máquina (prueba local), sin reloj que sincronizar.
una_sola_maquina() {
  local x h
  for x in $IP_BROKER $IP_BD_DISTRIBUIDO ${IP_OPERATIVE_STORAGE:-127.0.0.1} ${IP_COD:-127.0.0.1} \
           ${IP_MONOLITO:-127.0.0.1} ${IP_SIMULADOR:-127.0.0.1} $INGESTION $PROCESSING; do
    h="${x%%:*}"
    case "$h" in 127.*|localhost) ;; *) return 1 ;; esac
  done
  return 0
}

# ------------------------------------------------------------------------------------------------ redes y puertos
mi_ips() {
  { hostname -I 2>/dev/null | tr ' ' '\n'; } | grep -E '^[0-9]+\.' || true
  echo 127.0.0.1
}

# Responde si host:puerto acepta conexiones TCP.
puerto_responde() {
  local host="$1" puerto="$2"
  (exec 3<>"/dev/tcp/$host/$puerto") 2>/dev/null
}

esperar_puerto() {   # host puerto [segundos] [descripción]
  local host="$1" puerto="$2" limite="${3:-60}" que="${4:-}" t=0
  while ! puerto_responde "$host" "$puerto"; do
    t=$((t + 1))
    [ "$t" -ge "$limite" ] && fallar "No responde ${que:+$que en }$host:$puerto después de ${limite}s"
    sleep 1
  done
  info "OK ${que:+$que }$host:$puerto responde"
}

# Espera una respuesta HTTP 2xx. Para contenedores es más fiable que esperar el puerto: docker-proxy acepta conexiones
# en el puerto publicado antes de que la aplicación de adentro esté lista.
esperar_http() {   # url [segundos] [descripción]
  local url="$1" limite="${2:-60}" que="${3:-}" t=0
  command -v curl >/dev/null 2>&1 || { aviso "curl no disponible; se espera solo el puerto"; return 0; }
  until curl -fs -o /dev/null --max-time 3 "$url"; do
    t=$((t + 1))
    [ "$t" -ge "$limite" ] && fallar "No responde ${que:+$que en }$url después de ${limite}s"
    sleep 1
  done
  info "OK ${que:+$que }$url responde"
}

# Aborta si el puerto ya está ocupado en esta máquina.
exigir_puerto_libre() {
  local puerto="$1" ocupado=0
  if command -v ss >/dev/null 2>&1; then
    ss -ltn 2>/dev/null | awk '{print $4}' | grep -Eq "[:.]${puerto}\$" && ocupado=1
  else
    puerto_responde 127.0.0.1 "$puerto" && ocupado=1
  fi
  [ "$ocupado" -eq 0 ] || fallar "El puerto $puerto ya está en uso en esta máquina"
}

# Elige una entrada de una lista "ip:puerto ip:puerto" (INGESTION o PROCESSING).
# Con instancia N (1-based) usa la N-ésima; si no, la que pertenece a esta máquina (debe ser una sola).
elegir_instancia() {   # lista [instancia]
  local lista="$1" n="${2:-}" e h
  local entradas=($lista)
  [ "${#entradas[@]}" -gt 0 ] || fallar "La lista de instancias está vacía en sala.env"
  if [ -n "$n" ]; then
    [ "$n" -ge 1 ] && [ "$n" -le "${#entradas[@]}" ] || fallar "No hay instancia $n (hay ${#entradas[@]})"
    echo "${entradas[$((n - 1))]}"
    return
  fi
  local propias=() ips
  ips="$(mi_ips)"
  for e in "${entradas[@]}"; do
    h="${e%%:*}"
    if echo "$ips" | grep -qx "$h"; then propias+=("$e"); fi
  done
  if [ "${#propias[@]}" -eq 1 ]; then
    echo "${propias[0]}"
  elif [ "${#propias[@]}" -eq 0 ]; then
    fallar "Ninguna entrada de [$lista] es una IP de esta máquina ($(echo "$ips" | tr '\n' ' ')); use --instancia N"
  else
    fallar "Hay varias instancias en esta máquina (${propias[*]}); use --instancia N"
  fi
}

# ------------------------------------------------------------------------------------------------ chequeo previo (3.4)
java_mayor() {
  local java="${JAVA_HOME:+$JAVA_HOME/bin/}java" v
  command -v "$java" >/dev/null 2>&1 || { [ -x "$java" ] || return 1; }
  v="$("$java" -version 2>&1 | head -1 | sed -E 's/.*version "([0-9]+)(\.([0-9]+))?.*/\1/')"
  echo "$v"
}

verificar_java() {
  local v
  v="$(java_mayor)" || fallar "No se encontró Java; instale JDK 17 o defina JAVA_HOME en sala.env"
  [ "$v" = "17" ] || fallar "Se requiere JDK 17 y esta máquina usa Java $v (defina JAVA_HOME en sala.env)"
  info "OK Java 17"
}

# Convierte "12.3ms", "-45us", "0.0001s" a milisegundos absolutos.
a_milisegundos() {
  awk -v x="$1" 'BEGIN {
    v = x; u = "s";
    if (match(x, /[a-zµ]+$/)) { u = substr(x, RSTART); v = substr(x, 1, RSTART - 1) }
    gsub(/\+/, "", v); v = v + 0; if (v < 0) v = -v;
    if (u == "us" || u == "µs") v = v / 1000; else if (u == "s") v = v * 1000;
    printf "%.3f", v }'
}

verificar_reloj() {
  if una_sola_maquina; then
    info "OK reloj: una sola máquina (todas las IP son locales), no hay desfase entre nodos"
    return
  fi
  local ms=""
  if command -v chronyc >/dev/null 2>&1 && chronyc tracking >/dev/null 2>&1; then
    local out estado
    out="$(chronyc tracking)"
    estado="$(echo "$out" | awk -F': ' '/^Leap status/ {print $2}')"
    [ "$estado" = "Normal" ] || fallar "chrony no está sincronizado (Leap status: ${estado:-desconocido})"
    ms="$(echo "$out" | awk '/^System time/ {printf "%.3f", $4 * 1000}')"
  elif command -v timedatectl >/dev/null 2>&1; then
    local sync off
    sync="$(timedatectl show -p NTPSynchronized --value 2>/dev/null || true)"
    [ "$sync" = "yes" ] || fallar "El reloj no está sincronizado por NTP (timedatectl NTPSynchronized=${sync:-?}); instale y active chrony"
    off="$(timedatectl timesync-status 2>/dev/null | awk -F': ' '/Offset/ {print $2}' | head -1)"
    if [ -n "$off" ]; then ms="$(a_milisegundos "$off")"; fi
  fi
  [ -n "$ms" ] || fallar "No se pudo medir el desfase del reloj (instale chrony: sudo apt install chrony)"
  awk -v m="$ms" -v l="$LIMITE_DESFASE_MS" 'BEGIN { exit !(m > l) }' \
    && fallar "Reloj desfasado ${ms} ms respecto del NTP (límite ${LIMITE_DESFASE_MS} ms)"
  info "OK reloj sincronizado (desfase ${ms} ms, límite ${LIMITE_DESFASE_MS} ms)"
}

verificar_disco() {
  local d libre_kb minimo_kb=$((MIN_DISCO_GB * 1024 * 1024))
  for d in "$DIR_LOGS" "$DIR_SALIDAS" "$REPO_DIR"; do
    libre_kb="$(df -Pk "$d" 2>/dev/null | awk 'NR==2 {print $4}')"
    [ -n "$libre_kb" ] || { aviso "No se pudo leer el espacio libre de $d"; continue; }
    [ "$libre_kb" -ge "$minimo_kb" ] || fallar "Poco espacio en $d: $((libre_kb / 1024 / 1024)) GB libres (mínimo ${MIN_DISCO_GB} GB)"
  done
  info "OK espacio en disco (mínimo ${MIN_DISCO_GB} GB libres)"
}

verificar_docker() {
  command -v docker >/dev/null 2>&1 || fallar "No se encontró docker"
  docker info >/dev/null 2>&1 || fallar "El demonio de Docker no responde"
  info "OK Docker"
}

# chequeo_previo [puertos que este rol necesita libres...]. SALTAR_CHEQUEO=1 lo omite (solo para depurar).
chequeo_previo() {
  if [ "${SALTAR_CHEQUEO:-0}" = "1" ]; then aviso "chequeo previo omitido (SALTAR_CHEQUEO=1)"; return; fi
  info "Chequeo previo"
  verificar_java
  verificar_reloj
  verificar_disco
  local p
  for p in "$@"; do exigir_puerto_libre "$p"; done
  [ "$#" -eq 0 ] || info "OK puertos libres: $*"
}

# ------------------------------------------------------------------------------------------------ construcción y arranque
gradle() {
  (cd "$REPO_DIR" && ./gradlew ${GRADLE_ARGS:-} "$@")
}

construir() {   # tareas de gradle
  if [ "${SALTAR_BUILD:-0}" = "1" ]; then info "build omitido (SALTAR_BUILD=1)"; return; fi
  info "Construyendo: $*"
  # Sin slice2java instalado (p. ej. sala 104M, sin sudo), el compilador corre en Docker (docker/slice2java)
  if [ -z "${SLICE2JAVA:-}" ] && ! command -v slice2java >/dev/null 2>&1; then
    export SLICE2JAVA="$SALA_DIR/slice2java-docker.sh"
    info "slice2java no está instalado: se usa $SLICE2JAVA"
  fi
  gradle "$@" -q || fallar "Falló la construcción ($*). Revise slice2java (ver docs/despliegue-sala.md)"
}

# Archivo de pid y de log de un rol (con sufijo de instancia opcional).
archivo_pid() { echo "$DIR_LOGS/$1.pid"; }

# lanzar ROL PUERTO_A_ESPERAR comando...  — en segundo plano, con log y pid. Con PRIMER_PLANO=1 queda en la terminal.
lanzar() {
  local rol="$1" puerto="$2"; shift 2
  local log="$DIR_LOGS/$rol-$(date -u +%Y%m%dT%H%M%SZ).log" pidf
  pidf="$(archivo_pid "$rol")"
  if [ -f "$pidf" ] && kill -0 "$(cat "$pidf")" 2>/dev/null; then
    fallar "$rol ya está corriendo (pid $(cat "$pidf")); use detener.sh $rol"
  fi
  info "Arrancando $rol → log $log"
  if [ "${PRIMER_PLANO:-0}" = "1" ]; then
    echo $$ > "$pidf"
    "$@" 2>&1 | tee -a "$log"
    return
  fi
  nohup "$@" >>"$log" 2>&1 &
  echo $! > "$pidf"
  ln -sf "$log" "$DIR_LOGS/$rol.log" 2>/dev/null || true
  if [ "$puerto" = "-" ]; then   # rol sin puerto (worker): basta con que siga vivo tras unos segundos
    sleep 5
    kill -0 "$(cat "$pidf")" 2>/dev/null || { tail -20 "$log" >&2; fallar "$rol terminó al arrancar (ver $log)"; }
    info "OK $rol corriendo (pid $(cat "$pidf"))"
    return
  fi
  local t=0
  while ! puerto_responde 127.0.0.1 "$puerto"; do
    kill -0 "$(cat "$pidf")" 2>/dev/null || { tail -20 "$log" >&2; fallar "$rol terminó al arrancar (ver $log)"; }
    t=$((t + 1)); [ "$t" -ge "${ESPERA_ARRANQUE:-120}" ] && { tail -20 "$log" >&2; fallar "$rol no abrió el puerto $puerto en ${ESPERA_ARRANQUE:-120}s"; }
    sleep 1
  done
  info "OK $rol corriendo (pid $(cat "$pidf"), puerto $puerto)"
}

# Interpreta --instancia N, --primer-plano y --construir de los scripts de rol.
leer_opciones_rol() {
  INSTANCIA=""
  while [ "$#" -gt 0 ]; do
    case "$1" in
      --instancia) INSTANCIA="$2"; shift 2 ;;
      --instancia=*) INSTANCIA="${1#*=}"; shift ;;
      --primer-plano) PRIMER_PLANO=1; shift ;;
      -h|--help|--ayuda) sed -n '2,/^$/p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
      *) fallar "Opción desconocida: $1 (use --help)" ;;
    esac
  done
}

url_bd() {   # host puerto
  echo "jdbc:postgresql://$1:$2/smartgrid"
}

lista_proxies_ice() {   # identidad lista → "Identidad:tcp -h a -p 1,Identidad:tcp -h b -p 2"
  local ident="$1" lista="$2" e out=""
  for e in $lista; do out="${out:+$out,}$ident:tcp -h ${e%%:*} -p ${e##*:}"; done
  echo "$out"
}

# Proxy encadenado para el simulador: "TelemetryIngestor:tcp -h a -p 1:tcp -h b -p 2" (Ice conmuta de endpoint si uno falla).
proxy_ingestion_encadenado() {
  local lista="$1" e out="TelemetryIngestor"
  for e in $lista; do out="$out:tcp -h ${e%%:*} -p ${e##*:}"; done
  echo "$out"
}

instante_utc() { date -u +%Y-%m-%dT%H:%M:%S.%3NZ; }

# ------------------------------------------------------------------------------------------------ detener / matar
# Nombre del rol con el sufijo de instancia (los archivos de pid se llaman processing-10001, ingestion-10000, cod...).
resolver_rol() {   # rol [instancia]
  local e
  case "$1" in
    processing) e="$(elegir_instancia "$PROCESSING" "${2:-}")"; echo "processing-${e##*:}" ;;
    ingestion)  e="$(elegir_instancia "$INGESTION" "${2:-}")";  echo "ingestion-${e##*:}" ;;
    worker)     e="$(elegir_instancia "$WORKERS" "${2:-}")";    echo "worker-${e##*:}" ;;
    *) echo "$1" ;;
  esac
}

# detener_rol rol señal [instancia]  (señal TERM o KILL). El monolito y el broker son contenedores.
detener_rol() {
  local rol="$1" senal="${2:-TERM}" nombre pidf pid cid
  nombre="$(resolver_rol "$rol" "${3:-}")"
  case "$nombre" in
    monolito)
      if [ "$senal" = "KILL" ]; then
        cid="$(docker compose -f "$REPO_DIR/docker/monolito/docker-compose.yml" ps -q app)"
        [ -n "$cid" ] || fallar "El contenedor del monolito no está corriendo"
        docker kill --signal=KILL "$cid" >/dev/null
      else
        docker compose -f "$REPO_DIR/docker/monolito/docker-compose.yml" stop app >/dev/null
      fi ;;
    broker-y-base)
      docker compose -f "$REPO_DIR/docker/distribuido/docker-compose.yml" stop kafka db >/dev/null ;;
    datawarehouse)
      docker compose -f "$REPO_DIR/docker/distribuido/docker-compose.yml" --profile dw stop dw >/dev/null ;;
    *)
      pidf="$(archivo_pid "$nombre")"
      [ -f "$pidf" ] || fallar "No hay pid de $nombre en $DIR_LOGS (¿corre en esta máquina?)"
      pid="$(cat "$pidf")"
      kill -0 "$pid" 2>/dev/null || fallar "$nombre (pid $pid) no está corriendo"
      kill -s "$senal" "$pid" ;;
  esac
  echo "$nombre"
}
