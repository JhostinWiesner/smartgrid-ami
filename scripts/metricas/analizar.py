#!/usr/bin/env python3
"""Análisis de una corrida (solo biblioteca estándar).

Entradas (las genera metricas-corrida.sh desde la base y el simulador):
  throughput.csv     segundo,n            lecturas persistidas por segundo (persistido_en)
  latencia.csv       n,p50_ms,p95_ms,p99_ms,max_ms,media_ms   de persistido_en - emitido_en (sin el calentamiento)
  conciliacion.csv   metrica,valor        registro-emitidos.csv contra operacion.lectura y operacion.evento
  eventos.csv        instante,evento,detalle   (opcional) FALLA marca la caída de un nodo
  config.env         CLAVE=valor          (opcional) configuración de la corrida (k, instancias, commit...)

Salidas: resumen.csv, resumen.txt y, si hay un evento FALLA, recuperacion.csv.
"""
import argparse
import csv
import os
import sys
from datetime import datetime, timezone


# ---------------------------------------------------------------------------------------------------- lectura

def a_epoch(texto):
    """ISO-8601 (con Z o con desfase) a segundos epoch (float)."""
    t = datetime.fromisoformat(texto.strip().replace("Z", "+00:00"))
    if t.tzinfo is None:
        t = t.replace(tzinfo=timezone.utc)
    return t.timestamp()


def leer_throughput(ruta):
    """Lista contigua de (segundo_epoch, n): los segundos sin datos valen 0."""
    datos = {}
    with open(ruta, newline="", encoding="utf-8") as f:
        for fila in csv.DictReader(f):
            datos[int(a_epoch(fila["segundo"]))] = int(fila["n"])
    if not datos:
        return []
    return [(t, datos.get(t, 0)) for t in range(min(datos), max(datos) + 1)]


def leer_clave_valor_csv(ruta):
    with open(ruta, newline="", encoding="utf-8") as f:
        return {fila[0]: fila[1] for fila in csv.reader(f) if fila and fila[0] not in ("metrica", "clave")}


def leer_config(ruta):
    cfg = {}
    with open(ruta, encoding="utf-8") as f:
        for linea in f:
            linea = linea.strip()
            if linea and not linea.startswith("#") and "=" in linea:
                k, v = linea.split("=", 1)
                cfg[k.strip()] = v.strip().strip('"')
    return cfg


def leer_eventos(ruta):
    eventos = []
    with open(ruta, newline="", encoding="utf-8") as f:
        for fila in csv.DictReader(f):
            eventos.append((a_epoch(fila["instante"]), fila["evento"].strip(), fila.get("detalle", "").strip()))
    return sorted(eventos)


# ---------------------------------------------------------------------------------------------------- cálculos

def percentil(valores, p):
    if not valores:
        return 0.0
    v = sorted(valores)
    return float(v[min(len(v) - 1, int(p * len(v)))])


def estadisticas_throughput(serie, descartar):
    """Throughput (lecturas/s) sin los primeros `descartar` s y sin el último segundo (parcial)."""
    if not serie:
        return {"lecturas_persistidas": 0, "ventana_s": 0, "throughput_medio": 0.0, "throughput_p50": 0.0,
                "throughput_max": 0, "pico_5s": 0.0, "calentamiento_descartado_s": 0}
    t0 = serie[0][0]
    fin = serie[-1][0]
    inicio = t0 + descartar
    descartado = descartar
    if inicio >= fin:   # la corrida es más corta que el calentamiento: se usa todo menos el último segundo
        inicio, descartado = t0, 0
    ventana = [n for t, n in serie if inicio <= t < fin] or [n for _, n in serie]
    picos = [sum(ventana[i:i + 5]) / 5 for i in range(max(1, len(ventana) - 4))]
    return {"lecturas_persistidas": sum(n for _, n in serie), "ventana_s": len(ventana),
            "throughput_medio": sum(ventana) / len(ventana), "throughput_p50": percentil(ventana, 0.5),
            "throughput_max": max(ventana), "pico_5s": max(picos), "calentamiento_descartado_s": descartado}


def recuperacion(serie, t_falla, umbral=0.9, previa_s=30, movil_s=5, t_valido=None):
    """Tiempo desde la falla hasta que el throughput (media móvil de `movil_s` s) vuelve a `umbral` del previo.

    Estados: RECUPERADO, SIN_CAIDA (nunca bajó del umbral), NO_RECUPERA, SIN_DATOS_PREVIOS.
    """
    n = dict(serie)
    if not n:
        return {"estado": "SIN_DATOS_PREVIOS"}
    fin = max(n)
    tf = int(t_falla)

    def movil(t):
        return sum(n.get(t - i, 0) for i in range(movil_s)) / movil_s

    previos = [n[t] for t in range(tf - previa_s, tf) if t in n and (t_valido is None or t >= t_valido)]
    previo = sum(previos) / len(previos) if previos else 0.0
    if previo <= 0:
        return {"estado": "SIN_DATOS_PREVIOS", "throughput_previo": previo}
    objetivo = umbral * previo
    t_caida = next((t for t in range(tf, fin + 1) if movil(t) < objetivo), None)
    if t_caida is None:
        minimo = min(movil(t) for t in range(tf, min(fin, tf + 60) + 1))
        return {"estado": "SIN_CAIDA", "throughput_previo": previo, "recuperacion_s": 0,
                "throughput_minimo": minimo, "throughput_minimo_pct": 100.0 * minimo / previo}
    t_rec = next((t for t in range(t_caida, fin + 1) if movil(t) >= objetivo), None)
    minimo = min(movil(t) for t in range(t_caida, (t_rec if t_rec is not None else fin) + 1))
    r = {"estado": "RECUPERADO" if t_rec is not None else "NO_RECUPERA", "throughput_previo": previo,
         "throughput_minimo": minimo, "throughput_minimo_pct": 100.0 * minimo / previo}
    if t_rec is not None:
        r["recuperacion_s"] = t_rec - tf
    return r


def huecos(serie, inicio, fin):
    """Segundos consecutivos sin datos dentro de [inicio, fin]: lista de (desde, largo_s)."""
    n = dict(serie)
    lista, t = [], inicio
    while t <= fin:
        if n.get(t, 0) == 0:
            d = t
            while t <= fin and n.get(t, 0) == 0:
                t += 1
            lista.append((d, t - d))
        else:
            t += 1
    return lista


def estadisticas_recepcion(serie, descartar, t_falla=None, ventana_falla_s=120):
    """Mayor tiempo seguido sin recibir lotes (recibido_en): global y alrededor de la falla.

    Entre el primer y el último segundo con datos, sin el calentamiento. Con `t_falla`, solo los huecos que empiezan entre
    5 s antes y `ventana_falla_s` después. Es 0 si la recepción siguió aceptando lotes todo el tiempo.
    """
    if not serie:
        return {}
    inicio, fin = serie[0][0] + descartar, serie[-1][0] - 1
    if inicio >= fin:
        inicio = serie[0][0]
    h = huecos(serie, inicio, fin)
    r = {"recepcion_hueco_max_s": max((d for _, d in h), default=0)}
    if t_falla is not None:
        tf = int(t_falla)
        r["recepcion_hueco_en_falla_s"] = max((d for t, d in h if tf - 5 <= t <= tf + ventana_falla_s), default=0)
    return r


# ---------------------------------------------------------------------------------------------------- salida

def formato(v):
    if isinstance(v, float):
        return f"{v:.2f}"
    return str(v)


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--throughput", required=True)
    ap.add_argument("--latencia", required=True)
    ap.add_argument("--conciliacion", required=True)
    ap.add_argument("--recepcion")
    ap.add_argument("--retenidos")
    ap.add_argument("--eventos")
    ap.add_argument("--config")
    ap.add_argument("--descartar", type=int, default=60)
    ap.add_argument("--umbral", type=float, default=0.9)
    ap.add_argument("--salida", required=True)
    ap.add_argument("--corrida", default="")
    ap.add_argument("--objetivo", default="")
    a = ap.parse_args(argv)

    os.makedirs(a.salida, exist_ok=True)
    resumen = {"corrida": a.corrida, "objetivo": a.objetivo}
    if a.config and os.path.exists(a.config):
        resumen.update({k.lower(): v for k, v in leer_config(a.config).items()})

    serie = leer_throughput(a.throughput)
    resumen.update(estadisticas_throughput(serie, a.descartar))

    with open(a.latencia, newline="", encoding="utf-8") as f:
        lat = next(csv.DictReader(f), None) or {}
    for k in ("n", "p50_ms", "p95_ms", "p99_ms", "max_ms", "media_ms"):
        resumen["latencia_" + k if k != "n" else "latencia_muestras"] = lat.get(k, "")

    conc = leer_clave_valor_csv(a.conciliacion)
    for k, v in conc.items():
        resumen["conc_" + k] = v
    resumen["perdidas"] = int(conc.get("faltantes", 0)) + int(conc.get("sin_confirmar_ausentes", 0))

    fallas_t = []
    if a.eventos and os.path.exists(a.eventos):
        fallas_t = [e[0] for e in leer_eventos(a.eventos) if e[1].upper() == "FALLA"]
    if a.recepcion and os.path.exists(a.recepcion):
        rec = leer_throughput(a.recepcion)
        resumen.update(estadisticas_recepcion(rec, a.descartar, fallas_t[0] if fallas_t else None))

    if a.retenidos and os.path.exists(a.retenidos):
        with open(a.retenidos, newline="", encoding="utf-8") as f:
            fila = next(csv.DictReader(f), None) or {}
        for k, v in fila.items():
            resumen["retenidos_" + k] = v if v != "" else "0"

    if a.eventos and os.path.exists(a.eventos):
        eventos = leer_eventos(a.eventos)
        fallas = [e for e in eventos if e[1].upper() == "FALLA"]
        if fallas:
            t_falla, _, detalle = fallas[0]
            t0 = serie[0][0] if serie else 0
            r = recuperacion(serie, t_falla, a.umbral, t_valido=t0 + a.descartar)
            r["instante_falla"] = datetime.fromtimestamp(t_falla, timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.%f")[:-3] + "Z"
            r["nodo"] = detalle
            for k, v in r.items():
                resumen["recuperacion_" + k if k != "estado" else "recuperacion"] = v
            with open(os.path.join(a.salida, "recuperacion.csv"), "w", newline="", encoding="utf-8") as f:
                w = csv.writer(f, lineterminator="\n")
                w.writerow(["clave", "valor"])
                for k, v in r.items():
                    w.writerow([k, formato(v)])

    with open(os.path.join(a.salida, "resumen.csv"), "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f, lineterminator="\n")
        w.writerow(["clave", "valor"])
        for k, v in resumen.items():
            w.writerow([k, formato(v)])
    with open(os.path.join(a.salida, "resumen.txt"), "w", encoding="utf-8") as f:
        for k, v in resumen.items():
            f.write(f"{k:32}: {formato(v)}\n")
    for k, v in resumen.items():
        print(f"{k:32}: {formato(v)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
