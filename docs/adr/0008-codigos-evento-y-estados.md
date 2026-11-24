# 0008 Códigos de evento y estados en configuración

- Estado: Aceptado
- Fecha: 2026-11-24

## Contexto
R4 clasifica el estado de la red a partir del código de evento. Aparecerán tipos de evento nuevos.

## Decisión
Estados: NORMAL, ADVERTENCIA, CORTE, SOSPECHA_FRAUDE. Tabla en archivo de configuración: NORMAL→NORMAL, VOLTAGE_SAG→ADVERTENCIA, OVERLOAD→ADVERTENCIA, LAST_GASP→CORTE, TAMPER_ALARM→SOSPECHA_FRAUDE. Severidad (también en configuración): CORTE > SOSPECHA_FRAUDE > ADVERTENCIA > NORMAL.

Estado de un dispositivo = el de su último datagrama; de un transformador = el más severo de sus dispositivos; de un circuito = el más severo de sus transformadores.

## Alternativas consideradas
- Condicionales o enum con la lógica: obliga a cambiar código por cada evento nuevo.

## Consecuencias
- Un evento nuevo se agrega editando la configuración.
- El tratamiento de un código desconocido no está decidido; se consulta al implementar la Fase 1.
