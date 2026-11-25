-- ADR 0016 — Analítica: resultados sin datos y estado de la ejecución.
--
-- 1. Un transformador cuyo macromedidor no tiene lecturas (o tiene energía cero) no tiene pérdidas, porcentaje ni
--    clasificación definidos (calidad SIN_DATOS_MACROMEDIDOR en comun): se guardan nulos, sin centinelas.
-- 2. La ejecución del análisis se lanza en segundo plano: necesita estado y, si falla, el motivo.
ALTER TABLE analitica.balance_transformador ALTER COLUMN perdidas_kwh DROP NOT NULL;
ALTER TABLE analitica.balance_transformador ALTER COLUMN porcentaje_perdidas DROP NOT NULL;
ALTER TABLE analitica.balance_transformador ALTER COLUMN clasificacion DROP NOT NULL;

ALTER TABLE analitica.ejecucion
    ADD COLUMN estado text NOT NULL DEFAULT 'EN_CURSO' CHECK (estado IN ('EN_CURSO', 'COMPLETADA', 'FALLIDA'));
ALTER TABLE analitica.ejecucion ADD COLUMN error text;
