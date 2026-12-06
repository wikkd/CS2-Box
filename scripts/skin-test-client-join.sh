#!/bin/bash
# Skin-test env — main client "Dev" auto-joins the skin-test server (localhost:25565).
# Server must be up first: scripts/skin-test-server.sh
set -euo pipefail
cd "$(dirname "$0")/.." || exit 1

# CSL 15.1 Universal compiles only 14/47 of its SRG transformation rules
# under FG7 userdev (official names); without this flag the unpatched
# skin-manager rule aborts the client. Runtime-configured, zero repo effect.
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-}-Dcustomskinloader.ignorePatchFailure=true"

exec ./gradlew :forge_1_20_1:runClient -Pactive_versions=forge-1.20.1 -PgameDir=runs/skin-client \
  --max-workers=2 --no-build-cache --console=plain \
  --args="--quickPlayMultiplayer localhost:25565 --username Dev" "$@"
