#!/usr/bin/env bash
set -euo pipefail
PREV_TAG="${1:-}"
docker compose down
if [ -n "$PREV_TAG" ]; then
  git checkout "$PREV_TAG"
fi
docker compose up -d --build
echo "ROLLBACK_COMPLETE"