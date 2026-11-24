# 0014 Resultados de R7 expuestos hacia la COD

- Estado: Aceptado
- Fecha: 2026-11-24

## Contexto
Los resultados de R7 (balance, porcentaje, clasificación y críticos) deben llegar a los analistas.

## Decisión
El nodo de analítica los expone mediante una interfaz provista que consume la COD, porque ahí viven la interfaz de usuario, la autenticación y los permisos.

## Alternativas consideradas
- Acceso directo del analista al nodo de analítica: descartado.

## Consecuencias
El nodo de analítica no gestiona usuarios ni permisos; depende de la COD para eso.
