-- ADR 0008 (retención) y ADR 0016 — Capa persistente del estado de un dispositivo.
-- El estado de un dispositivo tiene dos capas: la vigente (ADVERTENCIA o CORTE, que limpia la siguiente transmisión)
-- y la persistente (SOSPECHA_FRAUDE, hasta reiniciar la operación). `estado` guarda el efectivo (el más severo de las
-- dos) y esta columna la capa persistente; la vigente se reconstruye sin pérdida de información observable.
-- Solo se usa en las filas de tipo DISPOSITIVO; en TRANSFORMADOR y CIRCUITO queda NORMAL.
ALTER TABLE operacion.estado_actual ADD COLUMN estado_persistente text NOT NULL DEFAULT 'NORMAL';
