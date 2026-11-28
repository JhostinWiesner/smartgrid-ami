#!/usr/bin/env python3
"""Reúne las métricas de las corridas de una prueba (solo biblioteca estándar).

Uso: agregar.py DIR_SALIDAS PRUEBA DIR_RESULTADO

Lee DIR_SALIDAS/<impl>-<PRUEBA>-<config>-r<n>/metricas/resumen.csv (y e3/resumen-e3.csv si existe) y escribe en DIR_RESULTADO:
  corridas-<PRUEBA>.csv   una fila por corrida con las métricas
  promedios-<PRUEBA>.csv  promedio y desviación por configuración (impl + config) de las columnas numéricas
"""
import csv
import glob
import math
import os
import re
import sys
from collections import defaultdict

NOMBRE = re.compile(r"^(?P<impl>[a-z]+)-(?P<prueba>p\d)-(?P<config>.+)-r(?P<rep>\d+)$")


def leer_clave_valor(ruta):
    with open(ruta, newline="", encoding="utf-8") as f:
        return {fila[0]: fila[1] for fila in csv.reader(f) if len(fila) >= 2 and fila[0] != "clave"}


def cargar(dir_salidas, prueba):
    corridas = []
    for carpeta in sorted(glob.glob(os.path.join(dir_salidas, f"*-{prueba}-*-r*"))):
        m = NOMBRE.match(os.path.basename(carpeta))
        resumen = os.path.join(carpeta, "metricas", "resumen.csv")
        if not m or not os.path.exists(resumen):
            continue
        fila = {"corrida": os.path.basename(carpeta), "impl": m["impl"], "config": m["config"], "rep": m["rep"]}
        fila.update({k: v for k, v in leer_clave_valor(resumen).items() if k not in ("corrida",)})
        e3 = os.path.join(carpeta, "e3", "resumen-e3.csv")
        if os.path.exists(e3):
            fila.update({"e3_" + k: v for k, v in leer_clave_valor(e3).items()})
        corridas.append(fila)
    return corridas


def numero(v):
    try:
        x = float(v)
        return x if math.isfinite(x) else None
    except (TypeError, ValueError):
        return None


def promedios(corridas):
    grupos = defaultdict(list)
    for c in corridas:
        grupos[(c["impl"], c["config"])].append(c)
    filas = []
    for (impl, config), lista in sorted(grupos.items()):
        fila = {"impl": impl, "config": config, "repeticiones": len(lista)}
        claves = {k for c in lista for k in c}
        for k in sorted(claves):
            valores = [numero(c.get(k)) for c in lista]
            valores = [v for v in valores if v is not None]
            if len(valores) == len(lista) and k not in ("rep",):
                media = sum(valores) / len(valores)
                dev = math.sqrt(sum((v - media) ** 2 for v in valores) / (len(valores) - 1)) if len(valores) > 1 else 0.0
                fila[k + "_media"] = round(media, 3)
                fila[k + "_desv"] = round(dev, 3)
        filas.append(fila)
    return filas


def escribir(ruta, filas):
    columnas = []
    for f in filas:
        for k in f:
            if k not in columnas:
                columnas.append(k)
    with open(ruta, "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=columnas, restval="", lineterminator="\n")
        w.writeheader()
        w.writerows(filas)


def main(dir_salidas, prueba, destino):
    corridas = cargar(dir_salidas, prueba)
    os.makedirs(destino, exist_ok=True)
    if not corridas:
        print(f"No hay corridas de {prueba} con métricas en {dir_salidas}")
        return 1
    escribir(os.path.join(destino, f"corridas-{prueba}.csv"), corridas)
    escribir(os.path.join(destino, f"promedios-{prueba}.csv"), promedios(corridas))
    print(f"{len(corridas)} corridas de {prueba} -> {destino}")
    return 0


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    sys.exit(main(*sys.argv[1:]))
