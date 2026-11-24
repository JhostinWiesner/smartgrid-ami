-- Vacía los datos de tiempo real entre corridas de los experimentos (QAW 1, 2, 3 y 6).
-- No toca el catálogo ni el año histórico precargado (analitica), que tarda en cargarse.
TRUNCATE operacion.lectura, operacion.evento, operacion.estado_actual, operacion.cambio_estado
    RESTART IDENTITY;
