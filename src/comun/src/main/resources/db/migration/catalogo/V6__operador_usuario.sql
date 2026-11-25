-- ADR 0016 — Enlace del operador con su usuario. Sin clave foránea: en el distribuido el catálogo y las
-- organizaciones estarán en bases distintas.
ALTER TABLE catalogo.operador ADD COLUMN usuario_id text UNIQUE;
