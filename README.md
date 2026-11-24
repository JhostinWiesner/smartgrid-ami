# Smart Grid AMI

Telemetría AMI → estado de la red (R4) y balance energético con pérdidas no técnicas (R7).
Ingeniería de Software IV. Ver [AGENTS.md](AGENTS.md) y [docs/arquitectura.md](docs/arquitectura.md).

## Requisitos
- **JDK 17** (no 21). Si Gradle no lo encuentra, agregar en `%USERPROFILE%\.gradle\gradle.properties`:
  `org.gradle.java.installations.paths=C:\Program Files\Java\jdk-17...`
- No se necesita Gradle instalado: usar el wrapper.

## Comandos
```
./gradlew build
./gradlew :comun:test
```
El archivo `telemetria_ami_piloto.csv` (47 GB) no está en el repositorio (ADR 0004).
