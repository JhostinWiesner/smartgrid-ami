-- ADR 0016 — OrganizationDB: usuarios del COD.
-- Roles fijos, sin editor de permisos. Los usuarios iniciales los carga la aplicación al arrancar
-- (comun: config/usuarios.csv; solo contraseñas de desarrollo).
CREATE SCHEMA IF NOT EXISTS organizacion;

CREATE TABLE organizacion.usuario (
    usuario_id   text PRIMARY KEY,                  -- nombre de usuario para iniciar sesión
    nombre       text NOT NULL,
    rol          text NOT NULL CHECK (rol IN ('ADMINISTRADOR', 'OPERADOR', 'ANALISTA_PERDIDAS')),
    hash_clave   text NOT NULL,                     -- BCrypt
    activo       boolean NOT NULL DEFAULT true,
    creado_en    timestamptz NOT NULL DEFAULT clock_timestamp()
);
