# Imagen del monolito. Primero se construye el jar (desde la raíz del repositorio):
#   ./gradlew :monolito-base:bootJar
# El contexto de construcción es la raíz del repositorio (ver docker-compose.yml).
FROM eclipse-temurin:17.0.13_11-jre

WORKDIR /app
COPY src/monolito-base/build/libs/monolito-base.jar /app/monolito-base.jar

# Los CSV de topología se montan en /app/data (solo lectura); la telemetría completa se monta solo para la precarga.
ENV SMARTGRID_DATA_DIR=/app/data \
    JAVA_OPTS=""
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -Duser.timezone=UTC -jar /app/monolito-base.jar"]
