#!/bin/bash
# Skin-test env — boot the main test client (offline "Dev", CSL classic skin).
# Singleplayer for own-skin tests, or "Multiplayer -> localhost" by hand.
# Mods (in forge_1_20_1/runs/skin-client/mods): CSL 15.1 Universal + SkinLayers 3D 1.11.4.
# --username Dev is passed explicitly (vanilla Main parses it; javap-verified)
# so the CSL LocalSkin file name is deterministic regardless of dev defaults.
set -euo pipefail
cd "$(dirname "$0")/.." || exit 1

# CSL 15.1 Universal compiles only 14/47 of its SRG transformation rules
# under FG7 userdev (official names); without this flag the unpatched
# skin-manager rule aborts the client. Runtime-configured, zero repo effect.
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-}-Dcustomskinloader.ignorePatchFailure=true"

exec ./gradlew :forge_1_20_1:runClient -Pactive_versions=forge-1.20.1 -PgameDir=runs/skin-client \
  --max-workers=2 --no-build-cache --console=plain \
  --args="--username Dev" "$@"
