#!/usr/bin/env python3
"""Carga de saturación y escalado a partir de los resumen.csv de varias corridas (solo biblioteca estándar).

  escalones.py saturacion R1/resumen.csv R2/resumen.csv ...   (en orden de carga creciente)
      Primer escalón en que el throughput deja de crecer (menos de --crecimiento-minimo, 5 % por defecto, sobre el
      escalón anterior) o la p95 de la latencia supera --p95-ms (1000 ms por defecto).

  escalado --una R1/resumen.csv,R2/resumen.csv --dos R3/resumen.csv,R4/resumen.csv
      Throughput máximo con 2 instancias dividido el máximo con 1, menos 1 (p. ej. 0,8 = +80 %).
"""
import argparse
import csv
import sys


def leer_resumen(ruta):
    with open(ruta, newline="", encoding="utf-8") as f:
        return {fila[0]: fila[1] for fila in csv.reader(f) if len(fila) >= 2 and fila[0] != "clave"}


def numero(r, clave, defecto=0.0):
    try:
        return float(r.get(clave, defecto))
    except ValueError:
        return defecto


def carga_ofrecida(r, dispositivos_piloto=720):
    """Datagramas/s promedio que ofrece el simulador: 720 · k dispositivos cada `intervalo` s simulados, a `velocidad`."""
    intervalo = numero(r, "intervalo", 30.0) or 30.0
    return dispositivos_piloto * numero(r, "k", 1.0) * numero(r, "velocidad", 1.0) / intervalo


def saturacion(escalones, crecimiento_minimo=0.05, p95_ms=1000.0):
    """escalones: lista de dicts de resumen en orden de carga creciente. Devuelve (índice o None, motivo)."""
    for i, r in enumerate(escalones):
        if numero(r, "latencia_p95_ms") > p95_ms:
            return i, f"la p95 ({numero(r, 'latencia_p95_ms'):.0f} ms) supera {p95_ms:.0f} ms"
        if i > 0:
            antes = numero(escalones[i - 1], "throughput_medio")
            ahora = numero(r, "throughput_medio")
            if ahora < antes * (1 + crecimiento_minimo):
                return i, f"el throughput no crece al menos {crecimiento_minimo:.0%} ({antes:.1f} → {ahora:.1f} lecturas/s)"
    return None, "no satura en los escalones medidos"


def escalado(una, dos, por="max"):
    """(throughput con 2) / (throughput con 1) − 1; el de cada grupo es el máximo (o la media) del throughput medio de sus corridas."""
    agregar = max if por == "max" else (lambda v: sum(v) / len(v))
    m1 = agregar([numero(r, "throughput_medio") for r in una])
    m2 = agregar([numero(r, "throughput_medio") for r in dos])
    if m1 <= 0:
        raise ValueError("el throughput con 1 instancia es 0")
    return m2 / m1 - 1, m1, m2


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="orden", required=True)
    s = sub.add_parser("saturacion")
    s.add_argument("resumenes", nargs="+")
    s.add_argument("--crecimiento-minimo", type=float, default=0.05)
    s.add_argument("--p95-ms", type=float, default=1000.0)
    e = sub.add_parser("escalado")
    e.add_argument("--una", required=True)
    e.add_argument("--dos", required=True)
    e.add_argument("--por", choices=["max", "media"], default="max")
    a = ap.parse_args(argv)

    if a.orden == "saturacion":
        escalones = [leer_resumen(p) for p in a.resumenes]
        print("escalon,corrida,k,velocidad,carga_ofrecida_por_s,throughput_medio,latencia_p95_ms")
        for i, r in enumerate(escalones):
            print(f"{i + 1},{r.get('corrida', '')},{r.get('k', '')},{r.get('velocidad', '')},"
                  f"{carga_ofrecida(r):.0f},{numero(r, 'throughput_medio'):.1f},{numero(r, 'latencia_p95_ms'):.0f}")
        i, motivo = saturacion(escalones, a.crecimiento_minimo, a.p95_ms)
        if i is None:
            print(f"saturacion: NO ({motivo})")
        else:
            r = escalones[i]
            print(f"saturacion: escalón {i + 1} (corrida {r.get('corrida', '')}, k={r.get('k', '?')}, "
                  f"velocidad={r.get('velocidad', '?')}, {carga_ofrecida(r):.0f} datagramas/s): {motivo}")
    else:
        una = [leer_resumen(p) for p in a.una.split(",")]
        dos = [leer_resumen(p) for p in a.dos.split(",")]
        factor, m1, m2 = escalado(una, dos, a.por)
        print(f"throughput_max_1_instancia: {m1:.1f}")
        print(f"throughput_max_2_instancias: {m2:.1f}")
        print(f"escalado: {factor:.3f}  (+{factor:.0%} al duplicar)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
