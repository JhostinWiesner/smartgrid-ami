# Pruebas en las salas (orquestación P1–P6)

> **Para correr el distribuido paso a paso, ver [guia-distribuido.md](guia-distribuido.md).**

Cómo ejecutar el [plan experimental](plan-experimental.md). Requisitos: [despliegue-sala.md](despliegue-sala.md) (mismo
`sala.env` y repositorio en todas las máquinas, `ssh` sin contraseña desde la máquina de control, que es la del simulador;
`SSH_USUARIO` y `REPO_REMOTO` opcionales). Con todas las IP locales se corre en una sola máquina sin ssh.

## Scripts (`scripts/pruebas/`)
| Script | Qué hace |
|---|---|
| `p1-escalones.sh` … `p5-notificacion.sh` | Una prueba completa (3 repeticiones por defecto, ambas implementaciones) y su agregación en `DIR_SALIDAS/pN/` |
| `p6-nuevo-evento.sh --impl=mono\|dist` | Carga nominal mientras se despliega a mano; se marca con `marcar-evento.sh` |
| `p7-analisis.sh [--workers=N]` | ([plan-experimental.md](plan-experimental.md)) Lanza el análisis anual en el monolito o en la COD, espera, verifica las 960 filas con `verificar_r7.py` y agrega duración, aceleración y eficiencia (`agregar_p7.py`). No precarga ni reinicia nada |
| `corrida.sh` | Una corrida: limpia datos (SQL, tópicos de Kafka y reinicio de procesos para vaciar la caché), arranca la configuración, escribe `config.env` (instancias por nodo, pools, commit de cada máquina), corre el simulador (semilla 42, Ice), espera el drenado, concilia y calcula métricas |
| `matar.sh` | SIGKILL a un nodo en el segundo indicado y anota `FALLA` en `eventos.csv` (`--reiniciar-tras` anota `REINICIO`) |
| `marcar-evento.sh` | Anota un instante a mano en `eventos.csv` |

Opciones comunes: `--impl=mono|dist|ambas`, `--repeticiones`, `--rep-desde`, `--duracion`, `--velocidad`, `--k`, `--descartar`,
`--espera-final`, `--sobrescribir`. Para probar en una máquina: `p1-escalones.sh --impl=mono --repeticiones=1 --k=2 --niveles-v="1 10"
--duracion=30 --descartar=5` (en P1, `--duracion` son segundos reales por escalón).

## Resultados
`DIR_SALIDAS/<impl>-<prueba>-<config>-r<n>/`: `config.env`, `eventos.csv`, `registro-emitidos.csv`, `metricas/` (`throughput.csv`,
`recepcion.csv`, `latencia.csv`, `latencia-por-segundo.csv`, `latencia-histograma.csv`, `conciliacion.csv`, `retenidos.csv`, `recuperacion.csv`, `resumen.csv/.txt`), `recursos/<máquina>/`
y, en P5, `e3/`. Por prueba: `DIR_SALIDAS/pN/corridas-pN.csv` y `promedios-pN.csv`; P1 deja la carga de saturación y P2 el escalado.
Las métricas se calculan con `scripts/metricas/` (`metricas-corrida.sh`, `escalones.sh`, `muestrear-recursos.sh`).

## Notas
- Tras matar un nodo, Kafka tarda hasta ~45 s en reasignar sus particiones: con `--matar` el drenado espera 75 s de base estable.
- `persistido_en` lo llena la base (`DEFAULT clock_timestamp()`) igual en ambos backends; la latencia cruza máquinas, así que
  depende del chequeo de reloj (≤ 10 ms).
- Las decisiones que el informe no fija (carga nominal, reinicios, eventos) están en `plan-experimental.md`.
