# Resultados de las mediciones

Salidas agregadas de las pruebas P1 a P7 ([plan experimental](../docs/plan-experimental.md)). Sala 104M, 2026-11-28 y 2026-11-29.

| Carpeta | Contenido |
|---|---|
| `104m/monolito/` | Monolito: P1, P3, P4, P5 y P7 (un trabajador) |
| `104m/distribuido/` | Distribuido, primera medición (con el defecto del pool de OperativeStorage; ver su `LEEME.md`): P1 a P5 y P7 |
| `104m/distribuido-ice-mejorado/` | Distribuido con el pool corregido: P1 (v = 60 y 100), P2, P4 y P5 con carga alta |
| `104m/graficas/` | Gráficas de la Sección 5 del informe; se regeneran con `python3 scripts/graficas/graficas.py` (requiere matplotlib) |

Cada carpeta de corrida lleva `config.env` (commit, pools, instancias), `metricas/` y `recursos/`; los registros crudos de emitidos no
se versionan. P6 no se ejecutó (se reporta por conteo de componentes). Todas las cifras son de 2 repeticiones por configuración (P7, una).
