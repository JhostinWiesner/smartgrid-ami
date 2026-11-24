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
- Los sintéticos no deben alterar el balance de los dispositivos reales: su id es `SYN-<transformador>-<nnnn>`
  (distinguible y filtrable), están asociados a transformadores existentes y no suman al macromedidor. El total
  de dispositivos es `720 × k` (9 × (k−1) sintéticos por transformador).
- Supuesto del simulador: un LAST_GASP deja al dispositivo en silencio 60 s simulados por defecto (configurable).
- Para que dos experimentos con la misma semilla no lleguen como duplicados, los ids incluyen un identificador de
  corrida (`--corrida`); ver `docs/simulador.md`.
