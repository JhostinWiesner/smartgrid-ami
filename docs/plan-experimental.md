# Plan experimental

Pruebas P1–P7 que comparan el monolito con la arquitectura distribuida (sección 5.2 del informe); P7 es el análisis anual R7
(Master-Worker) y está al final. Los escenarios de calidad E1–E6 están en
[arquitectura.md](arquitectura.md) §2; la comparación, en §7. Cómo se ejecutan: [pruebas-sala.md](pruebas-sala.md).

## Condiciones comunes
- `--semilla=42` en todas las corridas.
- Nombre de corrida: `<impl>-<prueba>-<config>-r<n>` (p. ej. `mono-p1-k50-r2`, `dist-p4-k50-r1`), con **salida propia**
  (`--salida`, outbox y `registro-emitidos.csv` separados). `impl` es `mono` o `dist`.
- **3 repeticiones** en el diseño; **2** en la ejecución (ver "Ejecución"), salvo que la prueba indique otra cosa.
- Se **descartan los primeros 60 s** de cada corrida (calentamiento) en el throughput y la latencia.
- Se **limpian los datos de tiempo real** antes de cada corrida (`docker/postgres/reiniciar-operacion.sql`, tópicos de Kafka y
  caché de estado en memoria, reiniciando los procesos), de modo que cada corrida parte del mismo estado.
- **Transporte Ice en ambas implementaciones** (el monolito escucha el mismo `TelemetryIngestor`).
- Configuración de referencia del distribuido: **2 instancias de TelemetryProcessing, 1 de Ingestion y 1 broker**. El monolito es
  un proceso con su base; su thread pool de Ice (`Ice.ThreadPool.Server.Size/SizeMax`) queda anotado en cada corrida.
- Cada corrida registra en `config.env` las instancias de cada nodo, la configuración (pools, concurrencia, JVM) y el commit
  (`git rev-parse HEAD`) de cada máquina.

## Pruebas

| Prueba | Escenario | Configuración | Qué se mide | Corridas |
|---|---|---|---|---|
| **P1 Escalones de carga** | E1 | `--k=100` y `--velocidad=1, 10, 30, 60, 100` (carga ofrecida 24 · k · v = 2.400, 24.000, 72.000, 144.000 y 240.000 datagramas/s), 120 s reales por escalón; distribuido en la configuración de referencia | Throughput por segundo, latencia de procesamiento p50/p95/p99, pérdida, tráfico de red y carga de saturación | 2 × 5 escalones × 2 impl. = 20 |
| **P2 Escalado** | E1 | El escalón más alto de P1 (`--k=100 --velocidad=100`, 240.000 datagramas/s, 120 s reales) con el distribuido con 1 y con 2 instancias de processing (Ingestion fija en 1; solo se duplica si se satura antes, y queda anotado). El máximo del monolito sale del escalón v = 100 de P1 | Throughput máximo sostenido de cada configuración, escalado = máx(2) ÷ máx(1) − 1 | 2 × 2 configuraciones del distribuido = 4 |
| **P3 Red inestable** | E2 | Corte de red de 30 s de los macromedidores de T-101, T-102 y T-103, y corte de 30 s del terminal CUAD-03, con señales críticas durante el corte; carga nominal; 150 s | Entrega 100 %, duplicados 0, tiempo desde la recuperación hasta registrar lo retenido | 2 × 2 escenarios × 2 impl. = 8 |
| **P4 Caída de un nodo** | E2, E6 | `--k=100 --velocidad=30` (72.000 datagramas/s, la mitad de la capacidad del monolito), 300 s reales (`--duracion=9000` simulados); a mitad de la corrida, SIGKILL al monolito o a una de las dos instancias de processing; el instante se marca en el archivo de eventos | Pérdida, throughput durante la falla, tiempo de recuperación, recepción aceptando lotes todo el tiempo, Last Gasp/TAMPER emitidos durante la falla registrados una vez | 2 × 2 impl. = 4 |
| **P5 Notificación** | E3 | Cliente de consola con los 30 operadores ([cliente-medicion.md](cliente-medicion.md)); `LAST_GASP` y `TAMPER_ALARM` en las cuatro zonas, con carga nominal (`--k=1 --velocidad=1 --duracion=300`) y con carga alta (`--k=100 --velocidad=30 --duracion=9000`, 300 s reales) | Latencia emisión → recepción p95/p99, 100 % de la zona notificada, 0 de otras zonas | 2 × 2 cargas × 2 impl. = 8 |
| **P6 Nuevo tipo de evento** | E4 | Sin corrida (por tiempo): se cuentan los componentes, archivos y líneas que cambian al agregar un tipo de evento en cada implementación, en una rama aparte | Componentes y líneas modificados, horas | — |

## Ejecución (plan reducido del 2026-11-28)
Por el tiempo disponible: **2 repeticiones** en lugar de 3 (se declara como limitación), P2 solo para el escalado del
distribuido, P6 sin corrida y P7 con una repetición por configuración. Comandos desde la 104m12, en
`~/smartgrid-ami-murillos` (con `IMPL=mono` o `IMPL=dist`; nunca dos a la vez):

```bash
log=/var/tmp/smartgrid-murillos-logs/$IMPL-$(date +%Y%m%dT%H%M).log
nohup bash -c "
  set -e
  scripts/pruebas/p1-escalones.sh     --impl=$IMPL --repeticiones=2
  scripts/pruebas/p3-red-inestable.sh --impl=$IMPL --repeticiones=2 --duracion=150
  scripts/pruebas/p4-caida-nodo.sh    --impl=$IMPL --repeticiones=2 --k=100 --velocidad=30 --duracion=9000
  scripts/pruebas/p5-notificacion.sh  --impl=$IMPL --repeticiones=2 --k=1   --velocidad=1  --duracion=300
  scripts/pruebas/p5-notificacion.sh  --impl=$IMPL --repeticiones=2 --k=100 --velocidad=30 --duracion=9000
" > "$log" 2>&1 &
```

y, solo con el distribuido, el escalado: `scripts/pruebas/p2-saturacion.sh --impl=dist --repeticiones=2`.

## Decisiones de la orquestación (lo que el informe no fija)
Se anotan aquí para que el informe las cite y se puedan cambiar sin tocar el código (son variables de los scripts, ver
[pruebas-sala.md](pruebas-sala.md)):

| Tema | Decisión |
|---|---|
| P1, escalones de velocidad y no de k | En la 104M el monolito procesa ~160.000 lecturas/s (P2, 2026-11-28): con `--velocidad=1`, ni k = 100 (2.400/s) se acerca. Los escalones suben la velocidad del simulador con k = 100 fijo, así la carga ofrecida cruza la capacidad. La carga llega en ráfagas: los 720 · k dispositivos emiten juntos en cada tick, cada 30/v s reales |
| P1, red | La carga más alta (240.000/s) se acerca a lo que da la red de 1 Gb/s: el muestreo de recursos guarda el tráfico de cada tarjeta (`red.csv`, `uso_maximo_pct` en `recursos-resumen.csv`). Si la red llega a ~90 % antes que el sistema se sature, el techo medido es la red y se declara así |
| Cargas sobre la capacidad (P1 en los escalones altos, P2) | El simulador es de lazo abierto: lo que el sistema no alcanza a recibir queda pendiente en el emisor, como en el outbox de un dispositivo real. Por eso la latencia (desde `emitido_en`) incluye esa espera, y el simulador necesita memoria: `-Xmx20g` en la 104m12 y `-XX:+ExitOnOutOfMemoryError`, para que una corrida sin memoria falle y no quede con pérdidas que no son del sistema (2026-11-28: con 2 GB, P2 y P1 v=100 se quedaron sin memoria) |
| Carga nominal (P3, P5, P6) | El piloto: `--k=1`, 720 dispositivos, 24 datagramas/s, `--velocidad=1 --intervalo=30` |
| Duración | P1: 120 s reales por escalón (120 · v s simulados), descartando los primeros 20 s; P4 y P5: 600 s; P3: 600 s (el corte va del segundo 60 al 90, `CORTE_SEG=30`); P2: 3600 s simulados al máximo ritmo (8,64 millones de lecturas con k = 100: con 600 s el monolito terminaba en ~9 s y la ventana era muy corta); P6: 900 s |
| Calentamiento | 60 s desde el primer dato persistido (`--descartar`); en P3 el corte empieza en el segundo 60 |
| P2, duplicar Ingestion | Solo con `INGESTION_USADAS=2` y se anota en `config.env` (`ingestion_duplicada_por_saturacion`) |
| P3, «tiempo desde la recuperación hasta registrar lo retenido» | Instante de recuperación = primera emisión + fin del corte (60 + `CORTE_SEG` = 90 s). Lecturas retenidas: emitidas antes de ese instante y persistidas después; reportes retenidos: registrados después. Tiempo = último registro − recuperación |
| P3, cortes y señales | 30 s, el máximo del estímulo de E2 (no los 120 s de los escenarios `corte-red` y `corte-terminal` del simulador, que son de demostración). Durante el corte: `TAMPER_ALARM` en SM-0010 (70 s) y `LAST_GASP` de T-103 (75 s) en el corte de red; reporte de fraude de CUAD-03 (75 s) en el corte del terminal |
| P4, instante de la falla | Mitad de la duración (300 s), contado desde que el simulador empieza a emitir; el SIGKILL escribe `FALLA` en `eventos.csv` |
| P4, recuperación | El monolito se vuelve a arrancar a los 30 s (`REINICIAR_TRAS`); la instancia de processing no se reinicia (la otra toma sus particiones tras el rebalanceo) |
| P4, eventos críticos | `LAST_GASP` y `TAMPER_ALARM` programados durante la falla (segundos 280 a 360): deben quedar registrados exactamente una vez |
| P5, eventos | `LAST_GASP` en T-101, T-201, T-301 y T-401 (zonas MT-01 a MT-04) y `TAMPER_ALARM` en SM-0010, SM-0170, SM-0330 y SM-0490, repartidos entre los segundos 60 y 300 |
| P5, polling | El del monolito es el de la consola real (`data-polling` de `/consola`, 1 s) |
| Saturación | Primer escalón en que el throughput crece menos de 5 % o la p95 de la latencia supera 1 s |
| Recuperación | Primer instante en que la media móvil de 5 s vuelve al 90 % del throughput previo a la falla (promedio de los 30 s anteriores) |

## P7 Análisis anual (R7, E5)
Se ejecuta con `scripts/pruebas/p7-analisis.sh` ([pruebas-sala.md](pruebas-sala.md); para el distribuido, los pasos en
[guia-distribuido.md](guia-distribuido.md)). En el plan reducido, una repetición por configuración y sin la variante en una sola máquina.

| Prueba | Escenario | Configuración | Qué se mide | Corridas |
|---|---|---|---|---|
| **P7 Análisis anual** | E5 | Año completo ya precargado (756.864.000 filas). Monolito (1 trabajador) y distribuido con 1, 2 y 4 workers; después, el distribuido con todos los nodos en una sola máquina para separar el efecto de los patrones del de sumar máquinas y discos ([arquitectura.md](arquitectura.md) §7) | Duración del análisis (`fin − inicio` de `analitica.ejecucion`), aceleración T(1)/T(N) y eficiencia frente a 0,7 · N, y las 960 filas y los críticos contra la referencia | 3 × (monolito + 3 configuraciones del distribuido) = 12, más 3 × 2 en una sola máquina = 6 |

- **La precarga no entra en la medición**: se hace una vez y su tiempo se reporta aparte (ADR 0012). El script no precarga ni reinicia nodos.
- **El resultado debe coincidir** con `balance_mensual_referencia.csv` (±0,01, clasificación idéntica) y con los críticos T-102, T-115,
  T-205, T-308 y T-412; una corrida que no coincide queda marcada `DIFERENCIAS` y no entra en los promedios.
- **Límite del reparto** (ADR 0019): el año se divide en 12 tareas (una por mes). Con N workers la mejora máxima depende de cuántas
  tareas le tocan al más cargado (con 4 workers, 3 cada uno; con 5, uno recibe 3 y la aceleración deja de ser lineal).
- **Número de workers**: lo fija quien arranca los nodos (`WORKERS_USADOS` y `scripts/sala/worker.sh`); `--workers=N` solo nombra la
  corrida y avisa si el análisis informa otro número.
