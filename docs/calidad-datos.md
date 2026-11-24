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
