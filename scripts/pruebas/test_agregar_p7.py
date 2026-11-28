#!/usr/bin/env python3
"""Pruebas de agregar_p7.py: python3 scripts/pruebas/test_agregar_p7.py"""
import unittest

import agregar_p7 as a


def corrida(impl, n, dur, estado="COMPLETADA", verif="OK"):
    return {"corrida": f"{impl}-p7-w{n}", "impl": impl, "trabajadores": str(n), "lecturas": "756864000",
            "duracion_s": str(dur), "estado": estado, "verificacion": verif}


class AgregarP7(unittest.TestCase):
    def test_promedia_repeticiones_y_calcula_aceleracion_y_eficiencia(self):
        filas = [corrida("mono", 1, 1000), corrida("mono", 1, 1100),
                 corrida("dist", 1, 1000), corrida("dist", 1, 1000),
                 corrida("dist", 2, 500), corrida("dist", 2, 540),
                 corrida("dist", 4, 260)]
        r = {(x["impl"], x["trabajadores"]): x for x in a.promedios(filas)}
        self.assertEqual(r[("mono", 1)]["duracion_media_s"], 1050.0)
        self.assertEqual(r[("dist", 1)]["aceleracion_vs_dist_1"], 1.0)
        self.assertEqual(r[("dist", 2)]["duracion_media_s"], 520.0)
        self.assertEqual(r[("dist", 2)]["aceleracion_vs_dist_1"], 1.92)
        self.assertEqual(r[("dist", 2)]["eficiencia"], 0.96)
        self.assertEqual(r[("dist", 4)]["aceleracion_vs_dist_1"], 3.85)
        self.assertEqual(r[("dist", 4)]["aceleracion_vs_mono"], 4.04)
        self.assertEqual(r[("mono", 1)]["aceleracion_vs_dist_1"], "")

    def test_ignora_las_corridas_fallidas_o_que_no_coinciden_con_la_referencia(self):
        filas = [corrida("dist", 1, 1000), corrida("dist", 1, 9999, estado="FALLIDA"),
                 corrida("dist", 1, 8888, verif="DIFERENCIAS")]
        r = a.promedios(filas)
        self.assertEqual(len(r), 1)
        self.assertEqual(r[0]["corridas"], 1)
        self.assertEqual(r[0]["duracion_media_s"], 1000.0)

    def test_sin_la_base_de_un_worker_no_hay_aceleracion(self):
        r = a.promedios([corrida("dist", 2, 500)])
        self.assertEqual(r[0]["aceleracion_vs_dist_1"], "")
        self.assertEqual(r[0]["aceleracion_vs_mono"], "")


if __name__ == "__main__":
    unittest.main()
