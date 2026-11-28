#!/usr/bin/env bash
# Prueba de metricas-corrida.sh con una base PostgreSQL 16.6 real (contenedor temporal) y un registro-emitidos.csv con
# casos conocidos: aceptado, duplicado, rechazado, sin confirmar (en la base y ausente), faltante, fila repetida y datos
# de la base que nadie emitió. Necesita Docker. Uso: scripts/metricas/pruebas/probar-conciliacion.sh

set -euo pipefail
AQUI="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="$(cd "$AQUI/../../.." && pwd)"
TMP="$(mktemp -d)"
NOMBRE="smartgrid-prueba-metricas-$$"
trap 'docker rm -f "$NOMBRE" >/dev/null 2>&1 || true; rm -rf "$TMP"' EXIT

docker run -d --rm --name "$NOMBRE" -e POSTGRES_USER=smartgrid -e POSTGRES_PASSWORD=smartgrid -e POSTGRES_DB=smartgrid \
  postgres:16.6 >/dev/null
for _ in $(seq 1 60); do docker exec "$NOMBRE" pg_isready -U smartgrid -d smartgrid >/dev/null 2>&1 && break; sleep 1; done
sleep 2
PSQL=(docker exec -i "$NOMBRE" psql -U smartgrid -d smartgrid -X -q -v ON_ERROR_STOP=1)
"${PSQL[@]}" < "$REPO/src/comun/src/main/resources/db/migration/operacion/V2__operacion.sql"

id() { printf '00000000-0000-0000-0000-%012d' "$1"; }
L1=$(id 1); L2=$(id 2); L3=$(id 3); X4=$(id 4); L5=$(id 5); X6=$(id 6); X7=$(id 7); R1=$(id 8); L8=$(id 9)

"${PSQL[@]}" <<SQL
INSERT INTO operacion.lectura (datagrama_id, lote_id, dispositivo_id, transformador_id, ts, voltaje_rms, potencia_w,
                               energia_acumulada_kwh, codigo_evento, emitido_en, recibido_en)
SELECT x, '$(id 100)', 'SM-0001', 'T-101', now(), 120, 500, 10, 'NORMAL', now() - interval '250 ms', now() - interval '200 ms'
  FROM unnest(ARRAY['$L1', '$L2', '$L3', '$L5', '$L8']::uuid[]) AS x;
INSERT INTO operacion.lectura (datagrama_id, lote_id, dispositivo_id, transformador_id, ts, voltaje_rms, potencia_w,
                               energia_acumulada_kwh, codigo_evento, emitido_en, recibido_en)
SELECT x, '$(id 100)', 'SM-0001', 'T-101', now(), 120, 500, 10, 'NORMAL', now() - interval '100 seconds', now() - interval '99 seconds'
  FROM unnest(ARRAY['$(id 11)', '$(id 12)', '$(id 13)']::uuid[]) AS x;   -- retenidas por un corte de red
INSERT INTO operacion.evento (evento_id, origen, transformador_id, codigo, prioridad, estado_resultante, ocurrido_en)
VALUES ('$R1', 'REPORTE_CAMPO', 'T-101', 'FUSIBLE_PRIMARIO_FUNDIDO', 'Alta', 'CORTE', now()),
       ('$L2', 'DATAGRAMA', 'T-101', 'LAST_GASP', 'Crítica', 'CORTE', now());   -- el crítico L2 sí quedó registrado
SQL

SALIDAS="$TMP/salidas"
mkdir -p "$SALIDAS/prueba"
cat > "$SALIDAS/prueba/registro-emitidos.csv" <<CSV
id,dispositivo,codigo,emitidoEn,confirmadoEn,intentos,resultado
$L1,SM-0001,NORMAL,2025-01-01T00:00:00Z,2025-01-01T00:00:01Z,1,ACEPTADO
$L2,SM-0002,LAST_GASP,2025-01-01T00:00:00Z,2025-01-01T00:00:01Z,1,ACEPTADO
$L3,SM-0003,NORMAL,2025-01-01T00:00:00Z,2025-01-01T00:00:01Z,2,DUPLICADO
$X4,SM-0004,TAMPER_ALARM,2025-01-01T00:00:00Z,2025-01-01T00:00:01Z,1,ACEPTADO
$L5,SM-0005,NORMAL,2025-01-01T00:00:00Z,,3,SIN_CONFIRMAR
$X6,SM-0006,NORMAL,2025-01-01T00:00:00Z,,3,SIN_CONFIRMAR
$X7,SM-9999,NORMAL,2025-01-01T00:00:00Z,2025-01-01T00:00:01Z,1,RECHAZADO
$R1,CUAD-01,FUSIBLE_PRIMARIO_FUNDIDO,2025-01-01T00:00:00Z,2025-01-01T00:00:01Z,1,ACEPTADO
$L1,SM-0001,NORMAL,2025-01-01T00:00:00Z,2025-01-01T00:00:05Z,2,DUPLICADO
CSV
cat > "$SALIDAS/prueba/eventos.csv" <<CSV
instante,evento,detalle
$(date -u +%Y-%m-%dT%H:%M:%S.000Z),FALLA,processing-10001
CSV

cat > "$TMP/sala.env" <<ENV
IP_BROKER=127.0.0.1
IP_MONOLITO=127.0.0.1
DIR_LOGS=$TMP/logs
DIR_SALIDAS=$SALIDAS
ENV
export SALA_ENV="$TMP/sala.env"
export METRICAS_PSQL="docker exec -i $NOMBRE psql -U smartgrid -d smartgrid -X -q -v ON_ERROR_STOP=1"

bash "$AQUI/../metricas-corrida.sh" --objetivo=monolito --corrida=prueba --descartar=0 --recuperacion-seg=50 >/dev/null

esperado() {   # métrica valor
  local real
  real="$(awk -F, -v m="$1" '$1 == m {print $2}' "$SALIDAS/prueba/metricas/conciliacion.csv")"
  if [ "$real" = "$2" ]; then printf '  ok   %s = %s\n' "$1" "$2"; else printf '  FALLA %s: esperado %s, obtenido %s\n' "$1" "$2" "$real"; FALLOS=$((FALLOS + 1)); fi
}
FALLOS=0
esperado filas_registro 9
esperado ids_distintos 8
esperado filas_repetidas 1
esperado aceptados 4
esperado duplicados 2
esperado rechazados 1
esperado SIN_CONFIRMAR 2
esperado en_bd 9
esperado faltantes 1
esperado sin_confirmar_en_bd 1
esperado sin_confirmar_ausentes 1
esperado en_bd_no_emitidos 4
esperado rechazados_en_bd 0
esperado criticos_emitidos 2
esperado criticos_registrados 1
esperado criticos_repetidos 0
r="$SALIDAS/prueba/metricas/retenidos.csv"
[ "$(awk -F, 'NR == 2 {print $2}' "$r")" = "3" ] && echo "  ok   lecturas_retenidas = 3" || { echo "  FALLA lecturas_retenidas"; FALLOS=$((FALLOS + 1)); }
tras="$(awk -F, 'NR == 2 {print $3}' "$r")"
awk -v t="$tras" 'BEGIN { exit !(t >= 49 && t <= 60) }' && echo "  ok   lecturas registradas $tras s después de la recuperación"   || { echo "  FALLA tiempo de registro de lo retenido: $tras"; FALLOS=$((FALLOS + 1)); }
for f in throughput.csv latencia.csv latencia-por-segundo.csv latencia-histograma.csv resumen.csv resumen.txt recuperacion.csv; do
  [ -s "$SALIDAS/prueba/metricas/$f" ] && printf '  ok   se generó %s\n' "$f" || { printf '  FALLA falta %s\n' "$f"; FALLOS=$((FALLOS + 1)); }
done
p95="$(awk -F, 'NR == 2 {print $3}' "$SALIDAS/prueba/metricas/latencia.csv")"
awk -v p="$p95" 'BEGIN { exit !(p >= 200 && p <= 200000) }' && printf '  ok   latencia p95 = %s ms\n' "$p95" \
  || { printf '  FALLA latencia p95 inesperada: %s\n' "$p95"; FALLOS=$((FALLOS + 1)); }
# el histograma tiene 13 rangos y sus conteos suman las muestras de latencia.csv
h="$SALIDAS/prueba/metricas/latencia-histograma.csv"
[ "$(awk 'END {print NR - 1}' "$h")" = "13" ] && echo "  ok   histograma con 13 rangos" || { echo "  FALLA rangos del histograma"; FALLOS=$((FALLOS + 1)); }
[ "$(awk -F, 'NR > 1 {s += $3} END {print s}' "$h")" = "$(awk -F, 'NR == 2 {print $1}' "$SALIDAS/prueba/metricas/latencia.csv")" ] \
  && echo "  ok   histograma suma las muestras de latencia.csv" || { echo "  FALLA suma del histograma"; FALLOS=$((FALLOS + 1)); }
# latencia por segundo: una fila por segundo de throughput.csv y la misma cantidad de lecturas
[ "$(awk 'END {print NR}' "$SALIDAS/prueba/metricas/latencia-por-segundo.csv")" = "$(awk 'END {print NR}' "$SALIDAS/prueba/metricas/throughput.csv")" ] \
  && echo "  ok   latencia por segundo con los mismos segundos que throughput.csv" || { echo "  FALLA segundos de latencia-por-segundo.csv"; FALLOS=$((FALLOS + 1)); }
[ "$(awk -F, '$1 == "perdidas" {print $2}' "$SALIDAS/prueba/metricas/resumen.csv")" = "2" ] \
  && echo "  ok   perdidas = 2 (1 faltante + 1 sin confirmar ausente)" || { echo "  FALLA perdidas"; FALLOS=$((FALLOS + 1)); }

echo
if [ "$FALLOS" -eq 0 ]; then echo "Todas las pruebas pasaron"; exit 0; fi
echo "$FALLOS prueba(s) fallaron"; exit 1
