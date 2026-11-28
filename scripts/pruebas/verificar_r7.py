#!/usr/bin/env python3
"""Verifica el resultado de un análisis anual (R7) contra data/balance_mensual_referencia.csv.

Entrada: el JSON de GET /api/v1/analisis/{id}/balance (nivel transformador) y de /criticos, igual en el monolito y en el
distribuido. Compara las 960 filas con tolerancia de 0,01 en kWh y en porcentaje y exige la misma clasificación (ADR 0006), y
los críticos T-102, T-115, T-205, T-308 y T-412 con sus cuatro circuitos. Solo biblioteca estándar.

Uso: verificar_r7.py --balance balance.json --criticos criticos.json --referencia balance_mensual_referencia.csv
Termina con 0 si todo coincide y con 1 si no (imprime las diferencias).
"""
import argparse
import csv
import json
import sys
from decimal import Decimal

TOLERANCIA = Decimal("0.01")
CRITICOS_TRANSFORMADOR = ["T-102", "T-115", "T-205", "T-308", "T-412"]
CRITICOS_CIRCUITO = ["MT-01", "MT-02", "MT-03", "MT-04"]


def _dec(valor):
    return None if valor is None else Decimal(str(valor))


def leer_referencia(ruta):
    with open(ruta, encoding="utf-8", newline="") as f:
        return {(int(r["mes"]), r["transformer_id"]): r for r in csv.DictReader(f)}


def verificar_balance(filas, referencia):
    """Devuelve la lista de diferencias (vacía si las filas coinciden con la referencia)."""
    problemas = []
    calculado = {}
    for f in filas:
        calculado[(int(f["mes"][5:7]), f["transformador_id"])] = f
    if len(calculado) != len(referencia):
        problemas.append(f"se esperaban {len(referencia)} filas y hay {len(calculado)}")
    for clave, ref in sorted(referencia.items()):
        f = calculado.get(clave)
        if f is None:
            problemas.append(f"{clave}: falta la fila")
            continue
        pares = (("energia_inyectada_kwh", "energia_inyectada_kwh"),
                 ("energia_registrada_kwh", "energia_registrada_medidores_kwh"),
                 ("porcentaje_perdidas", "porcentaje_perdidas"))
        for campo, campo_ref in pares:
            valor = _dec(f.get(campo))
            if valor is None or abs(valor - Decimal(ref[campo_ref])) > TOLERANCIA:
                problemas.append(f"{clave}: {campo} = {valor}, referencia {ref[campo_ref]}")
        if f.get("clasificacion") != ref["clasificacion_analitica"]:
            problemas.append(f"{clave}: clasificación '{f.get('clasificacion')}', referencia '{ref['clasificacion_analitica']}'")
    return problemas


def verificar_criticos(criticos):
    transformadores = sorted(c["elemento_id"] for c in criticos if c["tipo_elemento"] == "TRANSFORMADOR")
    circuitos = sorted(c["elemento_id"] for c in criticos if c["tipo_elemento"] == "CIRCUITO")
    problemas = []
    if transformadores != CRITICOS_TRANSFORMADOR:
        problemas.append(f"transformadores críticos {transformadores}, se esperaban {CRITICOS_TRANSFORMADOR}")
    if circuitos != CRITICOS_CIRCUITO:
        problemas.append(f"circuitos críticos {circuitos}, se esperaban {CRITICOS_CIRCUITO}")
    return problemas


def main(argv=None):
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--balance", required=True)
    p.add_argument("--criticos", required=True)
    p.add_argument("--referencia", required=True)
    a = p.parse_args(argv)
    with open(a.balance, encoding="utf-8") as f:
        filas = json.load(f)["filas"]
    with open(a.criticos, encoding="utf-8") as f:
        criticos = json.load(f)["criticos"]
    problemas = verificar_balance(filas, leer_referencia(a.referencia)) + verificar_criticos(criticos)
    if problemas:
        print(f"R7 NO COINCIDE: {len(problemas)} diferencia(s)")
        for linea in problemas[:50]:
            print("  " + linea)
        return 1
    print(f"R7 OK: {len(filas)} filas dentro de ±{TOLERANCIA} y críticos {CRITICOS_TRANSFORMADOR}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
