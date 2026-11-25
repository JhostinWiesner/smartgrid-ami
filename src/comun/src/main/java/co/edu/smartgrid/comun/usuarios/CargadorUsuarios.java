package co.edu.smartgrid.comun.usuarios;

import co.edu.smartgrid.comun.csv.Csv;
import org.apache.commons.csv.CSVRecord;

import java.util.List;

/** Carga la configuración inicial de operadores y usuarios (CSV del classpath de este módulo). */
public final class CargadorUsuarios {

    private CargadorUsuarios() { }

    /** Los 30 operadores (OP-01 a OP-30) con el circuito que tienen asignado. */
    public static List<OperadorConfig> operadores() {
        return Csv.leerRecurso("/config/operadores.csv").stream()
                .map(r -> new OperadorConfig(r.get("operador_id"), r.get("nombre"), r.get("circuito_id")))
                .toList();
    }

    /** Un usuario por operador, un administrador y un analista de pérdidas. */
    public static List<UsuarioConfig> usuarios() {
        return Csv.leerRecurso("/config/usuarios.csv").stream().map(CargadorUsuarios::aUsuario).toList();
    }

    private static UsuarioConfig aUsuario(CSVRecord r) {
        String operador = r.isSet("operador_id") && !r.get("operador_id").isBlank() ? r.get("operador_id") : null;
        return new UsuarioConfig(r.get("usuario_id"), r.get("nombre"), Rol.valueOf(r.get("rol")), r.get("clave"),
                operador);
    }
}
