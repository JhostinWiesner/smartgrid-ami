#!/usr/bin/env python3
"""Pruebas de verificar_r7.py (sin dependencias): python3 scripts/pruebas/test_verificar_r7.py"""
import json
import os
import tempfile
import unittest

import verificar_r7 as v

REF_CSV = """mes,nombre_mes,circuit_id,transformer_id,energia_inyectada_kwh,energia_registrada_medidores_kwh,perdidas_totales_kwh,porcentaje_perdidas,clasificacion_analitica
1,January,MT-01,T-101,30582.36,29516.12,1066.24,3.49,NORMAL (Pérdidas técnicas operativas)
2,February,MT-01,T-101,100.00,80.00,20.00,20.00,ALTO RIESGO (Pérdidas no técnicas / Fraude severo)
"""
NORMAL = "NORMAL (Pérdidas técnicas operativas)"
ALTO = "ALTO RIESGO (Pérdidas no técnicas / Fraude severo)"


def fila(mes, trafo, iny, reg, pct, cla):
    return {"mes": f"2025-{mes:02d}", "transformador_id": trafo, "energia_inyectada_kwh": iny,
            "energia_registrada_kwh": reg, "porcentaje_perdidas": pct, "clasificacion": cla}


def criticos_ok():
    return ([{"tipo_elemento": "TRANSFORMADOR", "elemento_id": t} for t in v.CRITICOS_TRANSFORMADOR]
            + [{"tipo_elemento": "CIRCUITO", "elemento_id": c} for c in v.CRITICOS_CIRCUITO])


class VerificarR7(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.ref = os.path.join(self.dir.name, "ref.csv")
        with open(self.ref, "w", encoding="utf-8") as f:
            f.write(REF_CSV)

    def tearDown(self):
        self.dir.cleanup()

    def test_filas_iguales_o_dentro_de_la_tolerancia_coinciden(self):
        filas = [fila(1, "T-101", 30582.36, 29516.11, 3.49, NORMAL),   # 0,01 de diferencia: dentro de la tolerancia
                 fila(2, "T-101", 100.0, 80.0, 20.0, ALTO)]
        self.assertEqual(v.verificar_balance(filas, v.leer_referencia(self.ref)), [])

    def test_una_diferencia_mayor_de_0_01_se_reporta(self):
        filas = [fila(1, "T-101", 30582.36, 29516.14, 3.49, NORMAL), fila(2, "T-101", 100.0, 80.0, 20.0, ALTO)]
        problemas = v.verificar_balance(filas, v.leer_referencia(self.ref))
        self.assertEqual(len(problemas), 1)
        self.assertIn("energia_registrada_kwh", problemas[0])

    def test_otra_clasificacion_se_reporta(self):
        filas = [fila(1, "T-101", 30582.36, 29516.12, 3.49, ALTO), fila(2, "T-101", 100.0, 80.0, 20.0, ALTO)]
        self.assertIn("clasificación", v.verificar_balance(filas, v.leer_referencia(self.ref))[0])

    def test_faltan_filas(self):
        problemas = v.verificar_balance([fila(1, "T-101", 30582.36, 29516.12, 3.49, NORMAL)], v.leer_referencia(self.ref))
        self.assertTrue(any("se esperaban 2" in p for p in problemas))
        self.assertTrue(any("falta la fila" in p for p in problemas))

    def test_un_valor_nulo_se_reporta_en_vez_de_romper(self):
        filas = [fila(1, "T-101", 30582.36, 29516.12, None, NORMAL), fila(2, "T-101", 100.0, 80.0, 20.0, ALTO)]
        self.assertEqual(len(v.verificar_balance(filas, v.leer_referencia(self.ref))), 1)

    def test_criticos_esperados(self):
        self.assertEqual(v.verificar_criticos(criticos_ok()), [])

    def test_criticos_distintos(self):
        c = [x for x in criticos_ok() if x["elemento_id"] != "T-412"]
        self.assertEqual(len(v.verificar_criticos(c)), 1)

    def test_main_devuelve_0_o_1(self):
        bal = os.path.join(self.dir.name, "bal.json")
        cri = os.path.join(self.dir.name, "cri.json")
        with open(bal, "w", encoding="utf-8") as f:
            json.dump({"filas": [fila(1, "T-101", 30582.36, 29516.12, 3.49, NORMAL),
                                 fila(2, "T-101", 100.0, 80.0, 20.0, ALTO)]}, f)
        with open(cri, "w", encoding="utf-8") as f:
            json.dump({"criticos": criticos_ok()}, f)
        self.assertEqual(v.main(["--balance", bal, "--criticos", cri, "--referencia", self.ref]), 0)
        with open(cri, "w", encoding="utf-8") as f:
            json.dump({"criticos": []}, f)
        self.assertEqual(v.main(["--balance", bal, "--criticos", cri, "--referencia", self.ref]), 1)


if __name__ == "__main__":
    unittest.main()
