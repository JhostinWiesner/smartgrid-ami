package co.edu.smartgrid.simulador.borde;

import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.ReporteCampo;

import java.time.Instant;
import java.util.UUID;
import java.util.function.Function;

/** Tipo de mensaje que guarda un {@link Outbox}: cómo se serializa, su id y su instante de emisión. */
public record TipoMensaje<T>(Class<T> clase, Function<T, UUID> id, Function<T, Instant> emitidoEn) {

    /** Lotes de telemetría (outbox de cada Macrometer). */
    public static final TipoMensaje<LoteDatagramas> LOTE =
            new TipoMensaje<>(LoteDatagramas.class, LoteDatagramas::loteId, LoteDatagramas::emitidoEn);

    /** Reportes de campo (outbox de cada terminal de campo). */
    public static final TipoMensaje<ReporteCampo> REPORTE =
            new TipoMensaje<>(ReporteCampo.class, ReporteCampo::id, ReporteCampo::emitidoEn);
}
