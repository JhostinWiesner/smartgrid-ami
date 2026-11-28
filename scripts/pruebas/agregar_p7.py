#!/usr/bin/env python3
"""Agrega las corridas de P7 (análisis anual, escenario E5): promedio de la duración por configuración, aceleración
T(1)/T(N) y eficiencia (aceleración / N) del distribuido frente al propio distribuido con 1 worker, y frente al monolito.
Solo biblioteca estándar.

Uso: agregar_p7.py corridas-p7.csv promedios-p7.csv
Entrada: corrida,impl,trabajadores,lecturas,duracion_s,estado,verificacion  (solo se promedian las corridas COMPLETADA y OK)
"""
import csv
import sys
from collections import defaultdict
from statistics import mean

CAMPOS = ["impl", "trabajadores", "corridas", "duracion_media_s", "aceleracion_vs_dist_1", "eficiencia", "aceleracion_vs_mono"]


def promedios(filas):
    """filas: dicts de corridas-p7.csv. Devuelve las filas de promedios (una por impl y número de trabajadores)."""
    grupos = defaultdict(list)
    for f in filas:
        if f["estado"] == "COMPLETADA" and f["verificacion"] == "OK":
            grupos[(f["impl"], int(f["trabajadores"]))].append(float(f["duracion_s"]))
    media = {k: mean(v) for k, v in grupos.items()}
    base_dist = media.get(("dist", 1))
    base_mono = media.get(("mono", 1))
    salida = []
    for (impl, n), t in sorted(media.items()):
        acel = (base_dist / t) if impl == "dist" and base_dist else None
        salida.append({
            "impl": impl,
            "trabajadores": n,
            "corridas": len(grupos[(impl, n)]),
            "duracion_media_s": round(t, 2),
            "aceleracion_vs_dist_1": "" if acel is None else round(acel, 2),
            "eficiencia": "" if acel is None else round(acel / n, 2),
            "aceleracion_vs_mono": "" if impl == "mono" or not base_mono else round(base_mono / t, 2),
        })
    return salida


def main(argv):
    if len(argv) != 3:
        print(__doc__)
        return 2
    with open(argv[1], encoding="utf-8", newline="") as f:
        filas = list(csv.DictReader(f))
    resultado = promedios(filas)
    with open(argv[2], "w", encoding="utf-8", newline="") as f:
        w = csv.DictWriter(f, fieldnames=CAMPOS)
        w.writeheader()
        w.writerows(resultado)
    for r in resultado:
        print(r)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
