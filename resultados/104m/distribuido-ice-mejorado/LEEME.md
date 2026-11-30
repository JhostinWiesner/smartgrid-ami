# Distribuido con el thread pool de OperativeStorage configurado

Misma configuración que `../distribuido/` (modo `ice`, 1 Ingestion, 2 Processing, mismos pools y mismo simulador), con un
único cambio de código: `OperativeStorage` aplica `Ice.ThreadPool.Server.Size/SizeMax` (8 y 32, de `sala.env`). Antes no
configuraba el pool, Ice usaba un solo hilo y serializaba las llamadas de todas las instancias de Processing.

- Código: P1 y P2 con la rama `fix/operative-storage-pool` (commit `7e467da`); P4 y P5 con `main` tras fusionarla (`b370a4b`, mismo código de OperativeStorage). Fecha: 2026-11-29, sala 104M.
- Solo P1 (v = 60 y v = 100), P2, P4 y P5 con carga alta (k = 100, v = 30), con 2 repeticiones. P3, P5 nominal y P7 no se repitieron: no dependen del cambio (carga nominal o ruta distinta).
- Las salidas se escribieron en una carpeta aparte; los datos de `../distribuido/` no se tocaron.
- Los recursos (`recursos/`) quedaron incompletos: varias conexiones ssh de recolección fallaron por tiempo de espera.
