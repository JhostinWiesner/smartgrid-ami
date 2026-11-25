package co.edu.smartgrid.monolito.persistencia;

import co.edu.smartgrid.comun.modelo.Circuito;
import co.edu.smartgrid.comun.modelo.Dispositivo;
import co.edu.smartgrid.comun.modelo.Transformador;
import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.comun.usuarios.OperadorConfig;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** PersistenceAPI: catálogo de la red, operadores y asignaciones (esquema {@code catalogo}, ADR 0015). */
@Repository
public class CatalogoRepository {

    private final JdbcTemplate jdbc;

    public CatalogoRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Upsert de circuitos, transformadores y dispositivos reales (los sintéticos SYN-* no se registran). */
    public void guardarRed(Topologia topologia) {
        jdbc.batchUpdate("""
                INSERT INTO catalogo.circuito (circuito_id, nombre, subestacion_id, zona, tension_kv)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (circuito_id) DO UPDATE SET nombre = EXCLUDED.nombre,
                    subestacion_id = EXCLUDED.subestacion_id, zona = EXCLUDED.zona, tension_kv = EXCLUDED.tension_kv
                """, List.copyOf(topologia.circuitos()), 100, (ps, c) -> {
            ps.setString(1, c.id());
            ps.setString(2, c.nombre());
            ps.setString(3, c.subestacionId());
            ps.setString(4, c.zona());
            ps.setBigDecimal(5, c.tensionNominalKv());
        });

        jdbc.batchUpdate("""
                INSERT INTO catalogo.transformador
                    (transformador_id, circuito_id, macromedidor_id, capacidad_kva, latitud, longitud, barrio)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (transformador_id) DO UPDATE SET circuito_id = EXCLUDED.circuito_id,
                    macromedidor_id = EXCLUDED.macromedidor_id, capacidad_kva = EXCLUDED.capacidad_kva,
                    latitud = EXCLUDED.latitud, longitud = EXCLUDED.longitud, barrio = EXCLUDED.barrio
                """, List.copyOf(topologia.transformadores()), 100, (ps, t) -> {
            ps.setString(1, t.id());
            ps.setString(2, t.circuitoId());
            ps.setString(3, t.macromedidorId());
            ps.setBigDecimal(4, t.capacidadKva());
            ps.setDouble(5, t.latitud());
            ps.setDouble(6, t.longitud());
            ps.setString(7, t.barrio());
        });

        jdbc.batchUpdate("""
                INSERT INTO catalogo.dispositivo
                    (dispositivo_id, transformador_id, tipo, tipo_usuario, latitud, longitud, estrato)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (dispositivo_id) DO UPDATE SET transformador_id = EXCLUDED.transformador_id,
                    tipo = EXCLUDED.tipo, tipo_usuario = EXCLUDED.tipo_usuario, latitud = EXCLUDED.latitud,
                    longitud = EXCLUDED.longitud, estrato = EXCLUDED.estrato
                """, List.copyOf(topologia.dispositivos()), 500, (ps, d) -> {
            ps.setString(1, d.id());
            ps.setString(2, d.transformadorId());
            ps.setString(3, d.tipo().name());
            ps.setString(4, d.tipoUsuario());
            setDouble(ps, 5, d.latitud());
            setDouble(ps, 6, d.longitud());
            if (d.estrato() == null) {
                ps.setNull(7, Types.SMALLINT);
            } else {
                ps.setShort(7, d.estrato().shortValue());
            }
        });
    }

    private static void setDouble(java.sql.PreparedStatement ps, int i, Double v) throws java.sql.SQLException {
        if (v == null) {
            ps.setNull(i, Types.DOUBLE);
        } else {
            ps.setDouble(i, v);
        }
    }

    public Set<String> operadoresExistentes() {
        return new HashSet<>(jdbc.queryForList("SELECT operador_id FROM catalogo.operador", String.class));
    }

    /**
     * Upsert de operadores (nombre y, si aún no tiene, su usuario). Las asignaciones iniciales solo se crean para
     * los operadores nuevos: lo que el administrador cambie después no se revierte al reiniciar.
     *
     * @param usuarioDe operador → usuario de sesión (puede devolver nulo)
     */
    public void guardarOperadores(List<OperadorConfig> operadores, java.util.function.Function<String, String> usuarioDe) {
        Set<String> existentes = operadoresExistentes();
        jdbc.batchUpdate("""
                INSERT INTO catalogo.operador (operador_id, nombre, usuario_id) VALUES (?, ?, ?)
                ON CONFLICT (operador_id) DO UPDATE SET nombre = EXCLUDED.nombre,
                    usuario_id = COALESCE(catalogo.operador.usuario_id, EXCLUDED.usuario_id)
                """, operadores, 100, (ps, o) -> {
            ps.setString(1, o.operadorId());
            ps.setString(2, o.nombre());
            ps.setString(3, usuarioDe.apply(o.operadorId()));
        });
        List<OperadorConfig> nuevos = operadores.stream().filter(o -> !existentes.contains(o.operadorId())).toList();
        jdbc.batchUpdate("""
                INSERT INTO catalogo.asignacion (operador_id, circuito_id) VALUES (?, ?)
                ON CONFLICT (operador_id, circuito_id) DO NOTHING
                """, nuevos, 100, (ps, o) -> {
            ps.setString(1, o.operadorId());
            ps.setString(2, o.circuitoId());
        });
    }
}
