#!/usr/bin/env bash
set -euo pipefail

BOOTSTRAP="${KAFKA_BOOTSTRAP:-localhost:9092}"
REPLICATION="${KAFKA_REPLICATION:-1}"

create_topic() {
  local topic="$1"
  local partitions="$2"
  kafka-topics.sh --bootstrap-server "$BOOTSTRAP" \
    --create --if-not-exists \
    --topic "$topic" \
    --partitions "$partitions" \
    --replication-factor "$REPLICATION"
}

create_topic "telemetria" 8
create_topic "eventos-criticos" 4
create_topic "reportes-campo" 4

echo "Topics creados en $BOOTSTRAP:"
kafka-topics.sh --bootstrap-server "$BOOTSTRAP" --list
