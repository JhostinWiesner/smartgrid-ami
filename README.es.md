# Smart Grid AMI

Telemetría AMI → estado de la red (R4) y balance energético con pérdidas no técnicas (R7).
Ingeniería de Software IV. Ver [AGENTS.md](AGENTS.md).

## Requisitos
- **JDK 17** (no 21). Si Gradle no lo encuentra, agregar en `%USERPROFILE%\.gradle\gradle.properties`:
  `org.gradle.java.installations.paths=C:\Program Files\Java\jdk-17...`
- No se necesita Gradle instalado: usar el wrapper.
- **`slice2java` 3.7.10** (compilador de Slice de ZeroC): `./gradlew build` lo necesita para generar los contratos de
  `contratos-ice`. Instalación en Ubuntu y variable `SLICE2JAVA`: ver [docs/despliegue-sala.md](docs/despliegue-sala.md).
- **Docker**: las pruebas del monolito y del distribuido usan Testcontainers (PostgreSQL 16, Kafka).

## Comandos
```
./gradlew build
./gradlew :comun:test
```
El archivo `telemetria_ami_piloto.csv` (47 GB) no está en el repositorio (ADR 0004).

## Reproducir los experimentos
Pasos en orden; cada uno enlaza el detalle. Las máquinas y los comandos son los de la sala 104M ([despliegue](docs/despliegue-sala.md)).

1. **Compilar y probar:** `./gradlew build` (JDK 17, Docker y `slice2java`; sin `sudo`, `scripts/sala/slice2java-docker.sh` lo corre en un
   contenedor).
2. **Preparar las máquinas** (una vez): llave entre máquinas, repositorio con deploy key de solo lectura, `scripts/sala/sala.env.104m` copiado a
   `sala.env` y `scripts/sala/en-todas.sh --chequeo`. → [Preparación](docs/despliegue-sala.md#preparación-una-vez)
3. **Cargar el dataset anual** (una vez; el CSV de 47 GB no está en el repositorio): precarga del monolito y del DataWarehouse del
   distribuido, 756.864.000 filas en ~13,5 min cada una. → [Cargar el dataset anual](docs/despliegue-sala.md#cargar-el-dataset-anual-una-sola-vez)
4. **Correr las pruebas** desde la máquina del simulador, siempre una a la vez: `scripts/pruebas/p1-escalones.sh` … `p5-notificacion.sh`,
   `p7-analisis.sh`. Monolito: [pruebas-sala.md](docs/pruebas-sala.md). Distribuido, paso a paso: [guia-distribuido.md](docs/guia-distribuido.md).
   Qué mide cada una: [plan-experimental.md](docs/plan-experimental.md). El simulador: [su README](src/simulador-ami/README.md).
5. **Resultados:** cada corrida deja `metricas/`, `recursos/` y `config.env` (con el commit); los agregados por prueba van a
   `resultados/104m/` ([índice](resultados/README.md)).

## Arquitectura y decisiones
- [Arquitectura](docs/arquitectura.md)
- [Contrato del datagrama](docs/contrato-datagrama.md)
- [Índice de ADR](docs/adr/README.md)
- [Calidad de datos](docs/calidad-datos.md)
- [Simulador AMI](docs/simulador.md) ([README del módulo](src/simulador-ami/README.md))
- [Monolito (línea base)](docs/monolito.md) · [Arquitectura distribuida](src/arquitectura-distribuida/README.md)
- [Cliente de medición E3](docs/cliente-medicion.md)

## Despliegue y pruebas en las salas
- [Despliegue en las salas](docs/despliegue-sala.md) · [Plan experimental (P1–P7)](docs/plan-experimental.md) ·
  [Orquestación de pruebas](docs/pruebas-sala.md)
