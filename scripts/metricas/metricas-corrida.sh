#!/usr/bin/env bash
# Métricas y conciliación de UNA corrida: lee la base del backend y la salida del simulador y genera un CSV y un resumen.
# Uso: scripts/metricas/metricas-corrida.sh --objetivo=monolito|distribuido --corrida=NOMBRE [opciones]
#   --registro=ARCHIVO     registro-emitidos.csv del simulador (por defecto DIR_SALIDAS/NOMBRE/registro-emitidos.csv)
#   --eventos=ARCHIVO      eventos de la corrida (instante,evento,detalle; FALLA marca la caída; por defecto
#                          DIR_SALIDAS/NOMBRE/eventos.csv si existe)
#   --descartar=60         segundos iniciales que se descartan (calentamiento), contados desde el primer dato persistido
#   --umbral=0.9           fracción del throughput previo con la que se considera recuperado el sistema
#   --recuperacion-seg=N   (P3) segundos, desde la primera emisión, en que vuelve la red: mide cuánto tarda en registrarse lo
#                          retenido (lecturas emitidas antes y persistidas después, y reportes de campo)
#   --salida=DIR           carpeta de resultados (por defecto DIR_SALIDAS/NOMBRE/metricas)
#
# Genera: throughput.csv (por segundo de persistido_en), recepcion.csv (por segundo de recibido_en), latencia.csv (p50/p95/p99 de
# persistido_en − emitido_en), latencia-por-segundo.csv (los mismos percentiles por segundo de persistido_en, con el
# calentamiento incluido para poder graficarlo), latencia-histograma.csv (cuántas lecturas caen en cada rango de latencia, sin
# el calentamiento), conciliacion.csv (incluye los eventos críticos registrados una vez), retenidos.csv (si se da
# --recuperacion-seg), recuperacion.csv (si hay evento FALLA), resumen.csv y resumen.txt.

source "$(dirname "${BASH_SOURCE[0]}")/lib-metricas.sh"
set -euo pipefail
cargar_env
objetivo=""; corrida=""; registro=""; eventos=""; descartar=60; umbral=0.9; salida=""; recuperacion_seg=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --objetivo=*) objetivo="${1#*=}" ;;
    --corrida=*) corrida="${1#*=}" ;;
    --registro=*) registro="${1#*=}" ;;
    --eventos=*) eventos="${1#*=}" ;;
    --descartar=*) descartar="${1#*=}" ;;
    --umbral=*) umbral="${1#*=}" ;;
    --salida=*) salida="${1#*=}" ;;
    --recuperacion-seg=*) recuperacion_seg="${1#*=}" ;;
    -h|--help|--ayuda) sed -n '2,/^$/p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) fallar "Opción desconocida: $1 (use --help)" ;;
  esac
  shift
done
[ -n "$objetivo" ] && [ -n "$corrida" ] || fallar "Faltan --objetivo y --corrida"
base="$(dir_corrida "$corrida")"
registro="${registro:-$base/registro-emitidos.csv}"
if [ -z "$eventos" ] && [ -f "$base/eventos.csv" ]; then eventos="$base/eventos.csv"; fi
salida="${salida:-$base/metricas}"
[ -f "$registro" ] || fallar "No existe el registro de emitidos: $registro"
mkdir -p "$salida"
bd_conexion "$objetivo"

info "Métricas de $corrida ($objetivo) → $salida"

# 0. persistido_en lo llena la base (DEFAULT clock_timestamp()) igual en los dos backends: se comprueba que no falte
psql_bd -A -t -F, -c "SELECT count(*), count(persistido_en), count(*) FILTER (WHERE persistido_en < emitido_en) FROM operacion.lectura" \
  > "$salida/.verificacion.txt"
IFS=, read -r filas con_persistido negativas < "$salida/.verificacion.txt"
[ "${filas:-0}" -gt 0 ] || fallar "operacion.lectura está vacía: no hay datos de la corrida (¿se limpió la base antes de tiempo?)"
[ "$filas" = "$con_persistido" ] || fallar "Hay $((filas - con_persistido)) lecturas sin persistido_en"
[ "$negativas" -eq 0 ] || aviso "$negativas lecturas con persistido_en < emitido_en: relojes desfasados entre el simulador y la base"

# Desfase del reloj de la base respecto del simulador (config.env, medido al empezar la corrida): se resta de toda latencia
# de procesamiento (persistido_en lo pone la base y emitido_en el simulador). Sin el dato (corridas anteriores) se usa 0.
desfase_ms=""
if [ -f "$base/config.env" ]; then desfase_ms="$(sed -n 's/^DESFASE_BD_MS=//p' "$base/config.env" | tail -1)"; fi
case "$desfase_ms" in ""|*[!0-9.-]*) desfase_ms=0; aviso "Sin DESFASE_BD_MS en config.env: la latencia no se corrige por el reloj" ;;
  *) info "Latencia corregida por el desfase del reloj de la base respecto del simulador: $desfase_ms ms" ;; esac

# Calentamiento efectivo de la latencia: si la corrida dura menos que --descartar (P2 con --velocidad=0 dura segundos), se
# usa toda la corrida, igual que el throughput en analizar.py; si no, latencia.csv y el histograma quedarían vacíos.
duracion_bd="$(psql_bd -c "COPY (SELECT coalesce(floor(extract(epoch FROM max(persistido_en) - min(persistido_en))), 0)::int
                                  FROM operacion.lectura) TO STDOUT")"
descartar_lat="$descartar"
if [ "${duracion_bd:-0}" -le "$descartar" ]; then
  aviso "La corrida duró ${duracion_bd} s en la base, menos que --descartar=${descartar}: la latencia usa toda la corrida"
  descartar_lat=0
fi

# 1. throughput por segundo (persistido_en)
psql_bd -c "COPY (
    SELECT to_char(date_trunc('second', persistido_en), 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') AS segundo, count(*) AS n
      FROM operacion.lectura GROUP BY 1 ORDER BY 1) TO STDOUT WITH (FORMAT csv, HEADER true)" > "$salida/throughput.csv"

# 1b. recepción por segundo (recibido_en): en el distribuido es el instante en que Ingestion aceptó el lote
psql_bd -c "COPY (
    SELECT to_char(date_trunc('second', recibido_en), 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') AS segundo, count(*) AS n
      FROM operacion.lectura GROUP BY 1 ORDER BY 1) TO STDOUT WITH (FORMAT csv, HEADER true)" > "$salida/recepcion.csv"

# 2. latencia de procesamiento (persistido_en − emitido_en), sin los primeros $descartar_lat s
psql_bd -c "COPY (
    WITH t0 AS (SELECT min(persistido_en) AS t FROM operacion.lectura),
         m AS (SELECT extract(epoch FROM (persistido_en - emitido_en)) * 1000 - $desfase_ms AS ms
                 FROM operacion.lectura, t0
                WHERE persistido_en >= t0.t + make_interval(secs => $descartar_lat))
    SELECT count(*) AS n,
           round(percentile_cont(0.50) WITHIN GROUP (ORDER BY ms)::numeric, 1) AS p50_ms,
           round(percentile_cont(0.95) WITHIN GROUP (ORDER BY ms)::numeric, 1) AS p95_ms,
           round(percentile_cont(0.99) WITHIN GROUP (ORDER BY ms)::numeric, 1) AS p99_ms,
           round(max(ms)::numeric, 1) AS max_ms, round(avg(ms)::numeric, 1) AS media_ms FROM m
    ) TO STDOUT WITH (FORMAT csv, HEADER true)" > "$salida/latencia.csv"

# 2b. latencia por segundo de persistido_en (todas las lecturas; el calentamiento se distingue en la gráfica por su instante)
psql_bd -c "COPY (
    SELECT to_char(date_trunc('second', persistido_en), 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') AS segundo, count(*) AS n,
           round(percentile_cont(0.50) WITHIN GROUP (ORDER BY ms)::numeric, 1) AS p50_ms,
           round(percentile_cont(0.95) WITHIN GROUP (ORDER BY ms)::numeric, 1) AS p95_ms,
           round(percentile_cont(0.99) WITHIN GROUP (ORDER BY ms)::numeric, 1) AS p99_ms,
           round(max(ms)::numeric, 1) AS max_ms
      FROM (SELECT persistido_en, extract(epoch FROM (persistido_en - emitido_en)) * 1000 - $desfase_ms AS ms FROM operacion.lectura) l
     GROUP BY 1 ORDER BY 1) TO STDOUT WITH (FORMAT csv, HEADER true)" > "$salida/latencia-por-segundo.csv"

# 2c. histograma de latencia, sin los primeros $descartar_lat s (para la distribución y la curva acumulada). Rangos [desde, hasta)
#     en ms; el último no tiene tope. Las latencias negativas (relojes desfasados) no entran, ya se avisó arriba.
psql_bd -c "COPY (
    WITH t0 AS (SELECT min(persistido_en) AS t FROM operacion.lectura),
         m AS (SELECT extract(epoch FROM (persistido_en - emitido_en)) * 1000 - $desfase_ms AS ms
                 FROM operacion.lectura, t0
                WHERE persistido_en >= t0.t + make_interval(secs => $descartar_lat)),
         e AS (SELECT ARRAY[0, 10, 25, 50, 100, 250, 500, 1000, 2500, 5000, 10000, 30000, 60000]::float8[] AS b)
    SELECT e.b[i]::bigint AS desde_ms,
           CASE WHEN i < array_length(e.b, 1) THEN e.b[i + 1]::bigint END AS hasta_ms,
           count(m.ms) AS n
      FROM e CROSS JOIN generate_subscripts(e.b, 1) AS i
      LEFT JOIN m ON width_bucket(m.ms, e.b) = i
     GROUP BY i, e.b ORDER BY i) TO STDOUT WITH (FORMAT csv, HEADER true)" > "$salida/latencia-histograma.csv"

# 3. conciliación: registro-emitidos.csv contra operacion.lectura y operacion.evento
{
  cat <<'SQL'
CREATE TEMP TABLE emitidos (id uuid, dispositivo text, codigo text, emitido_en timestamptz,
                            confirmado_en text, intentos int, resultado text);
COPY emitidos FROM STDIN WITH (FORMAT csv, HEADER true);
SQL
  cat "$registro"
  printf '\\.\n'
  cat <<'SQL'
CREATE TEMP TABLE en_bd AS
    SELECT datagrama_id AS id FROM operacion.lectura
    UNION SELECT evento_id FROM operacion.evento WHERE origen = 'REPORTE_CAMPO';
CREATE INDEX ON en_bd (id);
CREATE TEMP TABLE por_id AS
    SELECT id, bool_or(resultado IN ('ACEPTADO', 'DUPLICADO')) AS confirmado,
           bool_and(resultado = 'SIN_CONFIRMAR') AS sin_confirmar,
           bool_or(resultado = 'RECHAZADO') AS rechazado
      FROM emitidos GROUP BY id;
COPY (
    SELECT 'filas_registro' AS metrica, count(*) AS valor FROM emitidos
    UNION ALL SELECT 'ids_distintos', count(*) FROM por_id
    UNION ALL SELECT 'filas_repetidas', (SELECT count(*) FROM emitidos) - (SELECT count(*) FROM por_id)
    UNION ALL SELECT 'aceptados', count(*) FROM emitidos WHERE resultado = 'ACEPTADO'
    UNION ALL SELECT 'duplicados', count(*) FROM emitidos WHERE resultado = 'DUPLICADO'
    UNION ALL SELECT 'rechazados', count(*) FROM emitidos WHERE resultado = 'RECHAZADO'
    UNION ALL SELECT 'SIN_CONFIRMAR', count(*) FROM emitidos WHERE resultado = 'SIN_CONFIRMAR'
    UNION ALL SELECT 'en_bd', count(*) FROM en_bd
    UNION ALL SELECT 'faltantes', count(*) FROM por_id p
        WHERE p.confirmado AND NOT EXISTS (SELECT 1 FROM en_bd b WHERE b.id = p.id)
    UNION ALL SELECT 'sin_confirmar_en_bd', count(*) FROM por_id p
        WHERE p.sin_confirmar AND EXISTS (SELECT 1 FROM en_bd b WHERE b.id = p.id)
    UNION ALL SELECT 'sin_confirmar_ausentes', count(*) FROM por_id p
        WHERE p.sin_confirmar AND NOT EXISTS (SELECT 1 FROM en_bd b WHERE b.id = p.id)
    UNION ALL SELECT 'en_bd_no_emitidos', count(*) FROM en_bd b
        WHERE NOT EXISTS (SELECT 1 FROM por_id p WHERE p.id = b.id)
    UNION ALL SELECT 'rechazados_en_bd', count(*) FROM por_id p
        WHERE p.rechazado AND EXISTS (SELECT 1 FROM en_bd b WHERE b.id = p.id)
    UNION ALL SELECT 'criticos_emitidos', count(DISTINCT id) FROM emitidos WHERE codigo IN ('LAST_GASP', 'TAMPER_ALARM')
    UNION ALL SELECT 'criticos_registrados', count(DISTINCT e.id) FROM emitidos e
        JOIN operacion.evento v ON v.evento_id = e.id WHERE e.codigo IN ('LAST_GASP', 'TAMPER_ALARM')
    UNION ALL SELECT 'criticos_repetidos', coalesce(sum(n - 1), 0) FROM
        (SELECT count(*) AS n FROM operacion.evento v JOIN emitidos e ON v.evento_id = e.id
          WHERE e.codigo IN ('LAST_GASP', 'TAMPER_ALARM') GROUP BY v.evento_id HAVING count(*) > 1) r
) TO STDOUT WITH (FORMAT csv, HEADER true);
SQL
} | psql_bd > "$salida/conciliacion.csv"

# 3b. P3: cuánto tarda en registrarse lo retenido por un corte de red tras la recuperación
if [ -n "$recuperacion_seg" ]; then
  psql_bd -c "COPY (
      WITH r AS (SELECT min(emitido_en) + make_interval(secs => $recuperacion_seg) AS rec FROM operacion.lectura)
      SELECT to_char((SELECT rec FROM r), 'YYYY-MM-DD\"T\"HH24:MI:SS.MS\"Z\"') AS recuperacion_en,
             (SELECT count(*) FROM operacion.lectura, r WHERE emitido_en < r.rec - interval '2 seconds' AND persistido_en >= r.rec)
                 AS lecturas_retenidas,
             (SELECT round(extract(epoch FROM (max(persistido_en) - r.rec))::numeric, 3) FROM operacion.lectura, r
               WHERE emitido_en < r.rec - interval '2 seconds' AND persistido_en >= r.rec GROUP BY r.rec) AS lecturas_registradas_tras_s,
             (SELECT count(*) FROM operacion.evento, r WHERE origen = 'REPORTE_CAMPO' AND registrado_en >= r.rec) AS reportes_retenidos,
             (SELECT round(extract(epoch FROM (max(registrado_en) - r.rec))::numeric, 3) FROM operacion.evento, r
               WHERE origen = 'REPORTE_CAMPO' AND registrado_en >= r.rec GROUP BY r.rec) AS reportes_registrados_tras_s
      ) TO STDOUT WITH (FORMAT csv, HEADER true)" > "$salida/retenidos.csv"
fi

# 4. resumen, recuperación y comparación con el registro
args=(--recepcion "$salida/recepcion.csv" --throughput "$salida/throughput.csv" --latencia "$salida/latencia.csv" --conciliacion "$salida/conciliacion.csv"
      --descartar "$descartar" --umbral "$umbral" --salida "$salida" --corrida "$corrida" --objetivo "$objetivo")
if [ -n "$eventos" ] && [ -f "$eventos" ]; then args+=(--eventos "$eventos"); fi
if [ -f "$base/config.env" ]; then args+=(--config "$base/config.env"); fi
if [ -n "$recuperacion_seg" ]; then args+=(--retenidos "$salida/retenidos.csv"); fi
"$PYTHON" "$METRICAS_DIR/analizar.py" "${args[@]}"
rm -f "$salida/.verificacion.txt"
info "Listo: $salida/resumen.txt"
