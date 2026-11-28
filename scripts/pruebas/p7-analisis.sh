#!/usr/bin/env bash
# P7 Análisis anual (R7, escenario E5): lanza el análisis en el monolito y/o en el distribuido, espera a que termine, verifica las
# 960 filas contra data/balance_mensual_referencia.csv y los críticos, y registra la duración. PROPUESTA pendiente de que la
# valide quien define P7 (docs/plan-experimental.md): este script solo deja la herramienta lista.
# Uso: scripts/pruebas/p7-analisis.sh [--impl=mono|dist|ambas] [--workers=N] [opciones]
#
# NO arranca ni reinicia nada ni hace la precarga: antes hay que tener el año cargado (docs/monolito.md; para el distribuido,
# scripts/sala/precarga-distribuido.sh) y los nodos corriendo. Con --impl=dist, ARRANQUE los N workers (WORKERS_USADOS=N en
# sala.env y scripts/sala/worker.sh en cada máquina) antes de correr; --workers=N solo nombra la configuración y avisa si el
# análisis informa otro número. La precarga se mide y se reporta aparte (ADR 0012).
# Opciones: --impl (por defecto ambas), --workers=N (1), --repeticiones=3, --rep-desde=1, --espera=S (21600), --sobrescribir
# Entorno: USUARIO_R7 (analista) y CLAVE_R7 (analista-dev): usuario con rol ANALISTA_PERDIDAS (HTTP Basic, uso ocasional).
# Resultado: DIR_SALIDAS/<impl>-p7-w<N>-r<n>/ (config.env, estado.json, balance.json, criticos.json, verificacion.txt) y
#   DIR_SALIDAS/p7/corridas-p7.csv y promedios-p7.csv (aceleración T(1)/T(N) y eficiencia).

source "$(dirname "${BASH_SOURCE[0]}")/lib-p.sh"
set -euo pipefail
cargar_env
leer_opciones_prueba "$@"
workers=1
espera=21600
for o in "${OPCIONES_PROPIAS[@]+"${OPCIONES_PROPIAS[@]}"}"; do
  case "$o" in
    --workers=*) workers="${o#*=}" ;;
    --espera=*) espera="${o#*=}" ;;
    *) fallar "Opción desconocida: $o" ;;
  esac
done
usuario="${USUARIO_R7:-analista}"; clave="${CLAVE_R7:-analista-dev}"
referencia="$REPO_DIR/data/balance_mensual_referencia.csv"
resumen="$DIR_SALIDAS/p7/corridas-p7.csv"
mkdir -p "$DIR_SALIDAS/p7"
[ -f "$resumen" ] || echo "corrida,impl,trabajadores,lecturas,duracion_s,estado,verificacion" > "$resumen"

json() {   # archivo expresión-python-sobre-d  → valor ('' si es null)
  "$PYTHON" -c "import json,sys; d=json.load(open(sys.argv[1], encoding='utf-8')); v=eval(sys.argv[2]); print('' if v is None else v)" "$1" "$2"
}

for impl in $IMPLS; do
  if [ "$impl" = "mono" ]; then
    base="http://${IP_MONOLITO:?falta IP_MONOLITO en sala.env}:$PUERTO_HTTP_MONOLITO"; n_config=1
  else
    base="http://${IP_COD:?falta IP_COD en sala.env}:$PUERTO_HTTP_COD"; n_config="$workers"
  fi
  for rep in $(repeticiones); do
    corrida="$(nombre_corrida "$impl" p7 "w$n_config" "$rep")"
    dir="$DIR_SALIDAS/$corrida"
    if [ -e "$dir" ] && ! printf '%s\n' "${EXTRA_CORRIDA[@]+"${EXTRA_CORRIDA[@]}"}" | grep -qx -- '--sobrescribir'; then
      fallar "Ya existe $dir (use --sobrescribir)"
    fi
    rm -rf "$dir"; mkdir -p "$dir"
    info "P7 $corrida contra $base"

    respuesta="$(curl -sS -u "$usuario:$clave" -X POST -H 'Accept: application/json' -w '\n%{http_code}' "$base/api/v1/analisis")"
    codigo="${respuesta##*$'\n'}"; cuerpo="${respuesta%$'\n'*}"
    [ "$codigo" = "202" ] || fallar "No se pudo lanzar el análisis ($codigo): $cuerpo"
    id="$(printf '%s' "$cuerpo" | "$PYTHON" -c "import json,sys; print(json.load(sys.stdin)['ejecucionId'])")"

    t0=$SECONDS
    while :; do
      curl -sS -u "$usuario:$clave" -H 'Accept: application/json' "$base/api/v1/analisis/$id" > "$dir/estado.json"
      estado="$(json "$dir/estado.json" "d['estado']")"
      [ "$estado" != "EN_CURSO" ] && break
      [ $((SECONDS - t0)) -lt "$espera" ] || fallar "El análisis $id no terminó en ${espera}s"
      sleep 5
    done

    verificacion="NO_APLICA"
    if [ "$estado" = "COMPLETADA" ]; then
      curl -sS -u "$usuario:$clave" "$base/api/v1/analisis/$id/balance?nivel=transformador" > "$dir/balance.json"
      curl -sS -u "$usuario:$clave" "$base/api/v1/analisis/$id/criticos" > "$dir/criticos.json"
      if "$PYTHON" "$PRUEBAS_DIR/verificar_r7.py" --balance "$dir/balance.json" --criticos "$dir/criticos.json" \
           --referencia "$referencia" > "$dir/verificacion.txt" 2>&1; then
        verificacion="OK"
      else
        verificacion="DIFERENCIAS"; aviso "El resultado de $corrida NO coincide con la referencia: ver $dir/verificacion.txt"
      fi
    else
      aviso "El análisis terminó en estado $estado: $(json "$dir/estado.json" "d['error']")"
    fi

    trabajadores="$(json "$dir/estado.json" "d['trabajadores']")"
    if [ "$impl" = "dist" ] && [ "$trabajadores" != "$workers" ]; then
      aviso "Se pidió --workers=$workers pero el análisis informa $trabajadores trabajador(es) que entregaron resultados"
    fi
    {
      echo "corrida=$corrida"; echo "impl=$impl"; echo "ejecucion_id=$id"; echo "url=$base"
      echo "workers_pedidos=$workers"; echo "trabajadores_informados=$trabajadores"
      echo "commit=$(git -C "$REPO_DIR" rev-parse HEAD 2>/dev/null || echo desconocido)"
      echo "fecha_utc=$(instante_utc)"
    } > "$dir/config.env"
    echo "$corrida,$impl,$trabajadores,$(json "$dir/estado.json" "d['lecturas']"),$(json "$dir/estado.json" "d['duracionSegundos']"),$estado,$verificacion" >> "$resumen"
    info "P7 $corrida: $estado, $(json "$dir/estado.json" "d['duracionSegundos']") s, verificación $verificacion"
  done
done

"$PYTHON" "$PRUEBAS_DIR/agregar_p7.py" "$resumen" "$DIR_SALIDAS/p7/promedios-p7.csv" || aviso "No se pudieron agregar los resultados de P7"
info "P7 terminada: $DIR_SALIDAS/p7/"
