# 0008 Códigos de evento y estados en configuración

- Estado: Aceptado
- Fecha: 2026-11-24 (ampliado el mismo día con catálogo de campo y códigos desconocidos)

## Contexto
R4 clasifica el estado de la red a partir del código de evento. Aparecerán tipos de evento nuevos.
R1 indica que los eventos de campo están "previamente parametrizados con su categoría y prioridad".

## Decisión
Estados: NORMAL, ADVERTENCIA, CORTE, SOSPECHA_FRAUDE. Tres archivos de configuración (CSV, en
`src/comun/src/main/resources/config/`, sobrescribibles por ruta):

1. `estados-evento.csv`: código de evento del datagrama → estado. NORMAL→NORMAL, VOLTAGE_SAG→ADVERTENCIA,
   OVERLOAD→ADVERTENCIA, LAST_GASP→CORTE, TAMPER_ALARM→SOSPECHA_FRAUDE.
2. `severidad-estados.csv`: severidad de cada estado: CORTE > SOSPECHA_FRAUDE > ADVERTENCIA > NORMAL.
3. `eventos-campo.csv`: catálogo cerrado de eventos de campo: código, texto legible (para la consola),
   categoría (técnico/fraude), prioridad, estado resultante y `texto_dataset` (el texto original en
   `eventos_cuadrillas.csv`, vacío si no existe; sirve para convertir ese CSV a códigos al reproducirlo). El
   terminal envía solo el código.

Estado de un dispositivo = el de su último datagrama; de un transformador = el más severo de sus
dispositivos; de un circuito = el más severo de sus transformadores.

### Código de evento desconocido
No se rechaza el datagrama (sería perder datos y contradice los escenarios 2 y 6). Se persiste la
lectura, se registra el evento como `CODIGO_DESCONOCIDO` con prioridad Media, **no cambia el estado**
del dispositivo y se incrementa una métrica/advertencia. Cuando la configuración se actualiza, los
datagramas nuevos con ese código se interpretan normalmente (escenario 4, modificabilidad). Un
`tipoEventoCampo` fuera del catálogo sí se rechaza (el catálogo es cerrado).

## Alternativas consideradas
- Condicionales o enum con la lógica: obliga a cambiar código por cada evento nuevo.
- Rechazar códigos desconocidos: pierde datos.
- Texto libre y prioridad enviados por la terminal de campo: contradice R1 (parametrizados).

## Consecuencias
- Un evento nuevo se agrega editando la configuración, sin recompilar.
- `estado_atencion` de las cuadrillas no se modela: el ciclo de vida de alarmas está fuera del alcance.
- Los backends deben exponer la métrica de códigos desconocidos.
