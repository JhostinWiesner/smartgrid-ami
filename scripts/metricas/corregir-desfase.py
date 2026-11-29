#!/usr/bin/env python3
"""Corrige por el desfase de reloj las latencias de corridas que se midieron sin DESFASE_BD_MS (solo biblioteca estándar).

Desde el 2026-11-29 cada corrida mide al empezar el desfase entre la base y el simulador (config.env, DESFASE_BD_MS) y
metricas-corrida.sh lo resta. Las corridas anteriores no lo tienen y su base ya se limpió, así que no se pueden recalcular:
este script resta un desfase medido aparte (reloj de la base menos el del simulador, en ms) de lo ya calculado:
latencia.csv, latencia-por-segundo.csv y las claves latencia_* de resumen.csv y resumen.txt. Al restar una constante, los
percentiles, el máximo y la media se corren exactamente esa cantidad. latencia-histograma.csv no se toca (sus rangos
quedan corridos en el desfase). Anota DESFASE_BD_MS y DESFASE_BD_ORIGEN en config.env y no corrige dos veces.

Uso: corregir-desfase.py --desfase-ms 35.4 DIR_CORRIDA [DIR_CORRIDA ...]
"""
import argparse
import csv
import os
import sys

COLUMNAS = ("p50_ms", "p95_ms", "p99_ms", "max_ms", "media_ms")


def restar(valor, d):
    try:
        return f"{float(valor) - d:.1f}"
    except ValueError:
        return valor


def corregir_tabla(ruta, d):
    if not os.path.exists(ruta):
        return
    with open(ruta, newline="", encoding="utf-8") as f:
        filas = list(csv.DictReader(f))
        campos = list(filas[0].keys()) if filas else []
    for fila in filas:
        for c in COLUMNAS:
            if c in fila:
                fila[c] = restar(fila[c], d)
    with open(ruta, "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=campos, lineterminator="\n")
        w.writeheader()
        w.writerows(filas)


def corregir_resumen(metricas, d):
    ruta = os.path.join(metricas, "resumen.csv")
    if not os.path.exists(ruta):
        return
    with open(ruta, newline="", encoding="utf-8") as f:
        filas = [fila for fila in csv.reader(f) if fila]
    for fila in filas[1:]:
        if fila[0].startswith("latencia_") and fila[0].endswith("_ms"):
            fila[1] = restar(fila[1], d)
    filas.append(["desfase_bd_ms", f"{d:.1f}"])
    with open(ruta, "w", newline="", encoding="utf-8") as f:
        csv.writer(f, lineterminator="\n").writerows(filas)
    with open(os.path.join(metricas, "resumen.txt"), "w", encoding="utf-8") as f:
        for clave, valor in filas[1:]:
            f.write(f"{clave:32}: {valor}\n")


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--desfase-ms", type=float, required=True)
    ap.add_argument("corridas", nargs="+")
    a = ap.parse_args(argv)
    for base in a.corridas:
        config = os.path.join(base, "config.env")
        texto = open(config, encoding="utf-8").read() if os.path.exists(config) else ""
        if "DESFASE_BD_MS=" in texto:
            print(f"{base}: ya tiene DESFASE_BD_MS, no se corrige")
            continue
        metricas = os.path.join(base, "metricas")
        corregir_tabla(os.path.join(metricas, "latencia.csv"), a.desfase_ms)
        corregir_tabla(os.path.join(metricas, "latencia-por-segundo.csv"), a.desfase_ms)
        corregir_resumen(metricas, a.desfase_ms)
        with open(config, "a", encoding="utf-8") as f:
            f.write(f"DESFASE_BD_MS={a.desfase_ms:.1f}\nDESFASE_BD_ORIGEN=medido-despues-corregir-desfase.py\n")
        print(f"{base}: latencias corregidas en {a.desfase_ms:.1f} ms")
    return 0


if __name__ == "__main__":
    sys.exit(main())
