#!/usr/bin/env bash
# UNA corrida de una prueba: limpia los datos de tiempo real, deja el sistema con la configuración pedida, registra la
# configuración (instancias de cada nodo y commit), corre el simulador con --semilla=42 por Ice, y al final concilia y calcula
# las métricas. Lo usan los scripts p1 a p6; también sirve para correr una a mano.
# Uso: scripts/pruebas/corrida.sh --impl=mono|dist --prueba=p1 --config=k50 --rep=1 [opciones]
#
#   --k=N --velocidad=V --intervalo=30 --duracion=S   parámetros del simulador (por defecto 1, 1, 30 y 600)
#   --escenario=NOMBRE                escenario del simulador (corte-red, corte-terminal, ...)
#   --evento=TIPO@seg[:arg][+dur]     evento del simulador (se puede repetir)
#   --sim=ARG                         cualquier otro argumento del simulador (se puede repetir)
#   --processing=N --ingestion=M      instancias del distribuido (por defecto 2 y 1, la configuración de referencia)
#   --cliente-e3                      corre el cliente de los 30 operadores (P5) y resume la latencia de notificación
#   --matar=ROL[:INSTANCIA]@SEG       SIGKILL a ese nodo SEG segundos después de empezar a emitir (P4); ROL: monolito|processing
#   --reiniciar-tras=SEG              reinicia el nodo caído SEG segundos después (por defecto el monolito, 30)
#   --recuperacion-seg=N              (P3) segundo, desde la primera emisión, en que vuelve la red
#   --espera-final=SEG                espera del simulador a las confirmaciones al terminar (por defecto 120)
#   --descartar=60 --sobrescribir     segundos de calentamiento; reemplazar una corrida existente
#
# Resultado: DIR_SALIDAS/<impl>-<prueba>-<config>-r<n>/ con config.env, eventos.csv, registro-emitidos.csv, metricas/, recursos/
# y (P5) e3/. Una línea por corrida se agrega a DIR_SALIDAS/corridas.csv.

source "$(dirname "${BASH_SOURCE[0]}")/lib-pruebas.sh"
set -euo pipefail
cargar_env
impl=""; prueba=""; config=""; rep=1
k=1; velocidad=1; intervalo=30; duracion=600; escenario=""; eventos_sim=(); extra_sim=()
nproc=2; ning=1; cliente=0; matar=""; reiniciar_tras=""; recuperacion_seg=""; espera_final=120; descartar=60; sobrescribir=0
while [ "$#" -gt 0 ]; do
  case "$1" in
    --impl=*) impl="${1#*=}" ;; --prueba=*) prueba="${1#*=}" ;; --config=*) config="${1#*=}" ;; --rep=*) rep="${1#*=}" ;;
    --k=*) k="${1#*=}" ;; --velocidad=*) velocidad="${1#*=}" ;; --intervalo=*) intervalo="${1#*=}" ;;
    --duracion=*) duracion="${1#*=}" ;; --escenario=*) escenario="${1#*=}" ;;
    --evento=*) eventos_sim+=("$1") ;; --sim=*) extra_sim+=("${1#*=}") ;;
    --processing=*) nproc="${1#*=}" ;; --ingestion=*) ning="${1#*=}" ;;
    --cliente-e3) cliente=1 ;; --matar=*) matar="${1#*=}" ;; --reiniciar-tras=*) reiniciar_tras="${1#*=}" ;;
    --recuperacion-seg=*) recuperacion_seg="${1#*=}" ;; --espera-final=*) espera_final="${1#*=}" ;;
    --descartar=*) descartar="${1#*=}" ;; --sobrescribir) sobrescribir=1 ;;
    -h|--help|--ayuda) sed -n '2,/^$/p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) fallar "Opción desconocida: $1 (use --help)" ;;
  esac
  shift
done
case "$impl" in mono|dist) ;; *) fallar "--impl debe ser mono o dist" ;; esac
[ -n "$prueba" ] && [ -n "$config" ] || fallar "Faltan --prueba y --config"
objetivo="$(objetivo_de "$impl")"
corrida="$(nombre_corrida "$impl" "$prueba" "$config" "$rep")"
base="$DIR_SALIDAS/$corrida"
if [ -e "$base" ]; then
  [ "$sobrescribir" = "1" ] || fallar "Ya existe $base (use --sobrescribir o cambie la repetición)"
  rm -rf "$base"
fi
mkdir -p "$base"
[ "$impl" = "mono" ] && { nproc=0; ning=0; }
info "===== Corrida $corrida ($objetivo; k=$k, velocidad=$velocidad, duración=$duracion s) ====="

# 1. sistema limpio y con la configuración pedida
construir_todo "$impl"
reiniciar_sistema "$impl" "$nproc" "$ning"

# 2. configuración de la corrida
escribir_config "$base/config.env" "$impl" "$nproc" "$ning" \
  "CORRIDA=$corrida" "IMPLEMENTACION=$objetivo" "PRUEBA=$prueba" "CONFIG=$config" "REPETICION=$rep" "SEMILLA=$SEMILLA" \
  "K=$k" "VELOCIDAD=$velocidad" "INTERVALO=$intervalo" "DURACION=$duracion" "ESCENARIO=$escenario" \
  "DESCARTAR_S=$descartar" "TRANSPORTE=ice" "ESPERA_FINAL_S=$espera_final"
marcar_evento "$base/eventos.csv" CONFIGURADO "$corrida"

# 3. recursos y cliente de los operadores
pids_fondo=()
limpiar() {
  local p
  for p in "${pids_fondo[@]:-}"; do [ -n "$p" ] && kill "$p" 2>/dev/null || true; done
  detener_recursos "$impl" "$corrida" || true
}
trap limpiar EXIT
iniciar_recursos "$impl" "$corrida"
cliente_pid=""
if [ "$cliente" = "1" ]; then
  rm -f "$base/listo-e3"
  SALTAR_BUILD=1 "$REPO_DIR/scripts/sala/cliente-e3.sh" --objetivo="$objetivo" --corrida="$corrida" --listo="$base/listo-e3" \
    > "$DIR_LOGS/cliente-e3-$corrida.log" 2>&1 &
  cliente_pid=$!
  pids_fondo+=("$cliente_pid")
  for _ in $(seq 1 90); do [ -f "$base/listo-e3" ] && break; kill -0 "$cliente_pid" 2>/dev/null || fallar "El cliente de operadores terminó (ver $DIR_LOGS/cliente-e3-$corrida.log)"; sleep 1; done
  [ -f "$base/listo-e3" ] || fallar "Los operadores no recibieron su línea base en 90 s"
  info "Cliente de los 30 operadores listo"
fi

# 4. simulador y, si se pide, la caída del nodo
sim_args=("--semilla=$SEMILLA" "--k=$k" "--velocidad=$velocidad" "--intervalo=$intervalo" "--duracion=$duracion"
          "--espera-final=$espera_final")
[ -n "$escenario" ] && sim_args+=("--escenario=$escenario")
[ "${#eventos_sim[@]}" -gt 0 ] && sim_args+=("${eventos_sim[@]}")
[ "${#extra_sim[@]}" -gt 0 ] && sim_args+=("${extra_sim[@]}")

matar_pid=""
if [ -n "$matar" ]; then
  rol="${matar%%[:@]*}"; resto="${matar#"$rol"}"; inst=""
  case "$resto" in :*) inst="${resto#:}"; inst="${inst%%@*}" ;; esac
  seg="${matar##*@}"
  # los segundos de la falla son de la corrida simulada: con velocidad v pasan en seg/v segundos reales
  real="$(awk -v s="$seg" -v v="$velocidad" 'BEGIN { printf "%d", (v > 0 ? s / v : s) }')"
  [ -z "$reiniciar_tras" ] && [ "$rol" = "monolito" ] && reiniciar_tras=30
  "$PRUEBAS_DIR/matar.sh" --rol="$rol" ${inst:+--instancia="$inst"} --en="$real" --ref="$base/registro-emitidos.csv" \
    --evento-archivo="$base/eventos.csv" ${reiniciar_tras:+--reiniciar-tras="$reiniciar_tras"} \
    > "$DIR_LOGS/matar-$corrida.log" 2>&1 &
  matar_pid=$!
  pids_fondo+=("$matar_pid")
fi

marcar_evento "$base/eventos.csv" INICIO_SIMULADOR "$corrida"
set +e
INGESTION_USADAS="$([ "$impl" = "dist" ] && echo "$ning")" SALTAR_BUILD=1 \
  "$REPO_DIR/scripts/sala/simulador.sh" --objetivo="$objetivo" --corrida="$corrida" -- "${sim_args[@]}"
codigo_sim=$?
set -e
marcar_evento "$base/eventos.csv" FIN_SIMULADOR "codigo=$codigo_sim"
[ -n "$matar_pid" ] && { wait "$matar_pid" || aviso "matar.sh terminó con error (ver $DIR_LOGS/matar-$corrida.log)"; }
[ "$codigo_sim" -eq 0 ] || aviso "El simulador terminó con código $codigo_sim"

# 5. drenado, cierre de los clientes y recursos
# tras matar un nodo Kafka tarda en reasignar sus particiones (session.timeout 45 s): esperar más antes de dar por drenado
[ -n "$matar" ] && export DRENADO_ESTABLE_S=75
esperar_drenado "$objetivo"
if [ -n "$cliente_pid" ]; then
  kill -TERM "$cliente_pid" 2>/dev/null || true
  wait "$cliente_pid" 2>/dev/null || true
fi
detener_recursos "$impl" "$corrida"
trap - EXIT
[ -f "$base/config.env" ] && echo "COMMIT_FINAL=$(git -C "$REPO_DIR" rev-parse HEAD)" >> "$base/config.env"

# 6. métricas y conciliación
metricas_args=(--objetivo="$objetivo" --corrida="$corrida" --descartar="$descartar" --eventos="$base/eventos.csv")
[ -n "$recuperacion_seg" ] && metricas_args+=(--recuperacion-seg="$recuperacion_seg")
"$REPO_DIR/scripts/metricas/metricas-corrida.sh" "${metricas_args[@]}" | tee "$base/metricas.log" | grep -E "throughput_medio|latencia_p9|perdidas|recuperacion" || true

# 7. P5: aciertos por zona con los cambios que registró la base
if [ "$cliente" = "1" ]; then
  bd_conexion "$objetivo"
  psql_bd -c "COPY (SELECT causa_id, tipo_elemento, elemento_id FROM operacion.cambio_estado
                     WHERE tipo_elemento IN ('TRANSFORMADOR', 'CIRCUITO') AND causa_id IS NOT NULL)
              TO STDOUT WITH (FORMAT csv, HEADER true)" > "$base/e3/cambios-esperados.csv"
  "$REPO_DIR/src/cliente-medicion/build/install/cliente-medicion/bin/cliente-medicion" resumen \
    --recepciones="$base/e3/recepciones.csv" --esperados="$base/e3/cambios-esperados.csv" --data="$REPO_DIR/data" \
    --salida="$base/e3" | tee "$base/e3/resumen.log" | grep -E "latencia_p|porcentaje|otras|no_recibidos"
fi

# 8. una línea por corrida
fila="$base/metricas/resumen.csv"
[ -f "$DIR_SALIDAS/corridas.csv" ] || echo "corrida,fin,codigo_simulador" > "$DIR_SALIDAS/corridas.csv"
echo "$corrida,$(instante_utc),$codigo_sim" >> "$DIR_SALIDAS/corridas.csv"
[ -f "$fila" ] && info "Corrida $corrida terminada: $base/metricas/resumen.txt" || aviso "Sin resumen para $corrida"
exit "$codigo_sim"
