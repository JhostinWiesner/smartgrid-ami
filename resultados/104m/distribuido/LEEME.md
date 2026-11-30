# Distribuido: primera medición (OperativeStorage sin thread pool de Ice)

Medición del 2026-11-29 en la sala 104M con el commit `5fea17f`/`43d3047`. En ese código `OperativeStorage` no configuraba
`Ice.ThreadPool.Server.Size/SizeMax`; Ice usaba un solo hilo y serializaba las llamadas de persistencia de todo Processing. El
defecto se corrigió en la PR #29 y se volvió a medir en `../distribuido-ice-mejorado/`.

| Resultado | Qué hacer con él |
|---|---|
| P1 con v = 30, 60 y 100; P2; P4; P5 con carga alta (k = 100, v = 30) | **Afectados por el defecto** (el sistema estaba saturado en ~55.000 lect/s). Citarlos como la medición antes de la corrección, no como el rendimiento del distribuido |
| P1 con v = 1 y 10; P3; P5 nominal; P7 | No dependen del defecto (carga por debajo de la saturación, o ruta distinta: P7 no usa Processing ni OperativeStorage). Siguen vigentes |

Los datos de esta carpeta no se modificaron después de la corrida.
