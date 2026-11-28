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

## Arquitectura y decisiones
- [Arquitectura](docs/arquitectura.md)
- [Contrato del datagrama](docs/contrato-datagrama.md)
- [Índice de ADR](docs/adr/README.md)
- [Calidad de datos](docs/calidad-datos.md)
- [Simulador AMI](docs/simulador.md)
- [Monolito (línea base)](docs/monolito.md) · [Arquitectura distribuida](src/arquitectura-distribuida/README.md)
- [Cliente de medición E3](docs/cliente-medicion.md)

## Despliegue y pruebas en las salas
- [Despliegue en las salas](docs/despliegue-sala.md) · [Plan experimental (P1–P6)](docs/plan-experimental.md) ·
  [Orquestación de pruebas](docs/pruebas-sala.md)
