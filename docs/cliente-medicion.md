# Cliente de medición de E3 (`src/cliente-medicion`)

Mide la **latencia de notificación** (escenario E3: datagrama → consola de los operadores de la zona) y los **aciertos por
zona** en los dos backends con el mismo cliente. Java puro (sin Spring), `HttpClient` y Jackson.

## Qué hace
1. Inicia sesión por formulario (con CSRF, una vez, como la consola real) con los operadores de `config/usuarios.csv` (hasta 30).
2. **Distribuido:** cada operador abre el stream SSE `GET /api/v1/estado/stream` del COD. **Monolito:** cada operador consulta
   `GET /api/v1/estado` con el **mismo intervalo de polling que la consola real** (se lee del `data-polling` de `/consola`;
   1000 ms por defecto), con un desfase aleatorio por operador como en los navegadores.
3. La primera vista que recibe cada operador es la **línea base** (el estado que ya existía) y no se cuenta. Desde ahí, un
   elemento (transformador o circuito) con un `causaId` nuevo es un **cambio**. Cada cambio lleva el `causaId` y el
   `causaEmitidoEn` del datagrama (o reporte de campo) que lo causó, en ambos backends (SSE del COD y respuesta de
   `/api/v1/estado` del monolito).
4. Registra en `recepciones.csv`: `operador, zona, circuito_operador, tipo_elemento, elemento, estado, causa_id, emitido_en,
   recibido_en, latencia_ms, pertenece_a_zona` (si el elemento es de la zona del operador).

## Resumen y aciertos
`resumen-e3.txt` / `resumen-e3.csv`: latencia p50, p95, p99 y máxima (`recibido_en − emitido_en`), y por zona:
- **zona notificada** = recepciones de operadores de la zona / (operadores de la zona × cambios de esa zona). Objetivo: **100 %**.
- **recibidos en otras zonas**: recepciones en operadores de otra zona. Objetivo: **0**.
- **cambios no recibidos**: con `--esperados=archivo.csv` (`causa_id,tipo_elemento,elemento`, p. ej. de `operacion.cambio_estado`),
  los cambios que no llegaron a ningún operador.

## Uso
```
scripts/sala/cliente-e3.sh --objetivo=distribuido --corrida=dist-k50-r1 --listo=/tmp/listo-e3 &
# cuando exista /tmp/listo-e3 (línea base recibida), arrancar el simulador:
scripts/sala/simulador.sh --objetivo=distribuido --corrida=dist-k50-r1 -- --k=50 ...
# al terminar, detener el cliente (SIGTERM) para que escriba el resumen
```
`./gradlew :cliente-medicion:run --args="--backend=monolito --url=http://IP:8080 --duracion=600"` equivale. Resumir un CSV ya
medido: `cliente-medicion resumen --recepciones=salidas/.../recepciones.csv [--esperados=...]`.

## Notas de medición
- Córralo **en la máquina del simulador**: la latencia resta el `emitidoEn` (reloj del simulador) al instante de recepción (reloj
  del cliente); con relojes distintos entran en el error (ver el chequeo de reloj en [despliegue-sala.md](despliegue-sala.md)).
- En el monolito, la latencia incluye la espera hasta el siguiente polling (en promedio, medio intervalo); eso es lo que mide E3.
- Con polling puede perderse un cambio intermedio si el mismo elemento cambia dos veces entre dos consultas.
- Tras un reinicio del backend el estado vuelve de la base sin causa (`causaId` nulo): esos elementos no se cuentan hasta que
  cambien.
