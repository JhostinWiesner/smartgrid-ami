-- Vacía los datos de tiempo real entre corridas de los experimentos (QAW 1, 2, 3 y 6).
-- No toca el catálogo ni el año histórico precargado (analitica), que tarda en cargarse.
-- En una base recién creada todavía no hay migraciones aplicadas (las aplica el primer nodo que arranca): no hay nada que limpiar.
DO $$
BEGIN
    IF to_regclass('operacion.lectura') IS NOT NULL THEN
        TRUNCATE operacion.lectura, operacion.evento, operacion.estado_actual, operacion.cambio_estado
            RESTART IDENTITY;
    END IF;
END
$$;
