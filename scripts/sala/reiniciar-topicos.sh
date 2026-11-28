#!/usr/bin/env bash
# Borra y vuelve a crear los tópicos de Kafka (telemetria 8 particiones, eventos-criticos 4, reportes-campo 4): deja el broker
# sin mensajes pendientes ni offsets del grupo de consumidores entre corridas. Correr con Processing detenido.
# Uso: scripts/sala/reiniciar-topicos.sh   (en la máquina IP_BROKER)

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
set -euo pipefail
cargar_env
COMPOSE=(docker compose -f "$REPO_DIR/docker/distribuido/docker-compose.yml")
kafka_topics() { "${COMPOSE[@]}" exec -T kafka sh -c "exec /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 $*"; }

info "Borrando los tópicos"
kafka_topics "--delete --if-exists --topic telemetria,eventos-criticos,reportes-campo" >/dev/null 2>&1 || true
# el borrado es asíncrono: esperar a que desaparezcan
for _ in $(seq 1 60); do
  [ -z "$(kafka_topics '--list' 2>/dev/null | tr -d '\r')" ] && break
  sleep 1
done

crear() {   # nombre particiones
  local intento
  for intento in $(seq 1 30); do
    kafka_topics "--create --if-not-exists --topic $1 --partitions $2 --replication-factor 1" >/dev/null 2>&1 && return 0
    sleep 2
  done
  fallar "No se pudo crear el tópico $1"
}
crear telemetria 8
crear eventos-criticos 4
crear reportes-campo 4
info "Tópicos recreados: $(kafka_topics '--list' | tr -d '\r' | tr '\n' ' ')"
