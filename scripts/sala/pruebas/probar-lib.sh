#!/usr/bin/env bash
# Pruebas de las funciones de scripts/sala/lib.sh: chequeo previo (Java, reloj, disco, puertos), listas de instancias y
# proxies. No necesitan Docker ni red; usan chronyc y java de mentira.
# Uso: scripts/sala/pruebas/probar-lib.sh

set -uo pipefail
unset JAVA_HOME   # las pruebas usan el java de mentira del PATH
AQUI="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"; [ -n "${PID_PUERTO:-}" ] && kill "$PID_PUERTO" 2>/dev/null' EXIT

# sala.env de prueba con IP de varias máquinas (no loopback: el reloj sí se verifica)
cat > "$TMP/sala.env" <<EOF
IP_BROKER=10.0.0.10
IP_COD=10.0.0.16
IP_MONOLITO=10.0.0.17
IP_ANALYTICS=10.0.0.19
WORKERS="10.0.0.20:1 10.0.0.21:2 10.0.0.21:3"
INGESTION="10.0.0.11:10000 10.0.0.12:10000"
PROCESSING="10.0.0.13:10001 10.0.0.13:10011 10.0.0.14:10001"
DIR_LOGS=$TMP/logs
DIR_SALIDAS=$TMP/salidas
CARPETA_DATASET=$TMP/dataset
MIN_DISCO_GB=1
EOF
export SALA_ENV="$TMP/sala.env"
# shellcheck disable=SC1091
source "$AQUI/../lib.sh"
set +e

FALLOS=0
ok()   { printf '  ok   %s\n' "$1"; }
mal()  { printf '  FALLA %s\n' "$1"; FALLOS=$((FALLOS + 1)); }
igual() { [ "$2" = "$3" ] && ok "$1" || mal "$1 (esperado '$3', obtenido '$2')"; }
debe_fallar() {   # descripción comando...
  local d="$1"; shift
  ( "$@" ) >/dev/null 2>&1 && mal "$d (debía abortar)" || ok "$d"
}
debe_pasar() {
  local d="$1"; shift
  ( "$@" ) >/dev/null 2>&1 && ok "$d" || mal "$d (debía pasar)"
}

cargar_env
echo "Instancias y proxies"
igual "lista de proxies Ice" "$(lista_proxies_ice StatePublisher "$PROCESSING")" \
  "StatePublisher:tcp -h 10.0.0.13 -p 10001,StatePublisher:tcp -h 10.0.0.13 -p 10011,StatePublisher:tcp -h 10.0.0.14 -p 10001"
igual "proxy encadenado de Ingestion" "$(proxy_ingestion_encadenado "$INGESTION")" \
  "TelemetryIngestor:tcp -h 10.0.0.11 -p 10000:tcp -h 10.0.0.12 -p 10000"
igual "instancia N explícita" "$(elegir_instancia "$PROCESSING" 2)" "10.0.0.13:10011"
mi_ips() { echo 10.0.0.14; }
igual "instancia de esta máquina" "$(elegir_instancia "$PROCESSING")" "10.0.0.14:10001"
mi_ips() { echo 10.0.0.13; }
debe_fallar "dos instancias en la máquina sin --instancia" elegir_instancia "$PROCESSING"
mi_ips() { echo 10.9.9.9; }
debe_fallar "ninguna instancia en la máquina" elegir_instancia "$PROCESSING"
debe_fallar "instancia fuera de rango" elegir_instancia "$PROCESSING" 9

echo "R7 distribuido (Analytics, DataWarehouse y workers)"
igual "la base del DataWarehouse sigue a Analytics por defecto" "$IP_BD_DW" "10.0.0.19"
igual "puerto de Analytics por defecto" "$PUERTO_ICE_ANALYTICS" "10004"
igual "puerto del DataWarehouse por defecto" "$PUERTO_BD_DW" "5435"
igual "plazo de tarea por defecto" "$ANALYTICS_TASK_TIMEOUT_MS" "120000"
igual "worker N explícito" "$(elegir_instancia "$WORKERS" 3)" "10.0.0.21:3"
mi_ips() { echo 10.0.0.20; }
igual "worker de esta máquina" "$(elegir_instancia "$WORKERS")" "10.0.0.20:1"
mi_ips() { echo 10.0.0.21; }
debe_fallar "dos workers en la máquina sin --instancia" elegir_instancia "$WORKERS"
igual "nombre del rol worker" "$(resolver_rol worker 2)" "worker-2"
WORKERS_USADOS=1 cargar_env
igual "WORKERS_USADOS limita a los primeros" "$WORKERS" "10.0.0.20:1"
unset WORKERS_USADOS; cargar_env
mi_ips() { echo 10.9.9.9; }

echo "Unidades de tiempo"
igual "microsegundos" "$(a_milisegundos '-1500us')" "1.500"
igual "milisegundos" "$(a_milisegundos '+12.5ms')" "12.500"
igual "segundos" "$(a_milisegundos '0.002s')" "2.000"

echo "Reloj (chrony de mentira)"
mkdir -p "$TMP/bin"
chrony_falso() {   # desfase "fast|slow" estado
  cat > "$TMP/bin/chronyc" <<EOF
#!/usr/bin/env bash
cat <<OUT
Reference ID    : A9FEA97B (169.254.169.123)
System time     : $1 seconds $2 of NTP time
Leap status     : $3
OUT
EOF
  chmod +x "$TMP/bin/chronyc"
}
PATH_ORIGINAL="$PATH"
export PATH="$TMP/bin:$PATH"
LIMITE_DESFASE_MS=10
chrony_falso 0.000004551 fast Normal;      debe_pasar  "desfase de 0,005 ms" verificar_reloj
chrony_falso 0.009000000 slow Normal;      debe_pasar  "desfase de 9 ms (bajo el límite)" verificar_reloj
chrony_falso 0.025000000 slow Normal;      debe_fallar "desfase de 25 ms aborta" verificar_reloj
chrony_falso 0.000001000 fast "Not synchronised"; debe_fallar "reloj sin sincronizar aborta" verificar_reloj
rm -f "$TMP/bin/chronyc"
export PATH="$PATH_ORIGINAL"
# una sola máquina: todas las IP son locales y no se exige reloj
SALA_ENV="$TMP/local.env"
unset IP_COD IP_MONOLITO IP_OPERATIVE_STORAGE IP_SIMULADOR IP_BD_DISTRIBUIDO
printf 'IP_BROKER=127.0.0.1\nINGESTION="127.0.0.1:10000"\nPROCESSING="127.0.0.1:10001"\nDIR_LOGS=%s/logs\nDIR_SALIDAS=%s/s\n' "$TMP" "$TMP" > "$SALA_ENV"
cargar_env
debe_pasar "una sola máquina no exige reloj" verificar_reloj
SALA_ENV="$TMP/sala.env"; cargar_env

echo "Java"
mkdir -p "$TMP/jdk"
java_falso() { printf '#!/usr/bin/env bash\necho "openjdk version \\"%s\\" 2024-01-16" >&2\n' "$1" > "$TMP/jdk/java"; chmod +x "$TMP/jdk/java"; }
export PATH="$TMP/jdk:$PATH"
java_falso 17.0.9; debe_pasar  "Java 17" verificar_java
java_falso 21.0.2; debe_fallar "Java 21 aborta" verificar_java
java_falso 11.0.2; debe_fallar "Java 11 aborta" verificar_java
export PATH="$PATH_ORIGINAL"

echo "Disco y puertos"
debe_pasar "espacio suficiente" verificar_disco
MIN_DISCO_GB=99999999; debe_fallar "poco espacio aborta" verificar_disco
MIN_DISCO_GB=1
PUERTO=$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1]); s.close()')
debe_pasar "puerto libre" exigir_puerto_libre "$PUERTO"
python3 -c "
import socket, time
s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
s.bind(('0.0.0.0', $PUERTO)); s.listen(5); time.sleep(30)" &
PID_PUERTO=$!
sleep 1
debe_fallar "puerto ocupado aborta" exigir_puerto_libre "$PUERTO"
debe_pasar "puerto que responde" puerto_responde 127.0.0.1 "$PUERTO"
kill "$PID_PUERTO" 2>/dev/null; PID_PUERTO=""

echo "Carpeta compartida del dataset"
DIR_LOGS="$TMP/dataset/logs"
debe_fallar "logs dentro de la carpeta del dataset abortan" validar_directorios_locales

echo
if [ "$FALLOS" -eq 0 ]; then echo "Todas las pruebas pasaron"; exit 0; fi
echo "$FALLOS prueba(s) fallaron"; exit 1
