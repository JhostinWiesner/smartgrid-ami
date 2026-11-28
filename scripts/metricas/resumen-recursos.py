#!/usr/bin/env python3
"""Resume el muestreo de recursos de una máquina (solo biblioteca estándar).

Lee, en la carpeta indicada, vmstat.log (vmstat -t), docker-stats.csv y procesos.log, y escribe recursos-resumen.csv
con el promedio y el máximo de CPU (100 - id) y la memoria usada del sistema, y la CPU y memoria de cada contenedor y de
cada proceso de rol.

Uso: resumen-recursos.py CARPETA
"""
import csv
import os
import re
import sys
from collections import defaultdict


def resumen_vmstat(ruta):
    """CPU ocupada (100 - id, %), memoria libre (MB) y espera de E/S (wa, %) por muestra."""
    cpu, mem, espera = [], [], []
    columnas = None
    with open(ruta, encoding="utf-8", errors="replace") as f:
        for linea in f:
            partes = linea.split()
            if "id" in partes and "wa" in partes:
                columnas = {nombre: i for i, nombre in enumerate(partes)}
                continue
            if columnas is None or not partes or not partes[0].isdigit() or len(partes) < len(columnas):
                continue
            cpu.append(100 - int(partes[columnas["id"]]))
            espera.append(int(partes[columnas["wa"]]))
            mem.append(int(partes[columnas["free"]]) / 1024.0)   # memoria libre (KB → MB): se informa la mínima
    # la primera muestra de vmstat es el promedio desde el arranque: se descarta
    return cpu[1:], mem[1:], espera[1:]


def parsear_mem(texto):
    """'123.4MiB / 7.6GiB' → MB usados."""
    usado = texto.split("/")[0].strip()
    m = re.match(r"([\d.]+)\s*([KMG]i?B)", usado)
    if not m:
        return 0.0
    v, u = float(m.group(1)), m.group(2).upper()
    return v * {"KB": 1 / 1024, "KIB": 1 / 1024, "MB": 1, "MIB": 1, "GB": 1024, "GIB": 1024}[u]


def resumen_docker(ruta):
    cpu, mem = defaultdict(list), defaultdict(list)
    with open(ruta, newline="", encoding="utf-8", errors="replace") as f:
        for fila in csv.DictReader(f):
            try:
                cpu[fila["contenedor"]].append(float(fila["cpu_pct"].rstrip("%")))
                mem[fila["contenedor"]].append(parsear_mem(fila["memoria"]))
            except (ValueError, KeyError, AttributeError):
                continue
    return cpu, mem


def resumen_procesos(ruta):
    cpu, mem = defaultdict(list), defaultdict(list)
    with open(ruta, encoding="utf-8", errors="replace") as f:
        for linea in f:
            p = linea.strip().split(",")
            if len(p) == 4:
                try:
                    cpu[p[1]].append(float(p[2]))
                    mem[p[1]].append(int(p[3]) / 1024.0)   # rss en KB → MB
                except ValueError:
                    continue
    return cpu, mem


def promedio(v):
    return sum(v) / len(v) if v else 0.0


def main(carpeta):
    filas = [("fuente", "elemento", "metrica", "valor")]
    vm = os.path.join(carpeta, "vmstat.log")
    if os.path.exists(vm):
        cpu, mem, espera = resumen_vmstat(vm)
        if cpu:
            filas += [("vmstat", "sistema", "cpu_promedio_pct", f"{promedio(cpu):.1f}"),
                      ("vmstat", "sistema", "cpu_maxima_pct", str(max(cpu))),
                      ("vmstat", "sistema", "espera_es_promedio_pct", f"{promedio(espera):.1f}"),
                      ("vmstat", "sistema", "memoria_libre_minima_mb", f"{min(mem):.0f}"),
                      ("vmstat", "sistema", "muestras", str(len(cpu))),]
    dk = os.path.join(carpeta, "docker-stats.csv")
    if os.path.exists(dk):
        cpu, mem = resumen_docker(dk)
        for nombre in sorted(cpu):
            filas += [("docker", nombre, "cpu_promedio_pct", f"{promedio(cpu[nombre]):.1f}"),
                      ("docker", nombre, "cpu_maxima_pct", f"{max(cpu[nombre]):.1f}"),
                      ("docker", nombre, "memoria_maxima_mb", f"{max(mem[nombre]):.0f}")]
    pr = os.path.join(carpeta, "procesos.log")
    if os.path.exists(pr):
        cpu, mem = resumen_procesos(pr)
        for nombre in sorted(cpu):
            filas += [("proceso", nombre, "cpu_promedio_pct", f"{promedio(cpu[nombre]):.1f}"),
                      ("proceso", nombre, "cpu_maxima_pct", f"{max(cpu[nombre]):.1f}"),
                      ("proceso", nombre, "memoria_maxima_mb", f"{max(mem[nombre]):.0f}")]
    with open(os.path.join(carpeta, "recursos-resumen.csv"), "w", newline="", encoding="utf-8") as f:
        csv.writer(f, lineterminator="\n").writerows(filas)
    for fila in filas[1:]:
        print(",".join(fila))


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
