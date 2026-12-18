#!/usr/bin/env bash
set -euo pipefail
curl -sf http://localhost:8080/actuator/health >/dev/null
docker compose ps
echo "HEALTHCHECK_OK"