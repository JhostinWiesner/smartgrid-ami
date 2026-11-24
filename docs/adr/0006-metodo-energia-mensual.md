# 0006 Método de energía mensual (validado con T-101)

- Estado: Aceptado
- Fecha: 2026-11-24 (revisado el mismo día: la energía se integra desde la potencia, no desde el acumulado)

## Contexto
El balance necesita la energía de cada dispositivo y mes. La primera versión de la regla usaba el acumulado
(`energia_acumulada_kwh`) y no reproducía `balance_mensual_referencia.csv`: hasta 0.51 kWh de diferencia por
fila, con 880 de las 960 filas fuera de ±0.01 kWh en la energía inyectada, incluso en el caso de validación
T-101 (30582.39 frente a 30582.36).

## Decisión
**Energía mensual de un dispositivo = suma de `potencia_activa_kw` × 30 s de todas sus lecturas del mes
(UTC) = Σ W / 120000 (kWh).**

- La suma se hace en **vatios enteros** (`long`, potencia × 1000 redondeada), sin coma flotante, y se
  convierte a kWh **una sola vez al final** con `BigDecimal`: `ΣW × 30 / 3 600 000`, `HALF_UP`, 2 decimales.
- Pérdida(T,m) = E(macromedidor de T, m) − Σ E(medidores de T, m), calculada sobre las **sumas exactas en
  vatios** y convertida a kWh al final. %Pérdida = Pérdida / E(macromedidor) × 100, redondeado a 2 decimales,
  también desde los vatios. Balance de un circuito = suma (campo a campo) de los balances de sus transformadores.
- Validación: T-101, enero → inyectada 30582.36 kWh (exacta), registrada 29516.11 (referencia 29516.12),
  pérdidas 1066.25 (1066.24), 3.49 %, NORMAL.
- Tolerancia frente a la referencia: **±0.01** en kWh y en porcentaje (la referencia se calculó sumando en
  coma flotante con awk, lo que introduce hasta 0.01 de error); clasificación exacta en las 960 filas.
- **Variante de redondeo** (probada contra las 960 filas): (A) redondear cada medidor a kWh y luego sumar →
  97 filas de pérdidas fuera de ±0.01 y 5 de porcentaje distinto; (B) sumar vatios y redondear solo los
  totales, con pérdida = inyectada − registrada redondeadas → 1 fila fuera de ±0.01; (C) todo desde vatios
  exactos, redondeando solo al final → **0 filas fuera de ±0.01 y 0 de porcentaje distinto**. Se adopta (C).
  Ninguna variante da igualdad exacta (126 filas de inyectada difieren 0.01 por el error de la referencia).
- **Datos incompletos** (sin excepciones, para no tumbar el análisis anual): si falta algún medidor el mes se
  calcula con los disponibles y se marca `INCOMPLETO` (con la lista de dispositivos sin datos). Si no hay
  lecturas del macromedidor o su energía es cero, se marca `SIN_DATOS_MACROMEDIDOR` (pérdidas, porcentaje y
  clasificación no definidos), no cuenta como crítico y no suma al balance del circuito (que se marca incompleto).
- Entrada del cálculo: `data/muestras/potencia_mensual.csv` (meter_id, transformer_id, mes, suma_potencia_w,
  lecturas), la suma mensual en vatios de cada dispositivo extraída del archivo completo (ADR 0004). Para
  procesar telemetría en streaming, `AcumuladorPotencia` produce la misma estructura.

## Alternativas consideradas
- **Diferencia de acumulados** (acumulado de la primera lectura del mes siguiente − primera del mes;
  diciembre: última del año − primera de diciembre). **Descartada**: no coincide con la referencia (hasta
  0.51 kWh de diferencia por fila; 880 de 960 filas de energía inyectada fuera de ±0.01), mientras que la
  integral de potencia reproduce exactamente el macromedidor de T-101 (30582.36 kWh). El acumulado del dataset
  arrastra el redondeo a 2 decimales de unas 86 400 lecturas al mes. Se conserva solo en una prueba de
  coherencia (|acumulado − integral| ≤ 1 kWh por dispositivo y mes).
- Sumar con `double`: error de coma flotante (0.1 + 0.2 + 0.3 ≠ 0.6).
- Redondear cada dispositivo antes de sumar (variante A): acumula error de redondeo.

## Consecuencias
- El cálculo exige la suma de potencia de todo el mes: se obtiene del archivo completo una vez (streaming) y
  se guarda como `potencia_mensual.csv`; las pruebas no leen la telemetría.
- Las muestras `lecturas_inicio_mes.csv` ya no sirven para el balance.
- El simulador (Fase 2) debe emitir un acumulado que sea la integral de la potencia que emite, para que
  ambas lecturas del dataset sean coherentes.
- La prueba final compara las 960 filas con la referencia (±0.01; clasificación exacta); no se ajusta la regla
  para que pasen.
