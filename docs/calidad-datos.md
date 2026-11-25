# Calidad de datos

Los CSV de `data/` son datos entregados por los profesores y **no se modifican**. Las inconsistencias
conocidas se tratan en el código, de forma explícita y registrada.

## Id del macromedidor en `eventos_cuadrillas.csv`
- `transformadores.csv` y la telemetría usan `MACRO-T-<n>` (p. ej. `MACRO-T-101`).
- `eventos_cuadrillas.csv` (REP-2025-1020) trae `MACRO-T101`, sin guion.
- **Tratamiento:** el cargador de `eventos_cuadrillas.csv` (módulo `comun`) normaliza
  `MACRO-T<n>` → `MACRO-T-<n>` y registra una advertencia en el log. La normalización vive solo en ese
  cargador.
- **La ingesta no normaliza:** un datagrama con `MACRO-T101` se rechaza como dispositivo inexistente
  (RF1.2). Hay una prueba para este caso.

## Otros hechos del dataset (no son defectos)
- `tecnico_id` de `eventos_cuadrillas.csv` es el código de la cuadrilla (`CUAD-0x`).
- `estado_atencion` no se usa (fuera del alcance: solo R4 y R7).
- Timestamps sin zona: se interpretan como UTC (ADR 0005).
- `telemetria_ami_piloto.csv`: ordenado por mes, por dispositivo (640 medidores, luego 80
  macromedidores) y por tiempo; ver ADR 0004.

## Medidores de `eventos_cuadrillas.csv` que pertenecen a otro transformador
En tres de las siete filas, el medidor del reporte existe en `medidores.csv` pero **pertenece a otro transformador** que el
que indica la fila:

| Reporte | Medidor | Transformador en el reporte | Transformador según `medidores.csv` | Primer mes en ALTO RIESGO del transformador del reporte |
|---|---|---|---|---|
| REP-2025-0211 (2025-02-18) | SM-0504 | T-412 | T-403 | febrero (T-412) |
| REP-2025-0415 (2025-04-12) | SM-0348 | T-308 | T-304 | abril (T-308) |
| REP-2025-0814 (2025-08-04) | SM-0238 | T-205 | T-210 | agosto (T-205) |

- **Decisión: el dato correcto es el transformador.** Evidencia: en `balance_mensual_referencia.csv`, T-412, T-308 y T-205
  empiezan a tener pérdidas de ALTO RIESGO exactamente en el mes del reporte (y siguen en ALTO RIESGO hasta diciembre),
  mientras que los transformadores a los que pertenecen los medidores indicados (T-403, T-304 y T-210) no tienen ningún mes
  en ALTO RIESGO.
- **Corrección en el cargador de `eventos_cuadrillas.csv` de `comun`** (`CargadorEventosCuadrillas.cargar(archivo,
  catalogo, topologia)`), no en la ingesta: si el medidor no pertenece al transformador de la fila, se descarta el medidor,
  se registra una advertencia en el log y el reporte va **sin `medidorId`**; el estado se aplica al macromedidor del
  transformador. El CSV no se modifica.
- **La ingesta no cambia:** los backends siguen rechazando (`RECHAZADO`) un reporte cuyo medidor es inconsistente con su
  transformador (RF1.2); el simulador, al reproducir el CSV, usa el cargador corregido, así que sus siete reportes se aceptan.
