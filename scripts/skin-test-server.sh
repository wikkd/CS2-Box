#!/bin/bash
# Skin-test env — boot the minimal dedicated server (offline duo leg).
#
# Env layout (all under forge_1_20_1/runs/, gitignored):
#   runs/skin-server   dedicated server, csgobox-only (classpath), online-mode=off,
#                      RCON 25576 (pw csboxdev), fresh world
#   runs/skin-client   dev client "Dev",    mods: CSL 15.1 Universal + SkinLayers 3D 1.11.4
#                      LocalSkin: skins/Dev.png (classic, orange/teal)
#   runs/skin-client-2 dev client "Builder", same mods
#                      LocalSkin: skins/Builder.png (slim, green/yellow)
#
# Nothing here touches the maintainer's forge_1_20_1/run dev env.
#
# Before ANY launch: AGENTS.md concurrency probe + machine-load gate apply.
# Usage:
#   scripts/skin-test-server.sh          # foreground server (Ctrl+C stops)
#   scripts/skin-test-server.sh boot-wait# helper below: boot in bg, wait Done, print RCON hint
set -euo pipefail
cd "$(dirname "$0")/.." || exit 1

MODULE=:forge_1_20_1
FLAGS="-Pactive_versions=forge-1.20.1 --max-workers=2 --no-build-cache --console=plain"

if [[ "${1:-}" == "boot-wait" ]]; then
  # Background boot + wait for Done( — used by the smoke checklist.
  ./gradlew "$MODULE:runServer" -PgameDir=runs/skin-server $FLAGS > build/tmp/skin-test/server-boot.log 2>&1 &
  GPID=$!
  echo "server gradle pid=$GPID, waiting for Done( (max 300s)..."
  t=0
  while [ "$t" -lt 300 ]; do
    if grep -q "Done (" forge_1_20_1/runs/skin-server/logs/latest.log 2>/dev/null; then
      echo "SERVER UP (port 25565, rcon 25576). RCON: python -I scripts/l4/rcon.py 127.0.0.1 25576 csboxdev '<cmd>'"
      exit 0
    fi
    if grep -qE "Exception in thread .main.|FAILURE: Build failed" build/tmp/skin-test/server-boot.log 2>/dev/null; then
      echo "SERVER BOOT FAILED — tail:"; tail -30 build/tmp/skin-test/server-boot.log; exit 2
    fi
    sleep 5; t=$((t+5))
  done
  echo "TIMEOUT waiting for Done( after 300s"; exit 2
fi

# Default: foreground server (interactive leg)
exec ./gradlew "$MODULE:runServer" -PgameDir=runs/skin-server $FLAGS --console=plain
