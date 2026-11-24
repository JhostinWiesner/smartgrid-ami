# 0006 Método de energía mensual (validado con T-101)

- Estado: Aceptado
- Fecha: 2026-11-24

## Contexto
El balance necesita la energía consumida por dispositivo y mes a partir de un acumulado creciente.

## Decisión
E(dispositivo, mes) = acumulado de la primera lectura del mes siguiente − acumulado de la primera lectura del mes. Diciembre: última lectura del año − primera de diciembre.

Pérdida(T,m) = E(macromedidor de T, m) − Σ E(medidores de T, m). %Pérdida = Pérdida / E(macromedidor) × 100, redondeado a 2 decimales. Balance de un circuito = suma de los balances de sus transformadores.

Validación: T-101, enero → inyectada 30582.36 kWh, registrada 29516.12 kWh, pérdidas 1066.24 kWh, 3.49 %, NORMAL. Tolerancia: ±0.01 kWh por dispositivo del transformador. Se usa `BigDecimal` para kWh.

## Alternativas consideradas
- Sumar potencias por intervalo: acumula error y exige recorrer todo el dataset.
- Último menos primero del mismo mes: pierde el consumo entre la última lectura del mes y la primera del siguiente.

## Consecuencias
- Basta la primera lectura de cada mes (más la última del año); por eso existe `lecturas_inicio_mes.csv`.
- La prueba final compara las 960 filas contra `balance_mensual_referencia.csv`; no se ajusta la regla para que pasen.
