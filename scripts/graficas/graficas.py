#!/usr/bin/env python3
"""Gráficas de la Sección 5 del informe, generadas desde los CSV de resultados/104m/.

Uso (desde la raíz del repositorio):
    python3 scripts/graficas/graficas.py [--resultados resultados/104m] [--salida resultados/104m/graficas]

Requiere matplotlib (pip install matplotlib). Usa la fuente Inter si está instalada; si no, la de matplotlib.

Fuentes de cada gráfica:
    p1-throughput.png, p1-p95.png  p1/promedios-p1.csv de monolito, distribuido y distribuido-ice-mejorado
    p2-escalado.png                p2/corridas-p2.csv (máximo de las repeticiones, como escalones.py)
    p4-falla.png                   <corrida>/metricas/throughput.csv y <corrida>/eventos.csv, repetición 1
    p5-notificacion.png            p5/promedios-p5.csv
    p7-analisis.png                p7/corridas-p7.csv
"""
import argparse
import csv
import os
from datetime import datetime

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt  # noqa: E402
from matplotlib import font_manager as fm  # noqa: E402
from matplotlib.ticker import FuncFormatter, LogLocator, NullFormatter  # noqa: E402

INK, INK2 = "#191919", "#666666"
MONO, POOL, BASE, OFR = "#257de0", "#f47230", "#9a9a9a", "#d9d6cf"
BASE_CLARO, POOL_CLARO = "#cfcfcf", "#f9c4a6"
VELOCIDADES = [1, 10, 30, 60, 100]
CARGA_POR_V = 2400  # k = 100: 24 datagramas/s × 100


def estilo():
    fuentes = [f for f in fm.findSystemFonts() if "Inter" in os.path.basename(f)]
    for f in fuentes:
        fm.fontManager.addfont(f)
    plt.rcParams.update({
        "font.family": "Inter" if fuentes else "DejaVu Sans", "font.size": 11,
        "axes.edgecolor": "#d6d6d6", "axes.linewidth": 0.8,
        "axes.spines.top": False, "axes.spines.right": False, "axes.spines.left": False,
        "xtick.color": INK2, "ytick.color": INK2, "xtick.major.size": 0, "ytick.major.size": 0,
        "axes.grid": True, "grid.color": "#ececec", "grid.linewidth": 0.8, "axes.axisbelow": True,
        "legend.frameon": False, "savefig.dpi": 200, "figure.facecolor": "white",
    })


def miles(x, _=None):
    return f"{x:,.0f}".replace(",", ".")


def seg(ms):
    return f"{ms / 1000:.1f} s".replace(".", ",") if ms >= 1000 else f"{ms:.0f} ms"


def leer(ruta):
    with open(ruta, newline="", encoding="utf-8") as f:
        return list(csv.DictReader(f))


def instante(texto):
    return datetime.fromisoformat(texto.replace("Z", "+00:00")).timestamp()


def titulo(fig, t, s):
    fig.text(0.012, 0.975, t, fontsize=13.5, fontweight="semibold", color=INK, va="top")
    fig.text(0.012, 0.915, s, fontsize=10, color=INK2, va="top")


def guardar(fig, salida, nombre):
    ruta = os.path.join(salida, nombre)
    fig.savefig(ruta, bbox_inches="tight", pad_inches=0.12)
    plt.close(fig)
    print(ruta)


# ---------------------------------------------------------------- datos

def p1(res, carpeta, impl):
    filas = {r["config"]: r for r in leer(os.path.join(res, carpeta, "p1", "promedios-p1.csv")) if r["impl"] == impl}
    thr, p95 = [], []
    for v in VELOCIDADES:
        r = filas.get(f"k100-v{v}")
        thr.append(float(r["throughput_medio_media"]) if r else None)
        p95.append(float(r["latencia_p95_ms_media"]) if r else None)
    return thr, p95


def p2(res, carpeta):
    filas = leer(os.path.join(res, carpeta, "p2", "corridas-p2.csv"))
    def maximo(n):
        return max(float(r["throughput_medio"]) for r in filas if f"-proc{n}-" in r["corrida"])
    return maximo(1), maximo(2)


def p4(res, corrida, ventana=5):
    eventos = {r["evento"]: instante(r["instante"]) for r in leer(os.path.join(res, corrida, "eventos.csv"))}
    t0 = eventos["INICIO_SIMULADOR"]
    por_segundo = {round(instante(r["segundo"]) - t0): int(r["n"])
                   for r in leer(os.path.join(res, corrida, "metricas", "throughput.csv"))}
    ultimo = max(por_segundo)
    xs, ys = [], []
    for b in range(0, ultimo // ventana + 1):
        xs.append(b * ventana + ventana / 2)
        ys.append(sum(por_segundo.get(s, 0) for s in range(b * ventana, (b + 1) * ventana)) / ventana)
    falla = eventos["FALLA"] - t0
    reinicio = eventos["REINICIO"] - t0 if "REINICIO" in eventos else None
    return xs, ys, falla, reinicio


def p5(res, carpeta, impl, config):
    for r in leer(os.path.join(res, carpeta, "p5", "promedios-p5.csv")):
        if r["impl"] == impl and r["config"] == config:
            return tuple(float(r[f"e3_latencia_{p}_ms_media"]) for p in ("p50", "p95", "p99"))
    raise KeyError((carpeta, impl, config))


def p7(res):
    filas = leer(os.path.join(res, "distribuido", "p7", "corridas-p7.csv"))
    mono = [float(r["duracion_s"]) for r in filas if r["impl"] == "mono"][0]
    dist = {int(r["trabajadores"]): float(r["duracion_s"]) for r in filas if r["impl"] == "dist"}
    return mono, dist


# ---------------------------------------------------------------- gráficas

def graf_p1_throughput(res, salida):
    mono, _ = p1(res, "monolito", "mono")
    base, _ = p1(res, "distribuido", "dist")
    pool, _ = p1(res, "distribuido-ice-mejorado", "dist")
    ofrecida = [v * CARGA_POR_V for v in VELOCIDADES]
    fig, ax = plt.subplots(figsize=(8, 4.2))
    fig.subplots_adjust(top=0.78)
    titulo(fig, f"Con el pool, el distribuido sigue la carga hasta {miles(round(pool[3], -3))}/s y se satura en {miles(round(pool[4], -3))}/s",
           "P1, k = 100, lecturas persistidas por segundo (media de 2 repeticiones); con pool solo se repitió v = 60 y 100")
    w = 0.19
    series = [(ofrecida, OFR, "Carga ofrecida"), (mono, MONO, "Monolito"), (base, BASE, "Distribuido base"),
              (pool, POOL, "Distribuido con pool")]
    for i, (vals, col, lab) in enumerate(series):
        for x, v in enumerate(vals):
            if v is not None:
                ax.bar(x + (i - 1.5) * w, v, w * 0.9, color=col, label=lab if x == 3 else None)
    for x, v, i in [(4, mono[4], 1), (4, base[4], 2), (4, pool[4], 3), (3, base[3], 2)]:
        ax.text(x + (i - 1.5) * w, v + 3500, miles(v), ha="center", va="bottom", fontsize=8.5, color=INK)
    ax.set_xticks(range(len(VELOCIDADES)), [f"v = {v}" for v in VELOCIDADES])
    ax.yaxis.set_major_formatter(FuncFormatter(miles))
    ax.grid(axis="x", visible=False)
    ax.legend(ncol=4, loc="upper left", bbox_to_anchor=(0, 1.02), fontsize=9.5)
    ax.set_ylim(0, max(ofrecida) * 1.1)
    guardar(fig, salida, "p1-throughput.png")


def graf_p1_p95(res, salida):
    _, mono = p1(res, "monolito", "mono")
    _, base = p1(res, "distribuido", "dist")
    _, pool = p1(res, "distribuido-ice-mejorado", "dist")
    fig, ax = plt.subplots(figsize=(8, 4.2))
    fig.subplots_adjust(top=0.78)
    titulo(fig, "La p95 del distribuido base pasa de 1 s desde el primer escalón; con el pool queda junto al monolito",
           "P1, latencia de procesamiento p95 (emisión → persistencia) por escalón, escala logarítmica")
    xs = list(range(len(VELOCIDADES)))
    ax.axhline(1000, color=INK2, lw=1, ls=(0, (4, 3)))
    ax.text(4.85, 1080, "objetivo E1: p95 ≤ 1 s", ha="right", va="bottom", fontsize=8.5, color=INK2)
    estilo_linea = dict(lw=2, marker="o", ms=7, mec="white", mew=1.5)
    ax.plot(xs, base, color=BASE, label="Distribuido base", **estilo_linea)
    ax.plot(xs, mono, color=MONO, label="Monolito", **estilo_linea)
    xp = [x for x, v in zip(xs, pool) if v is not None]
    ax.plot(xp, [v for v in pool if v is not None], color=POOL, label="Distribuido con pool", **estilo_linea)
    ax.set_yscale("log")
    ax.set_ylim(200, 1_000_000)
    ax.yaxis.set_major_locator(LogLocator(base=10))
    ax.yaxis.set_minor_formatter(NullFormatter())
    ax.yaxis.set_major_formatter(FuncFormatter(lambda v, _: f"{v / 1000:g} s" if v >= 1000 else f"{v:g} ms"))
    ax.set_xticks(xs, [f"v = {v}" for v in VELOCIDADES])
    ax.set_xlim(-0.3, 4.9)
    for x, v, dy, extra in [(4, base[4], 1.0, ""), (4, mono[4], 0.62, " (monolito)"), (4, pool[4], 1.5, " (con pool)"),
                            (3, pool[3], 1.6, " (con pool)"), (3, mono[3], 0.6, " (monolito)")]:
        ax.text(x + (0.1 if x == 4 else -0.08), v * dy, seg(v) + extra, fontsize=8.5, color=INK, va="center",
                ha="left" if x == 4 else "right")
    ax.legend(ncol=3, loc="upper left", bbox_to_anchor=(0, 1.02), fontsize=9.5)
    guardar(fig, salida, "p1-p95.png")


def graf_p2(res, salida):
    uno_b, dos_b = p2(res, "distribuido")
    uno_p, dos_p = p2(res, "distribuido-ice-mejorado")
    techo = p1(res, "monolito", "mono")[0][4]
    esc = [dos_b / uno_b - 1, dos_p / uno_p - 1]
    pct = [f"+{e * 100:.1f} %".replace(".", ",") for e in esc]
    fig, ax = plt.subplots(figsize=(8, 3.9))
    fig.subplots_adjust(top=0.76)
    titulo(fig, f"Con el pool, duplicar TelemetryProcessing sube el throughput {esc[1] * 100:.0f} %; sin él, {pct[0][1:]}",
           "P2, v = 100 (240.000 datagramas/s ofrecidos): throughput máximo sostenido con 1 y 2 instancias")
    w = 0.32
    for g, (uno, dos, c1, c2) in enumerate([(uno_b, dos_b, BASE_CLARO, BASE), (uno_p, dos_p, POOL_CLARO, POOL)]):
        ax.bar(g - w / 2 - 0.01, uno, w, color=c1, label="1 instancia" if g == 1 else None)
        ax.bar(g + w / 2 + 0.01, dos, w, color=c2, label="2 instancias" if g == 1 else None)
        ax.text(g - w / 2 - 0.01, uno + 3000, miles(uno), ha="center", fontsize=9, color=INK)
        ax.text(g + w / 2 + 0.01, dos + 3000, miles(dos), ha="center", fontsize=9, color=INK)
        ax.plot([g + 0.01, g + w + 0.01], [uno * 1.8] * 2, color=INK, lw=1.4)
        ax.text(g + w + 0.05, uno * 1.8, "objetivo E1\n(+80 %)", fontsize=8, color=INK2, va="center")
        ax.text(g, -21000, pct[g], ha="center", fontsize=10.5, fontweight="semibold", color=INK)
    ax.axhline(techo, color=MONO, lw=1.2)
    ax.text(-0.55, techo - 4600, f"techo del monolito ({miles(techo)}/s)", fontsize=8.5, color=MONO, va="top")
    ax.set_xticks([0, 1], ["Distribuido base", "Distribuido con pool"])
    ax.tick_params(axis="x", pad=22)
    ax.set_xlim(-0.6, 1.75)
    ax.set_ylim(0, 200000)
    ax.yaxis.set_major_formatter(FuncFormatter(miles))
    ax.grid(axis="x", visible=False)
    ax.legend(ncol=2, loc="upper left", bbox_to_anchor=(0, 1.02), fontsize=9.5)
    guardar(fig, salida, "p2-escalado.png")


def graf_p4(res, salida):
    paneles = [
        ("monolito/mono-p4-k100-r1", MONO,
         "Monolito: la recepción se detiene hasta que el proceso se rearranca; después drena la fila"),
        ("distribuido/dist-p4-k100-r1", BASE, "Distribuido base: ya saturado; la caída casi no cambia el throughput"),
        ("distribuido-ice-mejorado/dist-p4-k100-r1", POOL,
         "Distribuido con pool: baja mientras se reasignan las particiones, drena y vuelve a la carga ofrecida"),
    ]
    datos = [p4(res, c) for c, _, _ in paneles]
    fig, axs = plt.subplots(3, 1, figsize=(8, 7.2), sharex=True, sharey=True)
    fig.subplots_adjust(top=0.85, hspace=0.45)
    falla0 = datos[0][2]
    titulo(fig, "Caída de un nodo de procesamiento con 72.000 datagramas/s (P4)",
           f"Lecturas persistidas por segundo (medias de 5 s), repetición 1; SIGKILL a los {falla0:.0f} s de iniciar el simulador")
    for ax, (_, col, sub), (xs, ys, falla, reinicio) in zip(axs, paneles, datos):
        ax.axhline(72000, color=OFR, lw=1.6)
        ax.plot(xs, ys, color=col, lw=2)
        ax.axvline(falla, color=INK, lw=1)
        ax.text(falla - 3, 168000, "falla", fontsize=8.5, color=INK, va="top", ha="right")
        if reinicio:
            ax.axvline(reinicio, color=INK2, lw=1)
            ax.text(reinicio + 2.3, 30000, "rearranque", fontsize=8.5, color=INK2, va="center")
        ax.set_title(sub, loc="left", fontsize=9.5, color=INK, pad=4)
        ax.yaxis.set_major_formatter(FuncFormatter(miles))
        ax.set_ylim(0, 180000)
        ax.set_yticks([0, 72000, 150000])
        ax.grid(axis="x", visible=False)
    fin = max(max(d[0]) for d in datos)
    axs[0].text(fin, 74000, "carga ofrecida", fontsize=8.5, color=INK2, ha="right", va="bottom")
    axs[2].set_xlabel("segundos desde el inicio del simulador", color=INK2, fontsize=9.5)
    axs[2].set_xlim(0, fin + 2)
    guardar(fig, salida, "p4-falla.png")


def graf_p5(res, salida):
    filas = [
        ("Nominal · Monolito", p5(res, "monolito", "mono", "nominal"), MONO),
        ("Nominal · Distribuido (medido una vez)", p5(res, "distribuido", "dist", "nominal"), BASE),
        ("Alta · Monolito", p5(res, "monolito", "mono", "k100"), MONO),
        ("Alta · Distribuido base", p5(res, "distribuido", "dist", "k100"), BASE),
        ("Alta · Distribuido con pool", p5(res, "distribuido-ice-mejorado", "dist", "k100"), POOL),
    ]
    fig, ax = plt.subplots(figsize=(8, 3.9))
    fig.subplots_adjust(top=0.78, left=0.3)
    titulo(fig, "Con el pool, el distribuido notifica en menos de 0,5 s incluso con 72.000 datagramas/s",
           "P5, latencia emisión → consola de los 30 operadores; la línea va de p50 a p99 y el punto es la p95")
    ys = list(range(len(filas)))[::-1]
    ax.axvline(2000, color=INK2, lw=1, ls=(0, (4, 3)))
    ax.text(2150, 4.45, "objetivo E3: p95 ≤ 2 s", fontsize=8.5, color=INK2, va="center")
    for y, (_, (p50, p95, p99), col) in zip(ys, filas):
        ax.plot([p50, p99], [y, y], color=col, lw=2.5, solid_capstyle="round")
        ax.plot([p95], [y], "o", color=col, ms=9, mec="white", mew=1.5)
        ax.text(p99 * 1.12, y, seg(p95), fontsize=9, color=INK, va="center")
    ax.set_xscale("log")
    ax.set_xlim(100, 30000)
    ax.xaxis.set_major_formatter(FuncFormatter(lambda v, _: f"{v / 1000:g} s" if v >= 1000 else f"{v:g} ms"))
    ax.xaxis.set_minor_formatter(NullFormatter())
    ax.set_yticks(ys, [f[0] for f in filas])
    ax.set_ylim(-0.6, 4.8)
    ax.grid(axis="y", visible=False)
    guardar(fig, salida, "p5-notificacion.png")


def graf_p7(res, salida):
    mono, dist = p7(res)
    etq = ["Monolito\n1 trabajador"] + [f"Distribuido\n{n} worker{'s' if n > 1 else ''}" for n in sorted(dist)]
    tiempos = [mono] + [dist[n] for n in sorted(dist)]
    fig, ax = plt.subplots(figsize=(8, 3.9))
    fig.subplots_adjust(top=0.78)
    titulo(fig, f"El análisis anual baja de {mono:.0f} s a {min(dist.values()):.0f} s con {max(dist)} workers, lejos del reparto ideal",
           "P7, tiempo del análisis de 756.864.000 lecturas en frío; la marca negra es el tiempo ideal (1 worker ÷ N)")
    xs = range(len(tiempos))
    ax.bar(xs, tiempos, 0.5, color=[MONO] + [POOL] * len(dist))
    for x, t in zip(xs, tiempos):
        ax.text(x, t + 8, f"{t:.1f} s".replace(".", ","), ha="center", fontsize=9.5, color=INK)
    for x, n in enumerate(sorted(dist), start=1):
        if n == 1:
            continue
        ideal = dist[1] / n
        ax.plot([x - 0.25, x + 0.25], [ideal, ideal], color=INK, lw=1.6)
        ax.text(x + 0.28, ideal, f"ideal\n{ideal:.0f} s", fontsize=8, color=INK2, va="center")
        ax.text(x, 18, f"×{dist[1] / dist[n]:.2f}".replace(".", ","), ha="center", fontsize=9, color="white",
                fontweight="semibold")
    ax.set_xticks(list(xs), etq)
    ax.set_ylim(0, 500)
    ax.set_xlim(-0.5, len(tiempos) - 0.25)
    ax.yaxis.set_major_formatter(FuncFormatter(lambda v, _: f"{v:g} s"))
    ax.grid(axis="x", visible=False)
    guardar(fig, salida, "p7-analisis.png")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--resultados", default="resultados/104m")
    ap.add_argument("--salida", default="resultados/104m/graficas")
    a = ap.parse_args()
    os.makedirs(a.salida, exist_ok=True)
    estilo()
    for g in (graf_p1_throughput, graf_p1_p95, graf_p2, graf_p4, graf_p5, graf_p7):
        g(a.resultados, a.salida)


if __name__ == "__main__":
    main()
