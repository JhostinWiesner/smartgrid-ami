# 0019 R7 en la arquitectura distribuida: Master-Worker

- Estado: Aceptado
- Fecha: 2026-11-28

## Contexto
El análisis anual (R7) del distribuido debe dar el mismo resultado que el del monolito (las 960 filas de
`balance_mensual_referencia.csv` con ±0,01 y los críticos T-102, T-115, T-205, T-308 y T-412) repartiendo el año entre varios
workers (patrón Master-Worker, escenario E5). El algoritmo es el mismo (recorrido completo de la potencia en vatios enteros,
ADR 0006 y 0012); lo que cambia es quién recorre qué. Los resultados llegan a la COD por una interfaz del nodo de analítica
(ADR 0014). Ice es el middleware (ADR 0017).

## Decisión
- **Nodos nuevos:** `analytics` (ReportsCoordinator y ReportsService, Spring Boot + Ice, con la base del DataWarehouse y el
  ETL-Ingestor en el perfil `precarga`) y `worker` (AnalyticsWorker, Java puro + Ice + JDBC; una o más instancias).
- **DataWarehouse:** un PostgreSQL propio (servicio `dw`, puerto 5435) con solo las migraciones de `analitica`. Separa el disco
  del análisis de la ruta de tiempo real.
- **Reparto: una tarea por mes (12).** Cada tarea lee la partición del mes completa (`analitica.lectura_historica_2025_MM`) con un
  cursor en streaming y devuelve la suma de potencia en vatios por dispositivo (`PotenciaMensual`). Los meses son disjuntos, así
  que el resultado final es la unión de los parciales.
- **Los workers piden tareas** (*pull*): el coordinador entrega la siguiente pendiente, lo que balancea la carga sin planificar.
- **El coordinador calcula** balance, clasificación y críticos con `AnalisisAnual` de `comun` cuando llegan los 12 parciales, y
  guarda todo en una transacción. Es la única parte secuencial.
- **Resultados parciales por Ice**, tipados (`PartialResult` con `DeviceMonthSum`), no como texto. Solo el coordinador escribe en
  el DW; los workers solo leen.
- **Tolerancia a fallos:** una tarea sin resultado tras `SMARTGRID_ANALYTICS_TASK_TIMEOUT_MS` (120 s) vuelve a la cola; un
  resultado repetido de la misma tarea se ignora (idempotencia por `taskId`). Una tarea que falla más de 3 veces deja la
  ejecución `FALLIDA`. Si el coordinador se cae, la ejecución queda `FALLIDA` al reiniciar; no se reanuda.
- **Una ejecución a la vez** (como el monolito): una segunda da `AnalysisInProgressException` (HTTP 409 en la COD).
- **`analitica.ejecucion`:** `implementacion = DISTRIBUIDO` y `trabajadores` = workers que entregaron resultados.
- **Formato de resultados hacia la COD:** `ReportsService` devuelve filas con los montos como **texto decimal** (se conserva el
  `BigDecimal`, sin coma flotante) y la COD expone los mismos endpoints y JSON que el monolito.

### Desviación respecto del plan inicial (D2)
El plan proponía una tarea por mes y circuito (48). Se descartó: `lectura_historica` no tiene índices (ADR 0015), así que cada
tarea de un mismo mes recorrería otra vez toda la partición para filtrar su circuito; con 4 circuitos el distribuido leería 4
veces más datos que el monolito y el experimento E5 dejaría de ser comparable. Con una tarea por mes cada fila se lee una vez.
El límite es 12 tareas: con más de 12 workers los sobrantes no tendrían trabajo (el piloto usa hasta 4).

## Alternativas consideradas
- Tarea por mes y circuito (48): ver arriba.
- Que cada worker escriba `energia_mensual` en el DW: reparte la escritura, pero deja al coordinador sin los parciales para
  calcular y exige una barrera por base de datos.
- Resultados parciales como JSON en texto: sin tipo, difícil de validar.
- Reanudar una ejecución tras caer el coordinador: más estado persistente; fuera de alcance.

## Consecuencias
- El análisis distribuido escala hasta 12 workers, con aceleración limitada por el desbalance (12 tareas entre N workers).
- La COD depende del nodo `analytics` para R7 y recibe `503` si no responde.
- La lógica de balances y críticos vive en `comun` (`AnalisisAnual`) y es la misma del monolito.
- Sin dependencias nuevas: Ice, Spring Boot, JDBC, PgJDBC y Flyway ya tienen ADR.
