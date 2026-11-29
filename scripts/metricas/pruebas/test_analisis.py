"""Pruebas de los análisis de métricas (unittest, solo biblioteca estándar).

Uso: python3 scripts/metricas/pruebas/test_analisis.py
"""
import csv
import importlib.util
import os
import tempfile
import unittest

AQUI = os.path.dirname(os.path.abspath(__file__))
METRICAS = os.path.dirname(AQUI)


def cargar(nombre):
    spec = importlib.util.spec_from_file_location(nombre.replace("-", "_"), os.path.join(METRICAS, nombre + ".py"))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


analizar = cargar("analizar")
escalones = cargar("escalones")
recursos = cargar("resumen-recursos")


def serie(valores, t0=1_000_000):
    return [(t0 + i, n) for i, n in enumerate(valores)]


class Throughput(unittest.TestCase):
    def test_descarta_el_calentamiento_y_el_ultimo_segundo(self):
        # 10 s de calentamiento lentos y 20 s a 100/s, más un último segundo parcial
        s = serie([10] * 10 + [100] * 20 + [7])
        e = analizar.estadisticas_throughput(s, descartar=10)
        self.assertEqual(e["throughput_medio"], 100)
        self.assertEqual(e["throughput_max"], 100)
        self.assertEqual(e["ventana_s"], 20)
        self.assertEqual(e["lecturas_persistidas"], 100 + 2000 + 7)

    def test_una_corrida_mas_corta_que_el_calentamiento_usa_todo(self):
        e = analizar.estadisticas_throughput(serie([50, 50, 50, 5]), descartar=60)
        self.assertEqual(e["calentamiento_descartado_s"], 0)
        self.assertEqual(e["throughput_medio"], 50)

    def test_lee_el_csv_y_rellena_segundos_sin_datos(self):
        with tempfile.TemporaryDirectory() as d:
            ruta = os.path.join(d, "t.csv")
            with open(ruta, "w", newline="") as f:
                f.write("segundo,n\n2026-11-28T03:00:00Z,10\n2026-11-28T03:00:03Z,30\n")
            s = analizar.leer_throughput(ruta)
            self.assertEqual([n for _, n in s], [10, 0, 0, 30])


class Recuperacion(unittest.TestCase):
    T0 = 1_000_000

    def caida(self, antes=100, durante=0, despues=100, s_caida=20, s_antes=60, s_despues=60):
        return serie([antes] * s_antes + [durante] * s_caida + [despues] * s_despues, self.T0)

    def test_mide_el_tiempo_hasta_volver_al_throughput_previo(self):
        s = self.caida()
        r = analizar.recuperacion(s, self.T0 + 60, umbral=0.9)
        self.assertEqual(r["estado"], "RECUPERADO")
        self.assertEqual(r["throughput_previo"], 100)
        self.assertEqual(r["throughput_minimo_pct"], 0)
        # 20 s de caída y la media móvil de 5 s tarda en alcanzar el 90 %: entre 24 y 26 s
        self.assertIn(r["recuperacion_s"], range(23, 27))

    def test_sin_caida_cuando_el_sistema_no_baja_del_umbral(self):
        s = self.caida(durante=95)
        r = analizar.recuperacion(s, self.T0 + 60, umbral=0.9)
        self.assertEqual(r["estado"], "SIN_CAIDA")
        self.assertEqual(r["recuperacion_s"], 0)
        self.assertGreater(r["throughput_minimo_pct"], 90)

    def test_no_recupera_si_no_vuelve(self):
        s = self.caida(despues=20)
        r = analizar.recuperacion(s, self.T0 + 60, umbral=0.9)
        self.assertEqual(r["estado"], "NO_RECUPERA")
        self.assertNotIn("recuperacion_s", r)

    def test_caida_parcial_a_la_mitad(self):
        s = self.caida(durante=50, s_caida=10)
        r = analizar.recuperacion(s, self.T0 + 60, umbral=0.9)
        self.assertEqual(r["estado"], "RECUPERADO")
        self.assertAlmostEqual(r["throughput_minimo_pct"], 50, delta=1)

    def test_sin_datos_previos(self):
        r = analizar.recuperacion(serie([0] * 100, self.T0), self.T0 + 50)
        self.assertEqual(r["estado"], "SIN_DATOS_PREVIOS")


class Recepcion(unittest.TestCase):
    T0 = 1_000_000

    def test_la_recepcion_sin_huecos_no_tiene_hueco(self):
        r = analizar.estadisticas_recepcion(serie([24] * 200, self.T0), descartar=60, t_falla=self.T0 + 100)
        self.assertEqual(r["recepcion_hueco_max_s"], 0)
        self.assertEqual(r["recepcion_hueco_en_falla_s"], 0)

    def test_el_hueco_de_una_caida_se_mide_en_segundos_seguidos(self):
        valores = [24] * 100 + [0] * 25 + [24] * 100   # el monolito deja de recibir 25 s
        r = analizar.estadisticas_recepcion(serie(valores, self.T0), descartar=60, t_falla=self.T0 + 100)
        self.assertEqual(r["recepcion_hueco_max_s"], 25)
        self.assertEqual(r["recepcion_hueco_en_falla_s"], 25)

    def test_el_calentamiento_no_cuenta(self):
        valores = [0] * 10 + [24] * 200   # un hueco inicial de 10 s dentro de los 60 s descartados
        r = analizar.estadisticas_recepcion(serie(valores, self.T0), descartar=60)
        self.assertEqual(r["recepcion_hueco_max_s"], 0)


class Escalones(unittest.TestCase):
    @staticmethod
    def r(corrida, k, thr, p95):
        return {"corrida": corrida, "k": str(k), "throughput_medio": str(thr), "latencia_p95_ms": str(p95)}

    def test_satura_cuando_el_throughput_deja_de_crecer(self):
        e = [self.r("k10", 10, 240, 50), self.r("k50", 50, 1200, 80), self.r("k100", 100, 1230, 300),
             self.r("k150", 150, 1235, 900)]
        i, motivo = escalones.saturacion(e)
        self.assertEqual(i, 2)   # 1200 → 1230 es menos de 5 %
        self.assertIn("no crece", motivo)

    def test_satura_cuando_la_p95_supera_un_segundo(self):
        e = [self.r("k10", 10, 240, 50), self.r("k50", 50, 1200, 80), self.r("k100", 100, 2400, 1500)]
        i, motivo = escalones.saturacion(e)
        self.assertEqual(i, 2)
        self.assertIn("p95", motivo)

    def test_no_satura(self):
        e = [self.r("k10", 10, 240, 50), self.r("k50", 50, 1200, 80), self.r("k100", 100, 2400, 120)]
        self.assertIsNone(escalones.saturacion(e)[0])

    def test_escalado_dos_instancias_entre_una_menos_uno(self):
        una = [self.r("a", 50, 1000, 50), self.r("b", 100, 1200, 90)]
        dos = [self.r("c", 100, 1900, 60), self.r("d", 150, 2160, 80)]
        factor, m1, m2 = escalones.escalado(una, dos)
        self.assertEqual((m1, m2), (1200, 2160))
        self.assertAlmostEqual(factor, 0.8)

    def test_escalado_por_media(self):
        una = [self.r("a", 100, 1000, 50), self.r("b", 100, 1200, 90)]
        dos = [self.r("c", 100, 1900, 60), self.r("d", 100, 2100, 80)]
        factor, m1, m2 = escalones.escalado(una, dos, por="media")
        self.assertEqual((m1, m2), (1100, 2000))
        self.assertAlmostEqual(factor, 2000 / 1100 - 1)

    def test_resumen_csv_se_lee(self):
        with tempfile.TemporaryDirectory() as d:
            ruta = os.path.join(d, "resumen.csv")
            with open(ruta, "w", newline="") as f:
                csv.writer(f).writerows([["clave", "valor"], ["k", "50"], ["throughput_medio", "1199.5"]])
            r = escalones.leer_resumen(ruta)
            self.assertEqual(r["k"], "50")
            self.assertEqual(escalones.numero(r, "throughput_medio"), 1199.5)


class Recursos(unittest.TestCase):
    VMSTAT = """procs -----------memory---------- ---swap-- -----io---- -system-- ------cpu----- -----timestamp-----
 r  b   swpd   free   buff  cache   si   so    bi    bo   in   cs us sy id wa st                 UTC
 1  0      0 2048000 100000 500000    0    0     0     0  100  200  1  1 98  0  0 2026-11-28 03:00:00
 2  0      0 1024000 100000 500000    0    0     0     0  100  200 40 10 50  0  0 2026-11-28 03:00:05
 4  0      0  512000 100000 500000    0    0     0     0  100  200 60 20 20  5  0 2026-11-28 03:00:10
"""

    def test_vmstat_descarta_la_primera_muestra(self):
        with tempfile.TemporaryDirectory() as d:
            ruta = os.path.join(d, "vmstat.log")
            with open(ruta, "w") as f:
                f.write(self.VMSTAT)
            cpu, mem, espera = recursos.resumen_vmstat(ruta)
            self.assertEqual(cpu, [50, 80])
            self.assertEqual(espera, [0, 5])
            self.assertEqual(min(mem), 500.0)

    def test_red_en_mbps_y_uso_de_la_tarjeta(self):
        with tempfile.TemporaryDirectory() as d:
            with open(os.path.join(d, "red.csv"), "w") as f:
                f.write("instante,interfaz,velocidad_mbps,rx_bytes,tx_bytes\n"
                        "2026-11-28T03:00:00.000Z,enp0s31f6,1000,0,0\n"
                        "2026-11-28T03:00:01.000Z,enp0s31f6,1000,12500000,1250000\n"
                        "2026-11-28T03:00:02.000Z,enp0s31f6,1000,25000000,2500000\n"
                        "2026-11-28T03:00:01.000Z,enp3s0f0,-1,0,0\n")
            r = recursos.resumen_red(os.path.join(d, "red.csv"))
            vel, rx, tx = r["enp0s31f6"]
            self.assertEqual(vel, 1000)
            self.assertAlmostEqual(max(rx), 100.0)   # 12,5 MB en 1 s = 100 Mb/s
            self.assertAlmostEqual(max(tx), 10.0)
            recursos.main(d)
            with open(os.path.join(d, "recursos-resumen.csv")) as f:
                texto = f.read()
            self.assertIn("red,enp0s31f6,uso_maximo_pct,10.0", texto)
            self.assertNotIn("enp3s0f0", texto)

    def test_memoria_de_docker(self):
        self.assertAlmostEqual(recursos.parsear_mem("512MiB / 7.6GiB"), 512)
        self.assertAlmostEqual(recursos.parsear_mem("1.5GiB / 7.6GiB"), 1536)


class Salida(unittest.TestCase):
    def test_resumen_completo_con_falla_y_conciliacion(self):
        with tempfile.TemporaryDirectory() as d:
            t0 = 1_800_000_000
            with open(os.path.join(d, "throughput.csv"), "w") as f:
                f.write("segundo,n\n")
                for i in range(200):
                    n = 0 if 120 <= i < 135 else 100
                    f.write(f"{analizar.datetime.fromtimestamp(t0 + i, analizar.timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ')},{n}\n")
            with open(os.path.join(d, "latencia.csv"), "w") as f:
                f.write("n,p50_ms,p95_ms,p99_ms,max_ms,media_ms\n1000,40.0,120.0,300.0,800.0,60.0\n")
            with open(os.path.join(d, "conciliacion.csv"), "w") as f:
                f.write("metrica,valor\naceptados,900\nfaltantes,2\nsin_confirmar_ausentes,1\n")
            with open(os.path.join(d, "eventos.csv"), "w") as f:
                f.write("instante,evento,detalle\n"
                        f"{analizar.datetime.fromtimestamp(t0 + 120, analizar.timezone.utc).strftime('%Y-%m-%dT%H:%M:%S.000Z')},FALLA,processing-10001\n")
            with open(os.path.join(d, "config.env"), "w") as f:
                f.write("K=50\nINSTANCIAS_PROCESSING=2\nCOMMIT=abc123\n")
            analizar.main(["--throughput", os.path.join(d, "throughput.csv"), "--latencia", os.path.join(d, "latencia.csv"),
                           "--conciliacion", os.path.join(d, "conciliacion.csv"), "--eventos", os.path.join(d, "eventos.csv"),
                           "--config", os.path.join(d, "config.env"), "--descartar", "60", "--salida", d,
                           "--corrida", "dist-k50-r1", "--objetivo", "distribuido"])
            r = escalones.leer_resumen(os.path.join(d, "resumen.csv"))
            self.assertEqual(r["k"], "50")
            self.assertEqual(r["commit"], "abc123")
            self.assertEqual(r["perdidas"], "3")
            self.assertEqual(r["latencia_p95_ms"], "120.0")
            self.assertEqual(r["recuperacion"], "RECUPERADO")
            self.assertIn(r["recuperacion_recuperacion_s"], [str(x) for x in range(15, 25)] + ["15.00", "20.00"])
            self.assertTrue(os.path.exists(os.path.join(d, "recuperacion.csv")))
            # los scripts de shell leen estos CSV con awk: fin de línea \n, sin \r (csv.writer usa \r\n por defecto)
            for nombre in ("resumen.csv", "recuperacion.csv"):
                with open(os.path.join(d, nombre), "rb") as f:
                    self.assertNotIn(b"\r", f.read(), nombre)


if __name__ == "__main__":
    unittest.main(verbosity=2)
