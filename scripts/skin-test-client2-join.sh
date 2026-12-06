#!/bin/bash
# Skin-test env — second client auto-joins as offline "Builder" (CSL slim skin).
# 1.20.1 vanilla Main parses --username (javap-verified), so the offline profile
# is Builder regardless of the dev default "Dev".
# Server must be up first: scripts/skin-test-server.sh
set -euo pipefail
cd "$(dirname "$0")/.." || exit 1

# CSL 15.1 Universal compiles only 14/47 of its SRG transformation rules
# under FG7 userdev (official names); without this flag the unpatched
# skin-manager rule aborts the client. Runtime-configured, zero repo effect.
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-}-Dcustomskinloader.ignorePatchFailure=true"

exec ./gradlew :forge_1_20_1:runClient -Pactive_versions=forge-1.20.1 -PgameDir=runs/skin-client-2 \
  --max-workers=2 --no-build-cache --console=plain \
  --args="--quickPlayMultiplayer localhost:25565 --username Builder" "$@"
