# Guía: pruebas del distribuido en la sala 104M

Paso a paso para medir la arquitectura distribuida con las mismas condiciones que el monolito (ya medido el 2026-11-28; sus
resultados están en `resultados/104m/monolito/`). Las máquinas, la red y la preparación están en
[despliegue-sala.md](despliegue-sala.md) ("Equipos de la sala 104M"); qué mide cada prueba, en
[plan-experimental.md](plan-experimental.md).

Todo se corre **desde la 104m12** (`ssh usuario@10.0.1.112` por ZeroTier), en `~/smartgrid-ami-murillos`.

## 0. Antes de empezar

1. **Avisen al equipo** que van a usar la sala. El simulador (104m12) es compartido: nunca dos pruebas a la vez.
2. **Que no haya nada corriendo**, ni de ustedes ni de una sesión anterior:
   ```bash
   cd ~/smartgrid-ami-murillos
   pgrep -af "smartgrid-ami-murillos/scripts/pruebas|co.edu.smartgrid" || echo "nada corriendo"
   ```
3. **Actualizar, revisar que las máquinas estén libres y chequeo previo:**
   ```bash
   scripts/sala/en-todas.sh --actualizar      # las 12 máquinas en el mismo commit
   scripts/sala/en-todas.sh --libres          # carga cerca de 0 y sin contenedores ajenos
   df -h /var/tmp | tail -1                   # más de 100 GB libres en la 104m12
   ```
   No cambien `sala.env.104m` (pools de Ice y de la base, memoria): el monolito se midió con esos valores.
4. **La 104m12 no tiene `tmux`.** Toda prueba larga se lanza con `nohup` y se sigue con `tail -f` del log; `Ctrl+C` solo deja
   de mirar el log. Para saber si sigue corriendo: `pgrep -af "smartgrid-ami-murillos/scripts/pruebas"`.

## 1. Prueba corta (unos 5 minutos)

Comprueba que los nodos del distribuido arrancan y que la cadena completa funciona antes de gastar horas:

```bash
scripts/pruebas/p1-escalones.sh --impl=dist --repeticiones=1 --k=2 --niveles-v="1 10" --duracion=30 --descartar=5
cat /var/tmp/smartgrid-murillos-salidas/dist-p1-k2-v1-r1/metricas/resumen.txt
```

En el resumen: `perdidas : 0`, latencias de decenas a cientos de ms y `DESFASE_BD_MS` en
`dist-p1-k2-v1-r1/config.env`. Si falla, el log de cada nodo está en `/var/tmp/smartgrid-murillos-logs/` de su máquina
(`scripts/sala/en-todas.sh 'ls -t /var/tmp/smartgrid-murillos-logs | head -3'`).

Después, aparten la prueba corta para que no entre en los resultados:

```bash
S=/var/tmp/smartgrid-murillos-salidas; mkdir -p $S/_descartadas; mv $S/dist-p1-k2-* $S/_descartadas/
```

## 2. Pruebas de carga (unas 3 horas)

```bash
log=/var/tmp/smartgrid-murillos-logs/dist-$(date +%Y%m%dT%H%M).log
nohup bash -c '
  set -e
  scripts/pruebas/p1-escalones.sh     --impl=dist --repeticiones=2
  scripts/pruebas/p2-saturacion.sh    --impl=dist --repeticiones=2
  scripts/pruebas/p3-red-inestable.sh --impl=dist --repeticiones=2 --duracion=150
  scripts/pruebas/p4-caida-nodo.sh    --impl=dist --repeticiones=2 --k=100 --velocidad=30 --duracion=9000
  scripts/pruebas/p5-notificacion.sh  --impl=dist --repeticiones=2 --k=1   --velocidad=1  --duracion=300
  scripts/pruebas/p5-notificacion.sh  --impl=dist --repeticiones=2 --k=100 --velocidad=30 --duracion=9000
' > "$log" 2>&1 &
echo "$log"; tail -f "$log"
```

| Prueba | Qué hace | Tiempo aprox. |
|---|---|---|
| P1 | k = 100 y velocidad 1, 10, 30, 60 y 100 (2.400 a 240.000 datagramas/s), 2 repeticiones | 1 h |
| P2 | v = 100 con 1 y con 2 instancias de Processing (escalado) | 25 min |
| P3 | Corte de red y del terminal de 30 s | 25 min |
| P4 | SIGKILL a una de las dos instancias de Processing a mitad de la corrida, con 72.000/s | 20 min |
| P5 | Notificación a los 30 operadores, con carga nominal y con 72.000/s | 45 min |

Notas:
- `set -e` detiene todo si una prueba falla, para no seguir con datos malos. Si se detiene, peguen las últimas 30 líneas del
  log en el grupo antes de relanzar; para retomar una prueba desde una repetición: `--rep-desde=N --repeticiones=M`.
- Si una carpeta de corrida ya existe (por un intento fallido), la prueba se niega a pisarla: agreguen `--sobrescribir` solo
  a esa prueba.
- Cada corrida mide y guarda el desfase del reloj entre la 104m12 y la base (`DESFASE_BD_MS` en `config.env`) y corrige con
  él la latencia de procesamiento. No hay que hacer nada a mano.

**Revisión rápida al terminar P1** (mientras siguen las demás):

```bash
cat /var/tmp/smartgrid-murillos-salidas/p1/saturacion-dist-r*.txt
```

El monolito se saturó en v = 100 (unas 167.000 lecturas/s, p95 de 51 s). **Si el distribuido no se satura en v = 100** (la
última línea dice `saturacion: NO`), hay que agregar escalones más altos, a las dos implementaciones, cuando termine la
cadena:

```bash
scripts/pruebas/p1-escalones.sh --impl=ambas --repeticiones=2 --niveles-v="150 200"
```

> **Referencia de valores.** La primera medición del distribuido (`resultados/104m/distribuido/`) se hizo con OperativeStorage sin
> thread pool de Ice configurado (1 hilo) y se saturaba en ~55.000 lect/s. Con el pool configurado (`resultados/104m/distribuido-ice-mejorado/`),
> P1 en v = 60 da ~144.000 lect/s con p95 menor a 1 s y P2 escala ~54 % al duplicar Processing. Si una corrida nueva se aleja mucho de esto,
> revisen primero que OperativeStorage corra el código con el pool.

## 3. P7, análisis anual (R7)

El DataWarehouse de la 104m30 ya tiene el año precargado (756.864.000 filas en 811,9 s). Se mide con 1, 2 y 4 workers, una
repetición cada uno, **en frío**: antes de cada corrida se reinician el DataWarehouse y Analytics.

```bash
cd ~/smartgrid-ami-murillos
ssh30() { ssh -i ~/.ssh/id_smartgrid usuario@10.0.0.130 "cd ~/smartgrid-ami-murillos && $*"; }
worker() { ssh -i ~/.ssh/id_smartgrid usuario@10.0.0.$1 "cd ~/smartgrid-ami-murillos && $2"; }

# el análisis se lanza por el COD (104m09): si no quedó corriendo de las pruebas de carga, arrancarlo
curl -fs http://10.0.0.109:8081/actuator/health >/dev/null || worker 109 "scripts/sala/cod.sh"

for n in 1 2 4; do
  # en frío: sin workers, sin Analytics y con el DataWarehouse reiniciado (vacía la caché de PostgreSQL)
  scripts/sala/en-todas.sh 'scripts/sala/detener.sh worker 2>/dev/null; true'
  ssh30 "scripts/sala/detener.sh analytics 2>/dev/null; docker compose -f docker/distribuido/docker-compose.yml --profile dw restart dw"
  until (exec 3<>/dev/tcp/10.0.0.130/5435) 2>/dev/null; do sleep 2; done; sleep 5
  ssh30 "scripts/sala/analytics.sh"
  # los n primeros workers de WORKERS (105, 106, 124, 126)
  for ip in $(echo 105 106 124 126 | cut -d' ' -f1-$n); do worker $ip "scripts/sala/worker.sh"; done
  scripts/pruebas/p7-analisis.sh --impl=dist --workers=$n --repeticiones=1 || break
done
cat /var/tmp/smartgrid-murillos-salidas/p7/corridas-p7.csv
```

Cada corrida debe terminar en `COMPLETADA` con verificación `OK` (960 filas dentro de ±0,01 y los críticos T-102, T-115,
T-205, T-308 y T-412). El monolito tardó 436,7 s con un trabajador. Si `p7-analisis.sh` avisa que el análisis informa otro
número de trabajadores que el pedido, algún worker no arrancó: revisen su log en esa máquina.

Este bloque tarda menos que las pruebas de carga, pero también se puede lanzar con `nohup bash -c '...'` si van a cerrar la
conexión.

## 4. Traer los resultados y subirlos

En la 104m12, empaqueten solo métricas, recursos y configuración (los registros de emitidos pesan varios GB y no se suben).
Las carpetas `p1/` … `p7/` tienen los agregados de las dos implementaciones juntas, porque las corridas del monolito siguen
en la 104m12:

```bash
cd /var/tmp/smartgrid-murillos-salidas
tar czf /var/tmp/smartgrid-murillos-resultados-dist.tgz p1 p2 p3 p4 p5 p7 \
  $(ls -d dist-*/metricas dist-*/recursos dist-*/config.env dist-*/eventos.csv dist-*/e3 dist-p7-* 2>/dev/null)
ls -lh /var/tmp/smartgrid-murillos-resultados-dist.tgz
```

En su PC, desde el repositorio:

```bash
git switch main && git pull && git switch -c resultados/distribuido
mkdir -p resultados/104m/distribuido
scp usuario@10.0.1.112:/var/tmp/smartgrid-murillos-resultados-dist.tgz .
tar xzf smartgrid-murillos-resultados-dist.tgz -C resultados/104m/distribuido
rm smartgrid-murillos-resultados-dist.tgz
git add resultados && git commit -m "resultados: distribuido en la sala 104M" && git push -u origin HEAD
```

y abran la PR hacia `main`.

## 5. Al terminar

- Avisen al equipo que la sala quedó libre.
- Copien también `/var/tmp/smartgrid-murillos-salidas` completo a la carpeta compartida del equipo si quieren conservar los
  datos crudos: la cuenta `usuario` la comparten otros equipos y `/var/tmp` se limpia sola.
