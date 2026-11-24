package co.edu.smartgrid.comun.balance;

/** Calidad de los datos con que se calculó el balance de un transformador en un mes. */
public enum CalidadDatos {
    /** Macromedidor y todos los medidores tienen datos. */
    COMPLETO,
    /** Falta algún medidor: se calcula con los disponibles y se marca. */
    INCOMPLETO,
    /** Sin lecturas del macromedidor o energía inyectada cero: porcentaje y clasificación no definidos. */
    SIN_DATOS_MACROMEDIDOR
}
