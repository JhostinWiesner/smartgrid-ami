# 0004 Dataset de telemetría fuera del repositorio

- Estado: Aceptado
- Fecha: 2026-11-24

## Contexto
`telemetria_ami_piloto.csv` pesa 47 GB. Está ordenado por mes, dentro de cada mes por dispositivo (primero los 640 medidores, luego los 80 macromedidores) y luego por tiempo. Intervalo real: 30 s.

## Decisión
El archivo no se versiona ni se lee completo con herramientas de desarrollo. `.gitignore` ignora `**/telemetria*.csv` y `.claude/settings.json` deniega su lectura a los agentes. En el repo van los CSV pequeños de `data/` y `data/muestras/` con dos muestras extraídas del archivo completo: `potencia_mensual.csv` (suma mensual de
potencia en vatios por dispositivo; base del cálculo, ADR 0006) y `lecturas_inicio_mes.csv` (primera lectura de
cada mes y última de 2025; solo para pruebas de coherencia).

## Alternativas consideradas
- Git LFS: costo y tamaño inviables.
- Muestra recortada de la telemetría: no permite validar el balance.

## Consecuencias
- Las pruebas usan las muestras; la validación completa se hace donde esté el archivo.
- Todo procesamiento del archivo completo debe ser en streaming.
