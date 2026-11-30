# Registro de uso de IAG: Jhostin Wiesner

Registro de las conversaciones con **Claude** (Anthropic), en la aplicación de Claude, que usé durante el proyecto. La aplicación
tenía acceso a la carpeta local del repositorio y, a través de ella, preparaba cambios en ramas que yo revisaba, subía y abría como
PR. Los comandos en las máquinas de la sala los ejecutamos nosotros; la IA no tenía las credenciales de la cuenta `usuario`.
La versión del modelo cambió entre sesiones; la sesión del informe final usó Claude Opus 5.5.

Las sesiones de agente de código (Claude Code) del equipo están en [registro-prompts.md](registro-prompts.md) y en
[prompt-arquitectura-distribuida.md](prompt-arquitectura-distribuida.md); este archivo no las repite.

**Sobre los textos.** Las citas entre comillas son literales. Para las sesiones anteriores al 29-11 en la noche, la conversación
original es muy larga y solo se conserva resumida: esos prompts se reconstruyen a partir del resumen y se marcan como
*resumen*. Las fechas son las del trabajo correspondiente en el historial de git.

## Cómo se verificó lo producido

- **Código y scripts:** todo cambio entró por una rama y una PR que revisé antes de fusionar; el workflow de CI corre las pruebas
  de cada módulo y las de los scripts de métricas. Lo que la IA propuso y no se pudo probar se dejó marcado como pendiente.
- **Mediciones:** las corridas las ejecutamos nosotros en la sala 104M. Las cifras del informe se tomaron de los CSV de
  `resultados/104m/` y se recalcularon con scripts antes de escribirlas; ninguna cifra viene de la IA sin esa fuente.
- **Texto del informe:** las explicaciones que la IA infirió sin una medición directa (por ejemplo, la causa de la meseta de 45 s
  en P4 o de la eficiencia de P7 con 4 workers) están escritas en el informe como hipótesis.
- **Decisiones:** las de diseño (alcance, máquinas, configuración de referencia, qué pruebas repetir) las tomamos nosotros; la IA
  propuso opciones y explicó sus consecuencias.

## Parcial 2 (antes del 18-11): requerimientos y diagramas

*Resumen.* Acompañamiento en el método de Dorfman (agrupar, jerarquizar y ordenar; particionar, subespecificar y asignar), la
partición por nodos, las tarjetas CRC, el CUC de R4 y R7, el diagrama de despliegue y los tres escenarios QAW. Ejemplos de las
instrucciones: dividir R4, R6 y R10 en una parte funcional y otra de atributo de calidad; que el sujeto de cada requerimiento
subespecificado sea el nodo responsable; revisar la cobertura de R4 y R7 en la matriz de requerimientos por componentes.
**Uso:** la IA propuso estructuras y revisó inconsistencias; las tablas y los diagramas finales los hicimos nosotros.

## 18 al 24-11: drivers, escenarios QAW y patrones (Secciones 2 y 3)

*Resumen.* Construcción de los drivers D1 a D6 y de los escenarios E1 a E6 con las seis partes canónicas, aplicando la
retroalimentación del profesor: "La respuesta no debe proponer una solución, sino describir el comportamiento esperado".
Preguntas sobre el diseño: el monolito sin Observer (consola por consulta periódica), dónde se define el límite de 1.000
datagramas por lote, si el distribuido usaba Kafka de verdad, cuántas réplicas necesitaba cada nodo y cómo medir la escalabilidad
con nodos de borde sintéticos. Instrucción repetida durante toda la sección 3: ser fiel al diagrama de despliegue.
**Resultado:** Secciones 2 y 3 del informe, revisadas y editadas por nosotros.

## 27-11: preparación de la medición

*Resumen.* Redacción, con Claude, del prompt de seis tareas para el agente de código (Ice en el monolito, COD con varias
instancias, despliegue en las salas, cliente de E3, métricas y orquestación de P1 a P6); su ejecución quedó registrada en
`registro-prompts.md` (27-11). Después: "revisa el trabajo del agente", ordenar los commits, ajustar P3 "en otra rama para abrir
la PR" y corregir el fallo de CI.

## 28-11: montaje en la sala 104M

*Resumen y citas.* Clonar el repositorio privado en las máquinas compartidas sin dejar credenciales personales ("Pero esa
solución que propones también deja la carpeta abierta..."; se resolvió con una deploy key de solo lectura y el push deshabilitado).
"Dejemos configurados todos los equipos y lo documentamos en el repo." "Hagamos todo en el 104M si se puede entonces. Y seamos
fieles al diagrama para OperativeStorage." Errores de `tmux` y `slice2java` en las máquinas, pruebas de humo y "Nos estamos
quedando sin tiempo, tenemos un día".
**Resultado:** `scripts/sala/` (`sala.env.104m`, `en-todas.sh`, `gradle.sh`, `slice2java-docker.sh`) y `docs/despliegue-sala.md`.

## 28 y 29-11: mediciones del monolito

*Resumen.* Diagnóstico de los fallos de las corridas: falta de memoria del simulador en P1 y P2, deriva de los relojes entre
máquinas (de ahí la medición del desfase por corrida y `corregir-desfase.py`), dos cadenas de P5 lanzadas a la vez y el traslado de
las métricas al PC. Rediseño de P1 por escalones de velocidad y de P2 con la carga de P1 en v = 100.
**Resultado:** PR #16 a #24 y `resultados/104m/monolito/`. Las corridas las ejecutamos nosotros.

## 29-11 (día): documentación y preparación del distribuido

*Resumen y citas.* Limpieza de documentación obsoleta y guía para medir el distribuido. Correcciones mías a la IA: "Se supone que
tendríamos dos instancias de telemetryprocessing no de ingestion" (corrigió la configuración de referencia en el informe y en P6).
Preguntas: "¿Por qué no corrimos P6? ¿En el distribuido hay que correrlo?" y "La precarga no usa workers, ¿cierto?".

## 29-11 (noche): informe de resultados

Prompts literales de esta sesión, sobre el informe en Google Docs:

1. "Ya hicimos las pruebas con el distribuido, surgieron varios problemas porque el monolito fue mejor en las pruebas. Entonces
   hicimos dos mediciones: La primera es la base, con la configuración original (que tenía un defecto de configuración en
   OperativeStorage). La segunda es con el pool configurado, para P1 (v=60 y v=100), P2, P4 y P5 con carga alta. Las pruebas P3,
   P5 nominal y P7 se reportarían una sola vez, indicando que no dependen del cambio. Revisa el repositorio y dime si encuentras:
   1. Las mediciones de la primera version 2. La explicación de por qué fue peor. Y si encuentras las mediciones, necesito
   actualizar el informe de resultados."
2. "Listo, ya estan las segundas mediciones. Puedes actualizar el informe"
3. "Actualizaste la tabla general 5.4, pero no se ve el distribuido con pool en las tablas especificas. ¿Fue intencional?"
4. "Ahora estaría bien generar mas graficas (o mejores) y explicarlas bien en el informe"
5. "Faltan 2 cosas por hacer en el informe: 1. Conclusiones 2. Anexo de IAG [...] me gustaria ponerlos en el repo, y en el
   informe poner una declaración transparente del uso de herramientas de Inteligencia Artificial Generativa y registro de los
   prompts relevantes utilizados. Después, puedes incluir los scripts de creacion de charts en scripts/ y también puedes revisar
   el repo y decirme si hay carpetas o archivos que podemos eliminar o limpiar previo a la entrega."

**Resultado:** columnas del distribuido (base y con pool) en las tablas de la Sección 5, la explicación del defecto de
OperativeStorage (tomada del commit `b95d498` y del registro del equipo, no inferida por la IA), seis gráficas con
`scripts/graficas/graficas.py`, el borrador de las conclusiones y este registro. Revisé cada cambio en el documento; las
gráficas se generan desde los CSV del repositorio.
