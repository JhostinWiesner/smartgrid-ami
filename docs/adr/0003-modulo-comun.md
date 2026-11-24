# 0003 Módulo comun con la lógica de dominio

- Estado: Aceptado
- Fecha: 2026-11-24

## Contexto
Ambos backends deben tener el mismo comportamiento externo; la comparación experimental solo es válida si el cálculo es idéntico.

## Decisión
Toda la lógica de dominio (modelo, estados, energía mensual, balance, porcentaje, clasificación, críticos) vive en `src/comun` como funciones puras, sin red ni base de datos. Los backends solo orquestan E/S.

## Alternativas consideradas
- Duplicar la lógica en cada backend: riesgo de divergencia y de sesgo en los experimentos.

## Consecuencias
- Una sola batería de pruebas valida el dominio, incluida la comparación con `balance_mensual_referencia.csv`.
- Los backends dependen de `comun`; `comun` no depende de ellos.
