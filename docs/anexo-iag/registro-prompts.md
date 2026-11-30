# Registro de prompts (anexo IAG)

Registro de las instrucciones dadas al agente (Claude Code, modelo Sonnet 5.5).

## 2026-11-24 — Prompt inicial del proyecto (Fases 0, 1 y 2)

````text
Eres el agente de implementación del proyecto final Smart Grid AMI (Ingeniería de Software IV).
Trabaja por fases y DETENTE al final de cada una para que yo revise. Empieza en modo plan:
antes de crear archivos, muéstrame el plan de la Fase 0.

## Contexto
- El sistema recibe telemetría AMI de medidores inteligentes y macromedidores, calcula el estado
  de la red (R4) y el balance energético mensual con las pérdidas no técnicas (R7). Alcance: solo R4 y R7.
- Habrá dos backends con el mismo comportamiento externo: src/monolito-base (síncrono, sin colas ni
  Observer: es la línea base experimental) y src/arquitectura-distribuida (con patrones). Hoy NO se implementan.
- Hoy se implementan src/comun (lógica de dominio pura compartida por ambos backends) y
  src/simulador-ami (generador de carga).

## Restricciones técnicas
- Java 17 (toolchain; no Java 21, por compatibilidad con ZeroC Ice). Gradle con Groovy DSL y wrapper.
  Proyecto multimódulo: settings.gradle en la raíz incluye los módulos y fija projectDir en src/<módulo>.
- comun: Java puro, sin Spring. Dependencias: JUnit 5, AssertJ, Apache Commons CSV. Usa BigDecimal para kWh.
- simulador-ami: Java puro con plugin application, java.net.http.HttpClient y Jackson. Sin Spring.
  Concurrencia con ScheduledExecutorService (no hay hilos virtuales en Java 17).
- Cualquier dependencia nueva requiere un ADR.
- Tiempo: se guarda y transmite en UTC (Instant). Los timestamps del dataset no traen zona y se
  interpretan como UTC. La presentación (más adelante) será en America/Bogota.
- El archivo telemetria_ami_piloto.csv (47 GB) NO está en el repositorio. Nunca intentes leerlo completo.

## Datos disponibles en data/
- circuitos.csv (4 filas): circuit_id, nombre, subestacion_id, zona, tension_nominal_kv. Una zona por circuito.
- transformadores.csv (80): transformer_id, circuit_id, macromedidor_id, capacidad_kva, latitud, longitud, barrio.
  El macromedidor transmite con meter_id = macromedidor_id (MACRO-T-xxx) y NO está en medidores.csv.
- medidores.csv (640): meter_id, transformer_id, tipo_usuario, latitud, longitud, estrato.
- eventos_cuadrillas.csv (7): id_reporte, fecha_hora, tecnico_id (en realidad es el código de la cuadrilla),
  transformer_id, meter_id, tipo_evento, prioridad, estado_atencion.
- balance_mensual_referencia.csv (960 = 80 transformadores x 12 meses): mes, nombre_mes, circuit_id,
  transformer_id, energia_inyectada_kwh, energia_registrada_medidores_kwh, perdidas_totales_kwh,
  porcentaje_perdidas, clasificacion_analitica.
- muestras/lecturas_inicio_mes.csv: primera lectura de cada mes de los 720 dispositivos más la última de 2025.
  Columnas de la telemetría: meter_id, transformer_id, timestamp, voltaje_rms, potencia_activa_kw,
  energia_acumulada_kwh, codigo_evento. Intervalo real del dataset: 30 s.

## Reglas de dominio ya decididas (no las cambies; si ves un problema, avísame)
1. Energía mensual de un dispositivo = acumulado de la primera lectura del mes siguiente − acumulado de
   la primera lectura del mes. Diciembre: última lectura del año − primera de diciembre.
2. Pérdida(T,m) = E(macromedidor de T, m) − suma de E(medidores de T, m).
   %Pérdida = Pérdida / E(macromedidor) × 100, redondeado a 2 decimales.
3. Balance de un circuito = suma de los balances de sus transformadores.
4. Clasificación: %Pérdida > 10 → "ALTO RIESGO (Pérdidas no técnicas / Fraude severo)";
   si no → "NORMAL (Pérdidas técnicas operativas)". Usa exactamente esos textos.
5. Transformador crítico: ALTO RIESGO en 2 o más meses consecutivos.
   Circuito crítico: contiene al menos un transformador crítico.
6. Estados de R4: NORMAL, ADVERTENCIA, CORTE, SOSPECHA_FRAUDE. Códigos de evento → estado:
   NORMAL→NORMAL, VOLTAGE_SAG→ADVERTENCIA, OVERLOAD→ADVERTENCIA, LAST_GASP→CORTE,
   TAMPER_ALARM→SOSPECHA_FRAUDE. Severidad: CORTE > SOSPECHA_FRAUDE > ADVERTENCIA > NORMAL.
   Estado de un dispositivo = el de su último datagrama; de un transformador = el más severo de sus
   dispositivos; de un circuito = el más severo de sus transformadores.
   La tabla código→estado y la severidad van en un archivo de configuración, no en condicionales
   (un tipo de evento nuevo no debe requerir cambiar código).
7. Valores de validación conocidos: T-101, enero → inyectada 30582.36 kWh, registrada 29516.12 kWh,
   pérdidas 1066.24 kWh, 3.49 %, NORMAL. Tolerancia: ±0.01 kWh por dispositivo del transformador.

## Fase 0 — Esqueleto y documentación (detente al terminar)
- Estructura: src/comun, src/simulador-ami, src/monolito-base y src/arquitectura-distribuida
  (estos dos solo con un build.gradle mínimo que compile), docs/, docs/adr/, docs/diagramas/,
  docs/anexo-iag/, model/, data/.
- .gitignore: build/, .gradle/, .idea/, *.iml, **/telemetria*.csv y las salidas del simulador.
- AGENTS.md (menos de 150 líneas, reglas y no historia): propósito y alcance, estructura del repo,
  comandos de build y pruebas, reglas para agentes (incluida la del archivo de 47 GB y "la lógica de
  dominio va en comun"), enlaces a los ADR y al contrato, y una sección "Estado actual" con una tabla
  módulo | estado | responsable | notas, que se actualiza en cada PR.
- CLAUDE.md con una sola línea: @AGENTS.md
- .claude/settings.json compartido, con una regla deny de lectura para **/telemetria*.csv.
- docs/contrato-datagrama.md: JSON del datagrama (campos de R12 + id UUID + emitidoEn en UTC), lote de
  datagramas, reporte de campo, endpoints (POST /api/v1/datagramas/lote, POST /api/v1/reportes-campo),
  respuestas (aceptado, duplicado, rechazado) y ejemplos. El contrato no depende del transporte.
- docs/adr/0000-plantilla.md (formato MADR: contexto, decisión, alternativas, consecuencias, estado)
  y estos ADR iniciales:
  0001 Java 17 y Gradle Groovy multimódulo · 0002 Spring Boot en los backends; comun y simulador sin Spring ·
  0003 Módulo comun con la lógica de dominio · 0004 Dataset de telemetría fuera del repositorio ·
  0005 Tiempo en UTC, presentación en America/Bogota · 0006 Método de energía mensual (validado con T-101) ·
  0007 Umbral del 10 % y definición de crítico · 0008 Códigos de evento y estados en configuración ·
  0009 Monolito síncrono sin colas, consola por polling · 0010 JDBC + COPY + Flyway + PostgreSQL 16 (sin JPA) ·
  0011 Kafka en la arquitectura distribuida (estado: Propuesto) · 0012 Dispositivos sintéticos para
  ráfagas y precarga del año con medición aparte · 0013 Trade-off aceptado: PersistenceAPI como límite
  conocido · 0014 Resultados de R7 expuestos hacia la COD.
- docs/arquitectura.md: visión general (contexto, nodos, módulos) con enlaces a los ADR. Solo esqueleto.
- docs/anexo-iag/registro-prompts.md: guarda este prompt con la fecha.
- .github/workflows/build.yml que ejecute ./gradlew build.
- Verifica que ./gradlew build pase.

## Fase 1 — src/comun (detente al terminar)
- Desarrollo guiado por pruebas: escribe primero la prueba de T-101 en enero con lecturas_inicio_mes.csv,
  luego implementa hasta que pase.
- Contenido: modelo (Datagrama, Dispositivo, Transformador, Circuito, CodigoEvento, EstadoOperativo),
  lectura de la topología desde los CSV, reglas de estado desde configuración, cálculo de energía mensual,
  balance, porcentaje, clasificación y críticos. Todo como funciones puras, sin red ni base de datos.
- Prueba final: compara las 960 filas contra balance_mensual_referencia.csv. Si alguna no coincide,
  repórtamela con los valores; no ajustes la regla para que pase.

## Fase 2 — src/simulador-ami (detente al terminar)
- Carga la topología de data/. Cada dispositivo emite cada 30 s (configurable) con valores plausibles:
  voltaje alrededor de 120 V, potencia según tipo_usuario, acumulado creciente y coherente; el
  macromedidor ≈ suma de sus medidores más unas pérdidas técnicas de ~3.3 %.
- Factor k de escala: agrega dispositivos sintéticos sobre los mismos transformadores.
- Envío por lotes de tamaño configurable a través de una interfaz Transporte, con dos implementaciones:
  HTTP/JSON según el contrato, y archivo/consola para probar sin backend.
- Eventos de prueba: LAST_GASP de todos los dispositivos de un circuito, OVERLOAD, VOLTAGE_SAG y
  TAMPER_ALARM puntuales, y reportes de terminal de campo con los tipos de eventos_cuadrillas.csv.
- Outbox: los lotes no confirmados se reintentan con backoff y se guardan en un archivo local para
  sobrevivir a un reinicio. Simulación de corte de red: un grupo de dispositivos sin conexión X segundos.
- Registro de emitidos en CSV (id, dispositivo, código, emitidoEn, confirmadoEn, intentos) para
  conciliar pérdidas y latencias.
- Reproducible: semilla fija y parámetros por línea de comandos (velocidad, k, duración, URL, escenario).

## En todas las fases
- Commits pequeños con mensajes en español (feat:, test:, docs:, chore:). No hagas push.
- Al cerrar cada fase, actualiza "Estado actual" en AGENTS.md y agrega una entrada en
  docs/anexo-iag/registro-prompts.md.
- Si una decisión no está en este prompt ni en los ADR, pregúntame antes de tomarla.
````

## 2026-11-24 — Respuestas a las preguntas del plan de la Fase 0

````text
1. JDK: opción (a). Ya está instalado el JDK 17. Si el toolchain no lo detecta, la ruta va en el
   gradle.properties del usuario (%USERPROFILE%\.gradle\gradle.properties), no en el del repo.
   En AGENTS.md y en el README indica que se requiere JDK 17. En CI usa actions/setup-java con 17.
2. Responsable: JhostinWiesner en comun y simulador-ami; "Por asignar" en monolito-base y
   arquitectura-distribuida.
3. ADR 0009–0014: no dejes TODO. Usa este contenido: (0009 monolito síncrono con polling cada 1–2 s;
   0010 JDBC/COPY/Flyway/PostgreSQL 16, cursor en streaming; 0011 Kafka KRaft 3 brokers, tópicos y
   claves, pendiente frente a ZeroC Ice; 0012 factor k = 10, 50, 100 y precarga con medición aparte;
   0013 PersistenceAPI instancia única sin estado; 0014 R7 expuesto a la COD mediante interfaz provista.)
4. Campos de R12: la lista es correcta; usar camelCase. El timestamp va en ISO-8601 UTC; anotar en el
   contrato que R12 lo expresa como YYYY-MM-DD HH24:MI:SS y que el dataset lo trae así, sin zona,
   interpretado como UTC. Agregar id (UUID) y emitidoEn (ISO-8601 UTC).
Corrección sobre los datos: telemetria_ami_piloto.csv está ordenada por mes, dentro de cada mes por
dispositivo (primero los 640 medidores, después los 80 macromedidores) y luego por tiempo.
````
(Resumido aquí; el contenido completo de cada ADR está en `docs/adr/`.)

## Cierre de la Fase 0 — 2026-11-24
Resultado: estructura multimódulo, wrapper Gradle 8.14.3, AGENTS.md/CLAUDE.md, `.claude/settings.json`,
contrato, ADR 0000–0014, `arquitectura.md` y CI. `./gradlew build` en verde con JDK 17.

## 2026-11-24 — Respuestas a los pendientes de la Fase 0 (inicio de la Fase 1)

````text
1. Reportes de campo: el terminal NO envía texto libre ni prioridad (R1: eventos parametrizados); envía un
   código de un catálogo cerrado y el sistema asigna categoría, prioridad y efecto sobre el estado. Catálogo
   en configuración (mismo mecanismo del ADR 0008) con 8 códigos: FUSIBLE_PRIMARIO_FUNDIDO (técnico, Alta,
   CORTE), SOBRECARGA_TERMICA_TRANSFORMADOR (técnico, Media, ADVERTENCIA), ACEITE_DIELECTRICO_DEGRADADO
   (técnico, Media, ADVERTENCIA), DERIVACION_CLANDESTINA_BYPASS, DERIVACION_NO_AUTORIZADA_ACOMETIDA,
   ACOMETIDA_INDUSTRIAL_INTERVENIDA (Crítica), SELLO_ROTO_BORNERA_MANIPULADA (Crítica),
   ADULTERACION_BORNERA_COMERCIAL (fraude, SOSPECHA_FRAUDE). Texto legible por código. Contrato del reporte:
   id, cuadrillaId, transformadorId, medidorId (opcional), tipoEventoCampo, ocurridoEn, emitidoEn,
   referenciaExterna (opcional). estado_atencion no se usa.
2. MACRO-T101: no modificar el CSV; el cargador de eventos_cuadrillas.csv normaliza MACRO-T<n> a
   MACRO-T-<n> con advertencia; documentar en docs/ (calidad de datos); la ingesta sigue rechazando
   dispositivos inexistentes (caso de prueba con el id sin normalizar).
3. Código de evento desconocido: no se rechaza; se persiste la lectura, se registra CODIGO_DESCONOCIDO con
   prioridad Media, no cambia el estado y se incrementa una métrica. Registrar en el ADR 0008.
4. README sin lista de ADR; docs/adr/README.md con la tabla índice (única fuente), enlazado desde README y
   AGENTS.md.
Fase 1: agregar prueba de críticos (T-102, T-115, T-205, T-308, T-412; 42 meses en ALTO RIESGO; 4 circuitos
críticos). Trabajar en la rama feat/comun, con PR hacia main.
````

## 2026-11-24 — Corrección de la regla de energía (Fase 1)

Contexto: la regla del acumulado dio hasta 0.51 kWh de diferencia frente a la referencia (informe del agente).

````text
Resolví la discrepancia. La referencia NO usa el acumulado: integra la potencia. Con todas las lecturas de
enero de T-101, Σ potencia_activa_kw × 30 s da 30582.36 kWh en el macromedidor (exacto) y 29516.11 en los
medidores (0.01 de diferencia, por suma en coma flotante en awk).
1. ADR 0006: energía mensual = Σ potencia_activa_kw × 30 s = Σ potencia / 120 (kWh). Registrar el acumulado
   como alternativa descartada, con la evidencia.
2. Suma exacta en vatios enteros (long) y conversión a kWh al final con BigDecimal /120000, HALF_UP a 2
   decimales. Probar si se redondea cada dispositivo antes de sumar o solo el total; quedarse con la variante
   que reproduzca las 960 filas.
3. Nueva muestra data/muestras/potencia_mensual.csv (meter_id, transformer_id, mes, suma_potencia_w,
   lecturas). Las pruebas de referencia la usan; lecturas_inicio_mes.csv puede quedar como prueba de coherencia.
4. Tolerancia: energías y porcentaje ±0.01, clasificación 960/960, críticos exactos. Reportar filas fuera.
5. Prueba unitaria de la integración con una serie sintética.
6. Simulador (Fase 2): el acumulado emitido debe ser la integral de la potencia emitida.
Decisiones: mes con dispositivos incompletos: calcularlo y marcarlo incompleto (no omitirlo). Energía
inyectada cero: no lanzar excepción; marcar sin_datos_macromedidor y continuar. Clasificación sobre el
porcentaje redondeado, UUID determinista desde id_reporte y columna texto_dataset: de acuerdo (agregar
texto_dataset al ADR 0008). Luego cerrar la Fase 1 en el registro del Anexo IAG.
````

## Cierre de la Fase 1 — 2026-11-24
Resultado: módulo `comun` con modelo, topología, reglas de estado y catálogo de campo en configuración,
integración exacta de potencia (`AcumuladorPotencia`, `EnergiaMensual`), balance con marcas de calidad
(`CalidadDatos`), clasificación y críticos. 37 pruebas en verde: T-101 (energía inyectada exacta 30582.36),
las 960 filas dentro de ±0.01 frente a la referencia con clasificación 960/960, críticos T-102, T-115, T-205,
T-308 y T-412 (42 meses; 4 circuitos críticos), estados y casos de datos incompletos.
Variante de redondeo adoptada: todo desde vatios exactos y redondeo solo al final (ADR 0006).
Ajuste propio del agente: la prueba de coherencia acumulado/integral usa tolerancia de 1 kWh (máximo
observado 0.51 kWh en MACRO-T-217, junio), por el redondeo a 2 decimales del acumulado.

## 2026-11-24 — Fase 2: simulador-ami (rama feat/simulador)

````text
Continúa con la Fase 2 (src/simulador-ami) en la rama feat/simulador, según el prompt inicial (está en
docs/anexo-iag/registro-prompts.md). Ten en cuenta lo que cambió desde entonces:

1. Reutiliza comun: topología (incluida la normalización MACRO-T<n> → MACRO-T-<n>), modelo, códigos de evento y
   catálogo de eventos de campo. No dupliques cargadores ni modelos en el simulador.
2. Coherencia energética (ADR 0006): el acumulado que emite cada dispositivo es la integral exacta de la potencia
   que emite (acumulado += potencia / 120 por cada intervalo de 30 s), sin sumar incrementos redondeados. El
   macromedidor ≈ suma de sus medidores más ~3.3 % de pérdidas técnicas.
3. Los reportes de campo envían el código del catálogo (tipoEventoCampo), no texto libre ni prioridad, con los
   campos del contrato actual (id, cuadrillaId, transformadorId, medidorId opcional, ocurridoEn, emitidoEn,
   referenciaExterna opcional al reproducir eventos_cuadrillas.csv).
4. Respeta el contrato vigente en docs/contrato-datagrama.md (camelCase, ISO-8601 en UTC).
5. Los dispositivos sintéticos del factor k deben tener ids distinguibles de los reales y quedar asociados a
   transformadores existentes, para que la ingesta los acepte y se puedan filtrar.
6. Opcional pero útil para los experimentos: un modo que marque transformadores con fraude (consumo no registrado
   en los medidores), para que la consola muestre casos reales de pérdidas.
7. La estructura interna del simulador debe reflejar los nodos de borde del diagrama de despliegue:
   - SmartMeter: genera las lecturas de cada medidor.
   - Macrometer: genera las lecturas del macromedidor y concentra las de los medidores de su transformador.
   - TelemetrySender + Outbox: arma un lote por transformador, lo persiste en el outbox, lo envía al endpoint de
     lotes y lo reintenta hasta recibir confirmación (persistBatch, fetchPending, markAck).
   - MaintenanceAPP: emite los reportes de campo (submitOperation).
   Los medidores NO envían directo a la ingesta: todo pasa por el concentrador de su transformador. El corte de
   red simulado se aplica por macromedidor (deja sin conexión a todo su transformador). Usa estos nombres en las
   clases o paquetes, para que la trazabilidad con el diagrama sea directa.
Al terminar, detente para revisión, actualiza "Estado actual" en AGENTS.md y el registro del Anexo IAG.
````

### Cierre de la Fase 2 — 2026-11-24
Resultado: `simulador-ami` con los nodos de borde SmartMeter, Macrometer, TelemetrySender + Outbox
(`persistBatch`, `fetchPending`, `markAck`; archivo y memoria) y MaintenanceApp (`submitOperation`); transportes
HTTP/JSON, archivo y consola; escenarios (LAST_GASP de un circuito, OVERLOAD, VOLTAGE_SAG, TAMPER_ALARM, reportes de
campo, corte de red por macromedidor, modo fraude); factor k con ids `SYN-<transformador>-<nnnn>`; registro de
emitidos en CSV; semilla y parámetros por línea de comandos. Cambios en `comun`: `LoteDatagramas`,
`RespuestaLote`, `RespuestaReporte`, `DispositivoSintetico` y `Topologia.admiteDispositivo`. 36 pruebas del
simulador (incluida una con un servidor HTTP real) y 40 de `comun`, en verde. Documentación en `docs/simulador.md`.
Decisiones propias del agente: los sintéticos no suman al macromedidor (para no alterar el balance real); ids de
datagrama, lote y reporte deterministas desde la semilla; `--duracion` y los eventos en segundos simulados; el
registro añade la columna `resultado`.

## 2026-11-24 — Revisión de la Fase 2

````text
Revisión de la Fase 2:
- Ids: agrega un identificador de corrida (--corrida; si no se da, se genera al iniciar y se guarda en el
  directorio de salida). Los ids de datagramas, lotes y reportes se derivan de semilla + corrida + dispositivo +
  tick. Al reiniciar sobre la misma salida se reutiliza la corrida (mismos ids, el outbox sigue funcionando); con
  una salida nueva o otro --corrida, los ids cambian. Esto evita que dos experimentos con la misma semilla lleguen
  como duplicados. Documenta y agrega la prueba.
- Reportes de campo: usa el mismo Outbox que la telemetría (en vez de reintentos en memoria), para que también
  tengan entrega confiable.
- LAST_GASP: deja 60 s simulados por defecto; anótalo como supuesto en docs/simulador.md y en el ADR 0012.
- En docs/simulador.md agrega una sección "Uso en experimentos": tasa = (720 × k / intervalo) × velocidad; para el
  escenario QAW 1 usar --velocidad=1 --intervalo=30 con k = 10, 50 y 100; --velocidad=0 solo para buscar la
  saturación; misma semilla y escenario para el monolito y el distribuido, con corridas distintas.
El resto queda aprobado. Al terminar, actualiza AGENTS.md y el registro del Anexo IAG.
````

### Cierre de la revisión de la Fase 2 — 2026-11-24
Resultado: `--corrida` (guardada en `<salida>/corrida.txt`) entra en los ids de datagramas, lotes y reportes; el
`Outbox` compartido guarda también reportes de campo (`persistReport`, `fetchPendingReports`, `markAckReport`) y
`MaintenanceApp` los retoma tras un reinicio; LAST_GASP de 60 s simulados anotado como supuesto en
`docs/simulador.md` y en el ADR 0012; sección "Uso en experimentos" agregada.
Ajuste propio del agente para que la fórmula `720 × k` sea exacta: el factor k agrega `9 × (k−1)` sintéticos por
transformador (antes `8 × (k−1)`, que daba `640 × k + 80`). Los reportes del CSV se re-identifican con la corrida
(`referenciaExterna` conserva el `id_reporte`). Reintento de reportes sin tope de intentos (como los lotes).

## 2026-11-24 — Ajuste del Outbox (Fase 2)

````text
Ajuste al Outbox: debe ser propio de cada dispositivo emisor, como en el diagrama de despliegue.
- Vuelve a una interfaz genérica con los nombres del diagrama (persistBatch, fetchPending, markAck),
  parametrizada por el tipo de mensaje, en lugar de métodos separados para reportes.
- Una instancia por dispositivo: cada Macrometer tiene su outbox (outbox/macro/<MACRO-T-xxx>/) y cada
  terminal de campo el suyo (outbox/terminal/<CUAD-0x>/), propiedad de MaintenanceApp.
- El corte de red simulado de un macromedidor solo afecta a su outbox; los terminales no se ven afectados.
- Al reiniciar, cada dispositivo retoma sus propios pendientes.
- Confirma que los reportes siguen la misma regla que los lotes: 4xx (salvo 408 y 429) es rechazo
  permanente, sin reintentos.
- Actualiza docs/simulador.md (tabla de nodos de borde: el Outbox aparece también en OperatorTerminal)
  y agrega una prueba de que un corte en un macromedidor no retiene lotes de otros transformadores ni
  reportes de campo.
````

### Cierre del ajuste del Outbox — 2026-11-24
Resultado: `Outbox<T>` genérico (`persistBatch`, `fetchPending`, `markAck`, `pendientes`) con `TipoMensaje` (lote o
reporte) y la fábrica `AlmacenOutbox`: un outbox por Macrometer (`outbox/macro/MACRO-T-xxx/`, 80) y uno por terminal
de campo (`outbox/terminal/CUAD-0x/`) que usa `MaintenanceApp`. Cada `TelemetrySender` y cada terminal retoman solo sus
pendientes al reiniciar. Pruebas nuevas: un corte en MACRO-T-101 no retiene lotes de T-102 ni reportes de campo; cada
dispositivo escribe en su propio directorio; reinicio por dispositivo; regla 4xx/408/429/5xx idéntica para lotes y
reportes, con un servidor HTTP programable. 49 pruebas del simulador en verde.
Decisión propia del agente: los outbox de los terminales se identifican por la cuadrilla del reporte (`cuadrillaId`) y
se crean al primer reporte; al reiniciar se descubren por las carpetas existentes en `outbox/terminal/`.

## 2026-11-24 — FieldTerminal y corte de red por terminal (Fase 2)

````text
Dos ajustes más y la Fase 2 queda lista para PR:

1. Clase propia para el terminal de campo, como dispositivo del diagrama: FieldTerminal (es el nombre
   que tendrá el nodo en el diagrama corregido). Una instancia por cuadrilla (CUAD-01 a CUAD-05),
   cada una con su propia MaintenanceApp y su propio Outbox (outbox/terminal/CUAD-0x/), igual que cada
   Macrometer con su TelemetrySender. Las instancias se crean desde la lista de cuadrillas configurada,
   no descubriendo carpetas; al reiniciar, cada una retoma su propio directorio.

2. Cortes de red por terminal: soporta un corte que deje sin conexión a un FieldTerminal durante
   un tiempo (por ejemplo --evento=CORTE_TERMINAL@seg:CUAD-03+dur, con el mismo formato que el corte por
   macromedidor). Los reportes emitidos durante el corte quedan en su outbox y se entregan al volver la
   red. Agrega un escenario que combine un corte de terminal con un reporte de fraude emitido durante el
   corte, y una prueba de que el corte de un terminal no afecta a los demás terminales ni a los
   macromedidores.

Actualiza docs/simulador.md, AGENTS.md y el registro del Anexo IAG. Luego haz push de feat/simulador.
````

### Cierre — 2026-11-24
Resultado: `FieldTerminal` (una instancia por cuadrilla de `--cuadrillas`, por defecto CUAD-01 a CUAD-05) con su propia
`MaintenanceApp` (ahora de un solo terminal) y su propio `Outbox`; se crean desde la lista configurada y cada una retoma su
directorio al reiniciar (las carpetas no listadas se ignoran con una advertencia). Evento `CORTE_TERMINAL@seg:CUAD-03+dur`
(duración obligatoria) y escenario `corte-terminal` (corte de CUAD-03 de 60 a 180 s, reporte de fraude a los 90 s y T-102
con fraude). Los reportes aceptan una cuadrilla explícita (`...:T-101:SM-0002:CUAD-03`); sin ella se elige una con la
semilla. Pruebas nuevas: sintaxis y validación, entrega de lo emitido durante el corte, y que el corte de un terminal no
reintenta ni retiene a los otros cuatro terminales ni a ningún macromedidor. 57 pruebas del simulador en verde.

## 2026-11-24 — Fase 3: monolito-base (rama feat/monolito)

````text
Fase 3: implementación de src/monolito-base, en la rama feat/monolito.
Lee primero AGENTS.md, docs/arquitectura.md, docs/contrato-datagrama.md, docs/simulador.md y los
ADR 0002, 0005–0010, 0012, 0014 y 0015. Empieza en modo plan y detente para que revise el plan.

Es la línea base experimental (ADR 0009): un único proceso Spring Boot, llamadas síncronas en memoria,
una sola base de datos, sin colas, sin Observer, sin distribución de carga. Toda la lógica de dominio
se toma de comun; el monolito solo orquesta E/S, HTTP y persistencia.

Decisiones para esta fase:
1. Recepción: POST /api/v1/datagramas/lote y POST /api/v1/reportes-campo exactamente como el contrato.
   Una transacción por lote: validar con Topologia (RF1.2), insertar lecturas con ON CONFLICT DO NOTHING
   (duplicados por datagrama_id), interpretar eventos con ReglasEstado/InterpretacionEvento (solo los
   códigos distintos de NORMAL van a operacion.evento), actualizar operacion.estado_actual y
   operacion.cambio_estado solo cuando el estado cambia, y responder 200 con la RespuestaLote al final.
   recibido_en lo fija el backend al recibir el lote.
2. Persistencia: JDBC (JdbcClient/JdbcTemplate) con inserciones por lotes, Flyway con las tres
   carpetas de comun (classpath:db/migration/catalogo, operacion, analitica). Al arrancar, carga con
   upsert el catálogo desde data/ y los operadores desde config/operadores.csv.
3. Consola: Thymeleaf + Leaflet en /consola?operador=OP-xx, sin login (usuarios fuera de alcance).
   Polling cada 1 s a GET /api/v1/estado?operador=OP-xx, que devuelve solo los circuitos asignados con
   sus transformadores y estados. Una vista global sin parámetro muestra toda la red.
4. Precarga: comando aparte (perfil o subcomando) que lee la ruta de la variable TELEMETRIA_CSV, la
   recorre en streaming y la carga con COPY (CopyManager de PgJDBC) en analitica.lectura_historica,
   convirtiendo la potencia a vatios enteros. Registra filas y tiempo total. Nunca abras el archivo en
   el agente: prueba con data/muestras.
5. Análisis anual: POST /api/v1/analisis crea una fila en analitica.ejecucion (implementacion =
   MONOLITO, trabajadores = 1) y ejecuta el cálculo de forma secuencial: un cursor JDBC en streaming
   (fetchSize, autocommit en falso) sobre lectura_historica, con AcumuladorPotencia, Balance,
   ClasificacionPerdidas y Criticos de comun. Guarda energia_mensual, balance_transformador,
   balance_circuito y critico, y el tiempo en ejecucion. Nada de SUM/GROUP BY en SQL: la lógica va en
   comun. GET /api/v1/analisis/{id}/balance y /criticos exponen los resultados (ADR 0014), y la consola
   tiene una vista de R7.
6. Despliegue: docker/monolito/docker-compose.yml con la app y PostgreSQL (imagen de versión fija,
   montando docker/postgres/postgresql.conf y un volumen con nombre).
7. Métricas: Actuator + Micrometer con timers de procesamiento por lote. La conciliación y las latencias
   se calculan después con operacion.lectura (emitido_en, recibido_en, persistido_en).
8. Pruebas: Testcontainers con PostgreSQL. Como mínimo: el lote idempotente (reenviar da DUPLICADO),
   un dispositivo inexistente se rechaza y un sintético SYN-* se acepta, un LAST_GASP pone el
   transformador y su circuito en CORTE, el análisis sobre una carga pequeña (con datos derivados de
   data/muestras) da los críticos esperados, y una prueba de extremo a extremo con el simulador
   (transporte HTTP, escenario corto) sin pérdidas.

Si algo no está decidido aquí ni en los ADR, pregúntame. Al terminar: actualiza "Estado actual" en
AGENTS.md (responsable del monolito: JhostinWiesner) y el registro del Anexo IAG.
````

Respuesta del agente: plan de la fase con ocho decisiones pendientes (análisis asíncrono, migración V4, prioridad y
categoría de los códigos de datagrama, efecto de un reporte de campo, sintéticos y estado, críticos, mapa, cambios en
comun).

## 2026-11-24 — Fase 3: plan aprobado con cambios

````text
Plan de la Fase 3 aprobado, con los cambios de abajo. Crea feat/monolito desde main actualizado y
empieza por el ADR 0016. Docker Desktop ya está arrancado.

1. Correcciones al plan
- Spring Boot: la última 3.5.x (compatible con Java 17), no 3.3.
- Prueba del análisis: potencia_w es integer y la suma mensual de un macromedidor (~3.67e9 W) lo
  desborda. Reparte cada suma mensual de potencia_mensual.csv en varias filas que no superen el
  límite de int (por ejemplo, una por día, con el resto en la última), conservando la suma exacta.
- Límite de lote: documenta el máximo de 1000 datagramas en docs/contrato-datagrama.md y verifica
  que el --lote por defecto del simulador sea menor (con k=100 un transformador emite ~901 por tick).
  Un lote por encima del límite sería un rechazo permanente y perdería datos.
- Testcontainers: usa la configuración por defecto de PostgreSQL. El postgresql.conf de 4 GB es solo
  para las máquinas de los experimentos.

2. Decisiones
1. Análisis asíncrono: POST /api/v1/analisis devuelve 202 con el id y corre en un hilo propio;
   GET /api/v1/analisis/{id} da el estado; una segunda corrida simultánea da 409.
2. Migración V4 (carpeta analitica): perdidas_kwh, porcentaje_perdidas y clasificacion pasan a nulos
   en balance_transformador, y ejecucion gana las columnas estado y error. Nada de centinelas.
3. Prioridad y categoría de los códigos de datagrama en estados-evento.csv: LAST_GASP Crítica
   (técnico), TAMPER_ALARM Alta (fraude), VOLTAGE_SAG y OVERLOAD Media (técnico).
4. Retención del estado. Un estado NO siempre se sobrescribe con el siguiente datagrama. Agrega una
   columna "retencion" a estados-evento.csv y eventos-campo.csv:
   - TRANSITORIO (ADVERTENCIA): la siguiente lectura NORMAL del dispositivo lo limpia.
   - HASTA_RESTABLECIMIENTO (CORTE: LAST_GASP, fusible primario fundido): termina cuando el
     dispositivo vuelve a transmitir.
   - PERSISTENTE (SOSPECHA_FRAUDE: TAMPER_ALARM y reportes de fraude): se mantiene hasta que se
     reinicie la operación (la normalización de alarmas está fuera de alcance).
   Un reporte de campo aplica su estado al medidor indicado o, si no hay, al macromedidor del
   transformador. La lógica va en comun (ReglasEstado), con pruebas, y se documenta en el ADR 0008.
5. Sintéticos SYN-*: pasan por el mismo camino que los reales, incluido el cálculo de estado. Si se
   lo saltaran, la prueba de carga mediría un sistema más liviano que el real. Como emiten NORMAL,
   no cambian el mapa salvo que un escenario les dispare eventos.
6. Críticos: para el transformador, primer_mes es el primer mes del primer par consecutivo en ALTO
   RIESGO y meses_alto_riesgo el total; para el circuito, el menor primer_mes de sus transformadores
   críticos y la suma de sus meses.
7. Mapa: teselas de OpenStreetMap con URL configurable y Leaflet 1.9.4 incluido en static/ (sin CDN).
   Sin internet se ven los marcadores sobre fondo vacío.
8. Cambios en comun autorizados: AcumuladorPotencia.agregar con vatios enteros y Potencia.vatios
   exacto; latitud y longitud en Transformador y Dispositivo; prioridad, categoría y retención en la
   configuración.

3. Trazabilidad con el diagrama de despliegue base
El monolito es un solo proceso, pero sus módulos corresponden uno a uno con los componentes del
diagrama base. Usa paquetes con esa correspondencia:
- recepcion → IoT-Receiver (controladores; RecepcionService solo orquesta).
- procesamiento → TelemetryProcessor (validación con Topologia, inserción de lecturas).
- eventos → CriticalEventManager (interpretación de eventos, estado y retención).
- persistencia → PersistenceAPI (repositorios JDBC).
- estado: CurrentStatusCache como un mapa en memoria del proceso con el estado vigente, actualizado
  en la misma transacción que estado_actual, para que GET /api/v1/estado no consulte la base en cada
  polling.
- consola → Monitoring y UI.
- usuarios → Users; esquema organizacion → OrganizationDB.
- precarga → DataIngestor; analitica → DataProcessor; esquema analitica → OLAP-DW.
Todo sigue siendo síncrono y en memoria (ADR 0009): sin colas, sin Observer, sin distribución.

4. Users y OrganizationDB (dentro del alcance, porque están en los diagramas)
- Nuevo esquema "organizacion" en comun (carpeta db/migration/organizacion), migración V5:
  tabla usuario (usuario_id, nombre, rol, hash_clave, activo). Roles fijos: ADMINISTRADOR, OPERADOR,
  ANALISTA_PERDIDAS. Sin editor de permisos.
- Migración V6 (carpeta catalogo): catalogo.operador gana una columna usuario_id que lo enlaza con
  su usuario, sin clave foránea entre esquemas (en el distribuido estarán en bases distintas).
  No edites V1 a V3.
- Spring Security (regístrala en el ADR 0016): login por formulario con sesión, contraseñas con
  BCrypt, cierre de sesión y expiración por inactividad configurable.
- Permisos:
  - OPERADOR: /consola con solo sus circuitos asignados, tomados de la sesión (no hay parámetro
    ?operador=; GET /api/v1/estado también responde según la sesión).
  - ANALISTA_PERDIDAS: /consola/r7 y los endpoints de resultados del análisis.
  - ADMINISTRADOR: ve toda la red, lanza el análisis y gestiona usuarios y asignaciones con un CRUD
    mínimo.
- Los endpoints de recepción (/api/v1/datagramas/lote y /api/v1/reportes-campo) quedan sin login:
  los emisores no son usuarios humanos.
- Carga inicial desde un CSV de configuración en comun: los 30 operadores (OP-01 a OP-30, con sus
  asignaciones de operadores.csv), un administrador y un analista, con contraseñas de desarrollo
  documentadas en docs/monolito.md (no para producción).

5. Pruebas (además de las del plan)
- Retención: un TAMPER_ALARM seguido de NORMAL deja SOSPECHA_FRAUDE; un VOLTAGE_SAG seguido de NORMAL
  vuelve a NORMAL; un LAST_GASP termina cuando el dispositivo vuelve a transmitir.
- Sintéticos: un LAST_GASP de un SYN-* cambia el estado igual que uno real.
- Seguridad: un operador solo recibe sus circuitos; un operador no puede ver /consola/r7; los
  endpoints de recepción funcionan sin sesión.
- La prueba del escenario 3 inicia sesión con cada uno de los 30 operadores antes de medir.

6. Orden de commits
1. ADR 0016. 2. comun (vatios, coordenadas, prioridad, categoría y retención). 3. Migraciones V4 a V6.
4. Esqueleto Boot con Flyway (cuatro carpetas: catalogo, operacion, analitica, organizacion) y
carga del catálogo y los usuarios. 5. Seguridad. 6. Recepción de lotes. 7. Reportes de campo.
8. Consola. 9. Precarga. 10. Análisis y vista de R7. 11. Docker. 12. Métricas.
13. Prueba de extremo a extremo. 14. Documentación.

7. Documentación al cerrar
- docs/monolito.md: arquitectura del monolito, tabla "componente del diagrama base → paquete",
  desviación única (un proceso y un PostgreSQL, como exige el enunciado), cómo ejecutarlo, la
  precarga, el análisis y los usuarios de desarrollo.
- docs/arquitectura.md: Users y OrganizationDB ya están dentro del alcance; la consola usa la sesión.
- ADR 0008 (retención) y ADR 0016 (dependencias y decisiones del monolito).
- AGENTS.md ("Estado actual": monolito-base, responsable JhostinWiesner) y el registro del Anexo IAG.

Detente después de los commits 1 a 5 para que revise antes de seguir con la recepción.
````

### Avance de la Fase 3 — commits 1 a 5 (2026-11-24)
Resultado: ADR 0016; `comun` con retención del estado en dos capas (`EstadoDispositivo`, `ReglasEstado.aplicarDatagrama` y
`aplicarReporte`), `Potencia.vatios` exacto, `AcumuladorPotencia.agregar` en vatios, coordenadas y usuarios iniciales;
migraciones V4 a V7; esqueleto Spring Boot 3.5.16 con Flyway (cuatro carpetas), carga del catálogo y de los usuarios; y
seguridad (login por formulario, roles, HTTP Basic para scripts, CRUD mínimo). 65 pruebas de `comun`, 57 del simulador y 54
del monolito (Testcontainers con PostgreSQL 16.6), en verde.
Decisiones propias del agente: **V7** (`operacion.estado_actual.estado_persistente`) para guardar la capa persistente del
estado, no prevista en el plan; operadores y asignaciones iniciales solo se crean si no existen (lo que el administrador
cambie no se revierte al reiniciar); el límite de lote es 1000 inclusive y el simulador rechaza `--lote` mayor (el valor por
defecto, 1000, es igual al límite, no menor); sin la extensión `thymeleaf-extras-springsecurity` (los datos de la barra los
da `PlantillaAdvice`).

## 2026-11-24 — Fase 3: ajustes y continuación hasta el commit 14

````text
Commits 1 a 5 aprobados. Dos ajustes antes de seguir:
1. Permite que ANALISTA_PERDIDAS también lance el análisis (POST /api/v1/analisis): en R7 y en el
   CU-10 es el actor que estima el balance. Ajusta la prueba de permisos.
2. Documenta en docs/monolito.md que HTTP Basic recalcula BCrypt en cada petición y no crea sesión:
   úsalo solo para operaciones ocasionales desde scripts. Los clientes que consultan seguido (las 30
   consolas del escenario 3) inician sesión por formulario una vez y reutilizan la cookie JSESSIONID.
   La prueba del escenario 3 debe hacerlo así.

Luego sigue con el commit 6 (recepción de lotes) y continúa hasta el 14 sin detenerte, salvo que
encuentres algo que contradiga el contrato, los ADR o este plan.
````

### Cierre de la Fase 3 — commits 6 a 14 (2026-11-24)
Resultado: recepción de lotes y reportes de campo (idempotentes, con estado y retención), `CurrentStatusCache`, consola
(sesión, mapa Leaflet local, polling de 1 s, prueba con las 30 consolas por sesión), precarga con `COPY`, análisis anual
secuencial con resultados por API y vista de R7, Docker (app y PostgreSQL 16.6), métricas y prueba de extremo a extremo con
el simulador por HTTP, sin pérdidas. `docs/monolito.md` completo.
Decisiones propias del agente: locks en memoria (no `pg_advisory`) y actualización de la caché después del commit;
instantes a la base como texto ISO (los arreglos de `Timestamp` de PgJDBC usan la zona de la JVM); la ingesta rechaza los
reportes cuyo medidor pertenece a otro transformador (3 de los 7 de `eventos_cuadrillas.csv`; ver calidad-datos.md);
Content-Type no JSON responde 415 (Spring); el controlador PostgreSQL pasó a `implementation` por el `CopyManager`;
`retardo-inicial-ms` solo para probar el 409 del análisis.

## 2026-11-24 — Cierre de la Fase 3

````text
Cierre de la Fase 3:
1. Reportes de cuadrilla con medidor de otro transformador (REP-2025-0211, 0415 y 0814): el dato
   correcto es el transformador. Evidencia: los tres transformadores (T-412, T-308, T-205) empiezan a
   tener pérdidas de ALTO RIESGO exactamente en el mes del reporte según balance_mensual_referencia.csv,
   y los medidores indicados pertenecen a transformadores sin anomalías. Corrección en el cargador de
   eventos_cuadrillas.csv de comun (no en la ingesta): si el medidor no pertenece al transformador,
   se descarta el medidor, se registra una advertencia y el reporte va sin medidorId (el estado se
   aplica al macromedidor del transformador). Actualiza docs/calidad-datos.md con la evidencia y
   agrega la prueba. La ingesta sigue rechazando medidores inconsistentes (RF1.2).
2. Documenta en docs/contrato-datagrama.md que un Content-Type distinto de JSON responde 415 y que el
   simulador lo trata como rechazo permanente.
3. Agrega a docs/monolito.md una sección "Corrida con el dataset completo" con los pasos: levantar
   docker/monolito, precarga con TELEMETRIA_CSV (registrar tiempo), análisis (verificar las 960 filas
   exactas contra la referencia y anotar el tiempo de analitica.ejecucion) y corridas del simulador
   con k = 10, 50 y 100.
Luego actualiza AGENTS.md y el registro del Anexo IAG. No hagas push; lo hago yo.
````

Resultado: `CargadorEventosCuadrillas.cargar(archivo, catalogo, topologia)` descarta el medidor que no pertenece al
transformador (con advertencia) y el simulador lo usa; la ingesta del monolito sigue rechazando medidores inconsistentes
(prueba). Contrato: 415 documentado como rechazo permanente. `docs/monolito.md` con la sección de la corrida completa.
Sin push.


## 2026-11-25 — Ajuste de tiempos del simulador

````text
Ajuste de tiempos en el simulador (antes de cerrar la Fase 3):
1. --inicio por defecto = el instante real de arranque (UTC), en lugar de 2025-01-01.
2. Los reportes de campo reproducidos desde eventos_cuadrillas.csv usan como ocurridoEn el instante
   simulado en que se emiten; la fecha original se conserva como trazabilidad (campo opcional fechaOriginal).
3. Prueba en el monolito: un fusible fundido (CORTE) seguido de lecturas del mismo dispositivo termina el corte.
4. En la consola, rotular la columna de fecha como "desde (hora de la medición)".
Actualiza docs/simulador.md y el contrato si cambian campos.
````

Resultado: `Opciones.inicio` por defecto es `Instant.now()` (a segundos). `MaintenanceApp.reporteDeCsv(csv, ts)` pone el
instante simulado en `ocurridoEn` y la fecha del CSV en `ReporteCampo.fechaOriginal` (nuevo campo opcional, constructor de
8 argumentos conservado; no se persiste, la ingesta no lo usa). Pruebas: simulador (instante simulado y fecha original;
inicio por defecto) y monolito (fusible del CSV con fecha simulada termina con la lectura siguiente; con fecha posterior
no termina). Consola: encabezado "desde (hora de la medición)". Sin push.

## 2026-11-25 — Desempate por instante y cierre de la Fase 3

````text
1. Deja explícita la regla de desempate: una lectura con el mismo instante que el estado vigente NO
   lo termina; solo una estrictamente posterior. Agrega la prueba que lo fija y anótalo en el ADR 0008.
2. Corre ./gradlew build completo (los cuatro módulos) y confirma que todo pasa, incluidas las pruebas
   de extremo a extremo del monolito.
3. Actualiza el conteo de pruebas en AGENTS.md y cierra la Fase 3 en el registro del Anexo IAG.
````

Resultado: el código hacía lo contrario (`esMasNuevo` con `>=`: un empate sí terminaba el estado). `ReglasEstado.aplicarDatagrama`
exige ahora un instante estrictamente posterior (`esPosterior`); `aplicarReporte` conserva `>=`, así el reporte gana el empate
en cualquier orden de llegada. Efecto colateral: dos datagramas con el mismo instante para el mismo dispositivo ya no se pisan
(queda el primero). ADR 0008 actualizado. Pruebas nuevas: 2 en `RetencionEstadoTest` y 1 en `ReporteCampoTest`.
`./gradlew build`: comun 68, simulador-ami 59, monolito-base 120 (incluye `ExtremoAExtremoTest`), arquitectura-distribuida
compila sin pruebas; 0 fallos.

**Cierre de la Fase 3:** monolito-base completo (recepción, reportes de campo, consola, precarga, análisis R7, Docker, métricas,
extremo a extremo), cargador de cuadrillas que corrige el medidor inconsistente, simulador con `--inicio` en hora real y
reportes con instante simulado (`fechaOriginal`), y desempate por instante fijado. Pendiente fuera de esta fase: corrida con
el dataset completo (docs/monolito.md) y la arquitectura distribuida. Sin push.

## 2026-11-27 — Arquitectura distribuida (Alejandro Murillo)

Prompt completo en [prompt-arquitectura-distribuida.md](prompt-arquitectura-distribuida.md) (antes en la raíz del
repositorio) y plan resultante (antes `src/arquitectura-distribuida/IMPLEMENTATION_PLAN.md`; eliminado el 2026-11-29 por desactualizado, queda
en el historial de git). Resultado: commit `6990f24` (Ingestion, Kafka, TelemetryProcessing, COD y OperativeStorage; transporte Ice en
el simulador) y `c4ef74a` (workflow con `slice2java`). Pendiente: Analytics y Worker (R7).

## 2026-11-27 — Documentación de la arquitectura distribuida

Se actualizan `docs/arquitectura.md`, `docs/contrato-datagrama.md` (correspondencia Ice), `docs/simulador.md` (transporte
`ice`), ADR 0011 (aceptado; un broker en el laboratorio) y la tabla de estado de `AGENTS.md`; se retiran los `.DS_Store` y se
ignoran.

## 2026-11-27 — Preparación de la medición en las salas (Tarea 1: Ice en el monolito)

Prompt de seis tareas (Ice en el monolito, COD con varias instancias, despliegue en salas, cliente de E3, métricas y
orquestación). **Tarea 1:** los `.ice` pasaron a un módulo compartido `contratos-ice` (`src/contratos-ice`, antes `common-ice`
y `arquitectura-distribuida/slice`); el monolito recibe por ZeroC Ice con un servant síncrono (`recepcion.ice`) que llama al
mismo `RecepcionService` que HTTP; thread pool configurable; puerto 10000 en el compose. Pruebas nuevas: `RecepcionIceTest`
(4: lote nuevo/duplicado/rechazado, lote mayor al máximo, reporte de campo y registro de emitidos igual por HTTP y por Ice) y
`TelemetryIngestorIceTest` (3: correspondencia de excepciones). ADR 0009, 0016 y 0017 y documentación actualizados.
En esta máquina no hay `slice2java` ni Docker nativo: se usó una imagen Docker con `zeroc-ice-compilers` 3.7.10 y la variable
`SLICE2JAVA` (nueva en `contratos-ice/build.gradle`) apuntando a un script que la invoca.

**Tarea 2 (COD con todas las instancias de TelemetryProcessing):** `CodIceClient` recibe una lista de proxies
(`SMARTGRID_STATE_PUBLISHER_PROXIES`; el proxy único anterior sigue valiendo) y se vuelve a suscribir periódicamente a cada
una; `CodNetworkState` aplica un cambio solo si es más nuevo (por `since`, con el desempate del ADR 0008). El Slice
`ElementState` gana `causeId`, `causeKind` y `causeEmittedAt` (también sirven a la Tarea 4). Pruebas nuevas: 6 de orden
(`CodNetworkStateOrdenTest`), 3 de suscripción con instancias de mentira (`CodSuscripcionVariasInstanciasTest`) y la de 2
instancias reales con 8 particiones y 4 zonas, deteniendo una (`DosInstanciasProcessingConCodTest`).

**Tarea 3 (despliegue en varias máquinas):** endpoints y proxies por variable de entorno (el compose del broker anuncia
`KAFKA_ADVERTISED_HOST`; el COD acepta `SMARTGRID_COD_ICE_PUBLISHED_ENDPOINTS`; Ingestion lee el thread pool del entorno);
`scripts/sala/` con un script por rol (broker-y-base, ingestion, processing, operative-storage, cod, monolito, simulador),
`detener.sh`, `chequeo-previo.sh` (Java 17, reloj ≤ 10 ms, disco, puertos) y `sala.env.ejemplo`; `docs/despliegue-sala.md`.
Prueba: `scripts/sala/pruebas/probar-lib.sh` (24 comprobaciones, también en el workflow; pasó en Git Bash y en Ubuntu/WSL) y
arranque real de todos los roles en una máquina (broker/base, 2 Ingestion, 2 Processing, COD, monolito y simulador k=2 contra
ambos: 14 382 y 14 400 aceptados, 0 pérdidas). Hallazgos corregidos: COD, Processing y OperativeStorage aplicaban conjuntos
distintos de migraciones sobre la misma base (Flyway rechazaba al COD): ahora los tres aplican `catalogo`, `operacion` y
`organizacion`; y `docker-proxy` acepta conexiones antes de que la app esté lista, así que los contenedores se esperan por su
health.

**Tarea 4 (cliente de medición de E3):** `ElementState` (Slice) y las vistas de estado de ambos backends llevan `causaId` y
`causaEmitidoEn`; módulo nuevo `cliente-medicion` (30 operadores, SSE en el distribuido y polling con el intervalo de la consola
en el monolito; CSV de recepciones y resumen con latencia y aciertos por zona) y `scripts/sala/cliente-e3.sh`. Pruebas nuevas:
`CausaEnEstadoTest` (2, monolito), `MedicionTest` (3) y `ResumenTest` (5) del cliente. Verificado de extremo a extremo contra el
distribuido (32 recepciones, p50 213 ms, 100 % de la zona, 0 en otras) y contra el monolito (32, p50 566 ms, 100 %, 0).

**Tarea 5 (métricas y conciliación):** `scripts/metricas/`: `metricas-corrida.sh` (throughput por segundo de `persistido_en` sin
los primeros 60 s, latencia p50/p95/p99 de `persistido_en − emitido_en`, conciliación de `registro-emitidos.csv` contra
`operacion.lectura` y `operacion.evento` con aceptados, duplicados, rechazados, SIN_CONFIRMAR, faltantes y filas repetidas,
y recuperación desde el evento FALLA), `escalones.sh` (carga de saturación y escalado), `muestrear-recursos.sh` (vmstat, docker
stats y procesos por máquina) y `analizar.py`/`escalones.py`/`resumen-recursos.py` (solo biblioteca estándar). Verificado que el
distribuido llena `persistido_en` igual que el monolito (ambos con el `DEFAULT clock_timestamp()` de la base; prueba
`PersistidoEnTest`). Pruebas: `test_analisis.py` (17 casos, también en Ubuntu/WSL), `probar-conciliacion.sh` (20 comprobaciones
con PostgreSQL 16.6 real y casos conocidos) y la corrida k=2 contra ambos backends (14 383 emitidos = 14 383 en la base,
0 pérdidas). Ambos están en el workflow.

**Tarea 6 (orquestación):** `docs/plan-experimental.md` (definición de P1–P6 dada por el usuario; enlazado en arquitectura.md §7) y
`docs/pruebas-sala.md`; `scripts/pruebas/` con `corrida.sh`, `p1` a `p6`, `matar.sh`, `marcar-evento.sh` y `agregar.py`.
Probado en una sola máquina con k pequeño: P1 contra el monolito (0 pérdidas) y P4 contra el distribuido con SIGKILL a una
instancia de Processing (0 pérdidas, 38/38 críticos registrados una vez; el primer intento mostró que el drenado debía esperar
el rebalanceo de Kafka). P2, P3, P5 y P6, el monolito en P4 y la ejecución con varias máquinas (ssh) no se probaron.

## 2026-11-28 — Revisión de la documentación y plan de ejecución (Fase A)

Revisión completa de los `.md` contra el código; el plan está en `.claude/plan-ejecucion.md`. **Fase A (rama
`docs/correcciones-revision`):** contrato (retención del estado y desempate en lugar de «último datagrama»), corridas del monolito
por Ice, 16 particiones (no 24), módulos del ADR 0001, actualizaciones de los ADR 0002 y 0015, V4 a V7 en el ADR 0016, README con
`slice2java` y Docker, enlaces en README y AGENTS, `ARCHITECTURE.md` con varias instancias, y el plan inicial del distribuido
movido a `docs/anexo-iag/` como histórico (eliminado el 2026-11-29; queda en el historial de git). Conteo de pruebas medido con JDK 17: comun 68, simulador-ami 61,
cliente-medicion 8; el monolito (127) no se re-verificó por no tener Docker activo. Pendientes de respuesta del usuario: clasificación
Flynn del Worker (SIMD/MIMD) y origen de la exigencia de Ice en el ADR 0017. La corrección del enrutamiento de TAMPER_ALARM (A5) se
documenta junto con su código en la Fase B.

## 2026-11-28 — Fase B: comportamiento del distribuido (rama `fix/distribuido-criticos-metricas`)

Decisiones del usuario D1 y D3 (opción recomendada). **B1:** columna `ruta_prioritaria` en `estados-evento.csv` (true en LAST_GASP y
TAMPER_ALARM); `InterpretacionEvento.rutaPrioritaria()`; Ingestion la usa en lugar de comparar el texto de la prioridad (TAMPER_ALARM,
de prioridad Alta, viajaba por `telemetria`). Pruebas nuevas: 3 en `comun` (71 en total) y 1 en Ingestion. **B2:** ADR 0018; métricas
en Processing (`MetricasProcessing`, micrometer-core, log periódico), Ingestion (`ContadoresIngestion`) y COD (Actuator, solo
administrador). **Hallazgo y corrección:** Ingestion registraba el id como visto antes de publicar en Kafka; si el broker fallaba, el
reintento del emisor recibía `DUPLICATE` y el lote se perdía (contradice E2 y E6). Ahora `IdempotentReceiver.forget` libera los ids
si la publicación falla. Pruebas de Ingestion: 10. Verificado con Docker, módulo por módulo: monolito 129, COD 13 (incluye los dos permisos de Actuator),
Processing 6 y OperativeStorage 1, todas en verde. Una ejecución en paralelo de todos los módulos se detuvo por falta de memoria
y otras fallaron por un bloqueo de OneDrive sobre `build/test-results` (no eran fallos de prueba): conviene correr los módulos de a uno.

## 2026-11-28 — Fase C: R7 en la arquitectura distribuida (rama `feat/r7-distribuido`)

Decisiones del usuario: Worker SIMD (no se cambia `arquitectura.md`) e Ice como requisito del curso (ADR 0017). **Comun:**
`AnalisisAnual` (balances y críticos con detalle, antes dentro del servicio del monolito) y `TransformadorTelemetria` (movido desde el
monolito); el monolito los usa y sus pruebas siguen en verde. **ADR 0019** y contrato `Analytics.ice` tipado. **Desviación respecto
del plan (D2):** una tarea por mes (12) y no por mes y circuito (48): `lectura_historica` no tiene índices (ADR 0015), así que cada
tarea del mismo mes recorrería otra vez toda la partición y el distribuido leería 4 veces más datos que el monolito. Nodos nuevos:
`analytics` (`CoordinadorAnalisis`, `AnalisisServicio`, servants, `EtlIngestor`) y `worker`. COD: API `/api/v1/analisis/**` con el
mismo JSON del monolito y vista `/consola/r7`. Compose: servicio `dw` (perfil `dw`, puerto 5435). Scripts de sala: `datawarehouse`,
`analytics`, `worker` y `precarga-distribuido`. Pruebas nuevas: `AnalisisAnualTest` (4), `CoordinadorAnalisisTest` (10),
`WorkerTest` (5), `R7DistribuidoTest` (4; **960 filas de la referencia y los 5 críticos con 1 worker, con 2 y con un worker
colgado**), `AnalisisR7Test` (10) y 10 comprobaciones nuevas de `probar-lib.sh`. No se ejecutó con el archivo de 47 GB ni se midió.

**Fase D (preparación de P7, sin mediciones):** `scripts/pruebas/p7-analisis.sh` (lanza el análisis con HTTP Basic en el monolito o en
la COD, espera, verifica contra la referencia y registra la duración), `verificar_r7.py` (8 pruebas) y `agregar_p7.py` (3 pruebas),
ambos en el workflow. Probado contra una API de R7 de mentira (resultado correcto: OK; resultado alterado: DIFERENCIAS); **no se
ejecutó contra los nodos reales ni se midió nada**. La definición de P7 en `plan-experimental.md` es una propuesta pendiente de validar.

## 2026-11-29 — Despliegue y mediciones del distribuido en la sala 104M

Trabajo sobre `main` y la guía de la sala 104M del equipo (`docs/despliegue-sala.md`, `docs/guia-distribuido.md`); un ensayo propio en
la 205M se revirtió por completo a pedido del usuario para quedarse con un solo montaje. **Prueba corta:** reveló que `limpiar_bd`
fallaba en una base recién creada (`schema "operacion" does not exist`, porque ningún nodo había aplicado las migraciones);
`reiniciar-operacion.sql` ahora solo trunca si la tabla existe (PR #27). **Cadena P1 a P5 y P7 del distribuido** (resultados en
`resultados/104m/distribuido/`, 0 pérdidas en todas): el distribuido se saturaba en unas 55.000 lect/s (el monolito, en 167.000) y
duplicar Processing no mejoraba nada (+0,9 %).

**Diagnóstico (hipótesis descartada y causa).** Primera hipótesis: la entrada (Ingestion, una instancia, pool de Ice de 8 a 32); se
descartó midiendo: a v=60 el simulador emitió el 100 % de la carga ofrecida, todo se confirmó con p95 de 342 ms y Ingestion tenía hilos
libres. El retraso se acumulaba en Kafka y las dos instancias de Processing mostraban tiempos por lote muy distintos (81 y 257 ms) con la
CPU de todos los nodos casi libre. Una corrida con `PROCESSING_PERSISTENCE_MODE=jdbc` (una sola, no está en el repositorio) dio
144.000 lect/s y 18,5 ms por lote, lo que ubicó el problema en el salto Processing → OperativeStorage por Ice. **Causa:**
`OperativeStorageIceServer` no configuraba `Ice.ThreadPool.Server.Size/SizeMax`, Ice usa 1 hilo por defecto y serializaba las llamadas
de todo Processing. **Corrección** (PR #29, con prueba): el pool se lee de `SMARTGRID_ICE_POOL_SIZE` y `_SIZE_MAX` (8 y 32, de
`sala.env`) y `operative-storage.sh` los exporta. **Validación** en `resultados/104m/distribuido-ice-mejorado/` (2 repeticiones):
v=60, 144.000 lect/s y p95 de 0,5 s (antes 53.000 y 206 s); v=100, 153.000 lect/s; P2 con 1 y 2 Processing, 99.000 y 152.000 (+54 %);
P4, recuperación de 47,5 s sin pérdidas; P5 con carga alta, 100 % de la zona y E3 p95 de 0,49 s (antes 91 % y 8,3 s). Los datos base
no se tocaron (609 checksums iguales antes y después, salidas en carpeta aparte). P3, P5 nominal y P7 no se repitieron: no dependen
del cambio. **P6 no se ejecutó** por decisión del equipo; se reporta por conteo de componentes y líneas.

**Límites declarados.** Dos repeticiones por configuración; la variante `jdbc` es una sola corrida; en la validación los `recursos/`
quedaron incompletos por tiempos de espera de ssh; la causa del techo común a v=100 (≈150.000 a 168.000 lect/s en ambos) es una
hipótesis sin medir (una sola base PostgreSQL por implementación). Errores propios durante la sesión: `--repeticiones=N --rep-desde=M`
corre N repeticiones desde M (se lanzaron corridas extra de diagnóstico, apartadas en `_diagnostico/` y fuera de los resultados) y un
selector de procesos erróneo invalidó un primer muestreo.

**Documentación de reproducción (misma fecha).** A partir de la pregunta del usuario sobre si el README permitía reproducir los
experimentos y cargar el dataset: sección «Reproducir los experimentos» en el `README.md`, `src/simulador-ami/README.md` y
«Cargar el dataset anual» en `docs/despliegue-sala.md`, con el comando de precarga del monolito que dio un compañero del equipo y los
tiempos que constan en los logs de la sala (monolito 805,4 s y distribuido 811,9 s, 756.864.000 filas). Del origen del primer envío del CSV
a 104m30 no hay registro; el texto solo afirma dónde está hoy. Error propio: una comprobación por ssh incluía leer las primeras líneas
del CSV de 47 GB (regla 1 del proyecto); el sistema la bloqueó y no se repitió.

