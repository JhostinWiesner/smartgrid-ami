# 0008 Códigos de evento y estados en configuración

- Estado: Aceptado
- Fecha: 2026-11-24 (ampliado el mismo día con catálogo de campo, códigos desconocidos y retención del estado)

## Contexto
R4 clasifica el estado de la red a partir del código de evento. Aparecerán tipos de evento nuevos.
R1 indica que los eventos de campo están "previamente parametrizados con su categoría y prioridad".

## Decisión
Estados: NORMAL, ADVERTENCIA, CORTE, SOSPECHA_FRAUDE. Tres archivos de configuración (CSV, en
`src/comun/src/main/resources/config/`, sobrescribibles por ruta):

1. `estados-evento.csv`: código de evento del datagrama → estado, prioridad, categoría y retención.
   NORMAL→NORMAL, VOLTAGE_SAG→ADVERTENCIA (Media, técnico, transitorio), OVERLOAD→ADVERTENCIA (Media, técnico,
   transitorio), LAST_GASP→CORTE (Crítica, técnico, hasta restablecimiento), TAMPER_ALARM→SOSPECHA_FRAUDE (Alta,
   fraude, persistente).
   La columna opcional `ruta_prioritaria` (true o false, por defecto false) indica si el código viaja por la ruta
   prioritaria del transporte (en el distribuido, el tópico `eventos-criticos`, ADR 0011): es true en LAST_GASP y
   TAMPER_ALARM. No cambia el estado, la prioridad ni la retención (se añadió el 2026-11-28 porque TAMPER_ALARM tiene
   prioridad Alta y quedaba en el tópico de telemetría masiva).
2. `severidad-estados.csv`: severidad de cada estado: CORTE > SOSPECHA_FRAUDE > ADVERTENCIA > NORMAL.
3. `eventos-campo.csv`: catálogo cerrado de eventos de campo: código, texto legible (para la consola),
   categoría (técnico/fraude), prioridad, estado resultante y `texto_dataset` (el texto original en
   `eventos_cuadrillas.csv`, vacío si no existe; sirve para convertir ese CSV a códigos al reproducirlo). El
   terminal envía solo el código. También lleva la `retencion` de cada código.

Estado de un dispositivo: ver «Retención del estado»; de un transformador = el más severo de sus
dispositivos; de un circuito = el más severo de sus transformadores.

### Código de evento desconocido
No se rechaza el datagrama (sería perder datos y contradice los escenarios 2 y 6). Se persiste la
lectura, se registra el evento como `CODIGO_DESCONOCIDO` con prioridad Media, **no cambia el estado**
del dispositivo y se incrementa una métrica/advertencia. Cuando la configuración se actualiza, los
datagramas nuevos con ese código se interpretan normalmente (escenario 4, modificabilidad). Un
`tipoEventoCampo` fuera del catálogo sí se rechaza (el catálogo es cerrado).

### Retención del estado
Un estado no siempre se sobrescribe con el siguiente datagrama. La columna `retencion` (en `estados-evento.csv` y en
`eventos-campo.csv`; si falta, la que corresponde al estado) toma uno de tres valores:

| Retención | Estado típico | Cuándo termina |
|---|---|---|
| `TRANSITORIO` | ADVERTENCIA (VOLTAGE_SAG, OVERLOAD, sobrecarga térmica, aceite degradado) | La siguiente lectura NORMAL del dispositivo lo limpia |
| `HASTA_RESTABLECIMIENTO` | CORTE (LAST_GASP, fusible primario fundido) | Cuando el dispositivo vuelve a transmitir (cualquier datagrama conocido) |
| `PERSISTENTE` | SOSPECHA_FRAUDE (TAMPER_ALARM y reportes de fraude) | Se mantiene hasta reiniciar la operación (la normalización de alarmas está fuera de alcance) |

La lógica vive en `comun` (`ReglasEstado.aplicarDatagrama` y `aplicarReporte`). El estado de un dispositivo tiene
dos capas (`EstadoDispositivo`): la **vigente** (transitoria o hasta restablecimiento) y la **persistente**; el
estado efectivo es el más severo de las dos. Así, un CORTE que se restablece deja la sospecha de fraude que hubiera
antes. Reglas:

- Un código desconocido no cambia nada.
- Un datagrama conocido significa que el dispositivo transmite: la capa vigente pasa al estado del código, o a
  NORMAL si el código es NORMAL o persistente. Un código persistente (TAMPER_ALARM) además sube la capa persistente.
- Un reporte de campo no es una transmisión: uno persistente (fraude) sube la capa persistente; uno transitorio o
  hasta restablecimiento fija la capa vigente. Se aplica al medidor indicado o, si no hay, al macromedidor del
  transformador.
- Un evento más antiguo que el último aplicado a la capa vigente no la modifica (reenvíos fuera de orden); los
  persistentes sí se registran siempre.
- **Desempate por instante:** una lectura con el mismo instante que el estado vigente (`vigenteDesde`) NO lo termina;
  solo lo hace una lectura estrictamente posterior. Un reporte de campo, en cambio, se aplica también con el mismo
  instante, de modo que gana el empate frente a una lectura sea cual sea el orden de llegada (en el simulador, el
  reporte y las lecturas del mismo tick comparten instante). Fijado por `RetencionEstadoTest` (comun) y `ReporteCampoTest` (monolito).
- Los sintéticos `SYN-*` siguen el mismo camino que los reales (ADR 0012).

## Alternativas consideradas
- Condicionales o enum con la lógica: obliga a cambiar código por cada evento nuevo.
- Rechazar códigos desconocidos: pierde datos.
- Texto libre y prioridad enviados por la terminal de campo: contradice R1 (parametrizados).
- Estado del dispositivo = el de su último datagrama (versión inicial): un TAMPER_ALARM desaparecía con la
  siguiente lectura NORMAL y un CORTE no distinguía entre un dispositivo mudo y uno restablecido.

## Consecuencias
- Un evento nuevo se agrega editando la configuración, sin recompilar.
- `estado_atencion` de las cuadrillas no se modela: el ciclo de vida de alarmas está fuera del alcance.
- Los backends deben exponer la métrica de códigos desconocidos.
- Cada backend guarda las dos capas: el estado efectivo y el persistente (en `operacion.estado_actual`, columna
  `estado_persistente`); la capa vigente se reconstruye sin pérdida de información observable.
- Una sospecha de fraude solo se limpia reiniciando la operación (`docker/postgres/reiniciar-operacion.sql`).
