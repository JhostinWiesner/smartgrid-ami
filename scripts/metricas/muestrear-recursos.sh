#!/usr/bin/env bash
# Muestreo de recursos de ESTA máquina durante una corrida: vmstat, docker stats, ps de los procesos de los roles arrancados
# con scripts/sala y bytes por segundo de cada tarjeta de red física (cada segundo, de /proc/net/dev). Córralo en cada
# máquina de la sala.
# Uso: scripts/metricas/muestrear-recursos.sh iniciar  --corrida=NOMBRE [--intervalo=5]
#      scripts/metricas/muestrear-recursos.sh detener  --corrida=NOMBRE      (detiene y escribe recursos-resumen.csv)
#
# Salida en DIR_SALIDAS/NOMBRE/recursos/<máquina>/: vmstat.log, docker-stats.csv, procesos.log, red.csv y recursos-resumen.csv.
# Sin vmstat (Windows/Git Bash) o sin Docker, esa parte se omite con un aviso.

source "$(dirname "${BASH_SOURCE[0]}")/lib-metricas.sh"
set -euo pipefail
cargar_env
accion="${1:-}"; shift || true
corrida=""; intervalo=5
while [ "$#" -gt 0 ]; do
  case "$1" in
    --corrida=*) corrida="${1#*=}" ;;
    --intervalo=*) intervalo="${1#*=}" ;;
    -h|--help|--ayuda) sed -n '2,/^$/p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) fallar "Opción desconocida: $1 (use --help)" ;;
  esac
  shift
done
[ -n "$corrida" ] && [ -n "$accion" ] || fallar "Uso: muestrear-recursos.sh iniciar|detener --corrida=NOMBRE"
maquina="$(hostname)"
carpeta="$(dir_corrida "$corrida")/recursos/$maquina"
pids="$carpeta/muestreo.pids"

case "$accion" in
  iniciar)
    mkdir -p "$carpeta"
    : > "$pids"
    if command -v vmstat >/dev/null 2>&1; then
      nohup vmstat -t -n "$intervalo" > "$carpeta/vmstat.log" 2>&1 &
      echo $! >> "$pids"
    else
      aviso "vmstat no está disponible en esta máquina: no se muestrea CPU y memoria del sistema"
    fi
    if command -v docker >/dev/null 2>&1 && docker info >/dev/null 2>&1; then
      echo "instante,contenedor,cpu_pct,memoria" > "$carpeta/docker-stats.csv"
      nohup bash -c "while true; do t=\$(date -u +%Y-%m-%dT%H:%M:%SZ); \
        docker stats --no-stream --format '{{.Name}},{{.CPUPerc}},{{.MemUsage}}' | sed \"s/^/\$t,/\" ; sleep $intervalo; done" \
        >> "$carpeta/docker-stats.csv" 2>/dev/null &
      echo $! >> "$pids"
    else
      aviso "Docker no responde: no se muestrean los contenedores"
    fi
    # procesos Java de los roles (pidfile de scripts/sala en DIR_LOGS)
    nohup bash -c "while true; do t=\$(date -u +%Y-%m-%dT%H:%M:%SZ); \
      for f in '$DIR_LOGS'/*.pid; do [ -f \"\$f\" ] || continue; p=\$(cat \"\$f\"); \
        ps -o pid=,pcpu=,rss= -p \"\$p\" 2>/dev/null | awk -v t=\"\$t\" -v r=\"\$(basename \"\$f\" .pid)\" '{print t\",\"r\",\"\$2\",\"\$3}'; done; \
      sleep $intervalo; done" >> "$carpeta/procesos.log" 2>/dev/null &
    echo $! >> "$pids"
    # red: bytes acumulados de cada tarjeta física (sin lo, docker, puentes ni veth), cada segundo, con su velocidad nominal
    if [ -r /proc/net/dev ]; then
      echo "instante,interfaz,velocidad_mbps,rx_bytes,tx_bytes" > "$carpeta/red.csv"
      nohup bash -c "while true; do t=\$(date -u +%Y-%m-%dT%H:%M:%S.%3NZ); \
        awk -F'[: ]+' -v t=\"\$t\" 'NR > 2 { i = (\$1 == \"\") ? \$2 : \$1; o = (\$1 == \"\") ? 1 : 0; \
          if (i ~ /^(lo|docker|br-|veth|zt)/) next; \
          v = -1; f = \"/sys/class/net/\" i \"/speed\"; if ((getline v < f) <= 0) v = -1; close(f); \
          print t \",\" i \",\" v \",\" \$(2 + o) \",\" \$(10 + o) }' /proc/net/dev; sleep 1; done" \
        >> "$carpeta/red.csv" 2>/dev/null &
      echo $! >> "$pids"
    fi
    info "Muestreo de recursos iniciado en $carpeta (cada ${intervalo}s; red cada 1 s)"
    ;;
  detener)
    [ -f "$pids" ] || fallar "No hay un muestreo iniciado en $carpeta"
    while read -r p; do kill "$p" 2>/dev/null || true; done < "$pids"
    rm -f "$pids"
    "$PYTHON" "$METRICAS_DIR/resumen-recursos.py" "$carpeta"
    info "Muestreo detenido; resumen en $carpeta/recursos-resumen.csv"
    ;;
  *) fallar "Acción desconocida: $accion (iniciar o detener)" ;;
esac
