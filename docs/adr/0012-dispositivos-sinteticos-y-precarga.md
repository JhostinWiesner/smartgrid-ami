# 0012 Dispositivos sintéticos para ráfagas y precarga del año con medición aparte

- Estado: Aceptado
- Fecha: 2026-11-24

## Contexto
El piloto genera solo ~24 datagramas/s y no estresa ninguna implementación.

## Decisión
El simulador agrega dispositivos sintéticos (factor k = 10, 50, 100) sobre los transformadores reales. El año se precarga antes del análisis; se mide el tiempo de procesamiento y la carga se reporta aparte (indicación del profesor). Ambas implementaciones usan el mismo algoritmo de recorrido completo.

## Alternativas consideradas
- Usar solo el piloto: carga insuficiente para comparar.

## Consecuencias
- Carga y procesamiento se reportan por separado.
- Los sintéticos no deben alterar el balance de los dispositivos reales.
