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
