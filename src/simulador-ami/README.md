# Simulador AMI (`simulador-ami`)

Genera la carga de los experimentos: simula de forma concurrente los **medidores inteligentes**, los **macromedidores** (uno por
transformador) y los **terminales de campo** (uno por cuadrilla, con su propio outbox) y envía los datagramas al monolito o al
distribuido. Java 17 puro (`HttpClient`, Jackson y ZeroC Ice), sin Spring. El diseño y todas las opciones están en
[docs/simulador.md](../../docs/simulador.md).

## Ejecutarlo
```bash
./gradlew :simulador-ami:run --args="--help"
# carga nominal (k=1: 720 dispositivos, 24 datagramas/s) contra el monolito por Ice
./gradlew :simulador-ami:run --args="--transporte=ice --ice-proxy='TelemetryIngestor:tcp -h <ip> -p 10000' --k=1 --velocidad=1 --intervalo=30 --duracion=300 --corrida=prueba --semilla=42"
```
En las salas no se llama a mano: [`scripts/sala/simulador.sh`](../../scripts/sala/simulador.sh) arma el proxy, las salidas y los logs
(`--objetivo=monolito|distribuido --corrida=NOMBRE -- --k=100 --velocidad=30 ...`).

## Parámetros que importan en los experimentos
| Opción | Efecto |
|---|---|
| `--k=N` | Multiplica los dispositivos: `720 × N` en total (k=100: 72.000) |
| `--velocidad=V`, `--intervalo=S` | Carga ofrecida = `720 × k / intervalo × velocidad` datagramas/s |
| `--duracion=S` | Segundos **simulados** (a velocidad V dura `S / V` reales) |
| `--semilla=N`, `--corrida=NOMBRE` | Mismos valores generados; `--corrida` identifica el experimento y su carpeta de salida |
| `--transporte=ice\|http\|archivo\|consola` | Cómo se entregan los datagramas (Ice es la condición de los dos backends) |
| `--corte-red=...`, `--evento=...` | Cortes de red y de terminal, y eventos (LAST_GASP, TAMPER_ALARM…) para P3, P4 y P5 |

Cada corrida deja en su carpeta de salida el `registro-emitidos.csv` (lo que se envió, para conciliar contra la base), el outbox por
dispositivo y un resumen con emitidos, aceptados, duplicados, rechazados y la latencia emisión→ack.

## Qué simula y qué no
Genera telemetría **sintética coherente** con la topología de `data/`: el acumulado de cada dispositivo es la integral exacta de su
potencia y el macromedidor mide el consumo de sus medidores más un 3,3 % de pérdidas técnicas (ADR 0006); no reproduce el archivo de 47 GB. Ese archivo es el año completo para el análisis anual (R7) y se carga
aparte con los programas de precarga ([despliegue-sala.md](../../docs/despliegue-sala.md), «Cargar el dataset anual»).
