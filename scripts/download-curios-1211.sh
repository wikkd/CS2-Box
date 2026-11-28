#!/usr/bin/env bash
# Download Curios API (饰品栏) neoforge 1.21.1 9.6.1 into local-repo so
# :v1_21_1 can resolve its compileOnly dependency
# (`top.theillusivec4:curios-neoforge:9.6.1+1.21.1:api`, used by the curios
# wearable player preview) and drop the full jar into the dev client mods for
# runtime testing (Artifacts 等 curios 系饰品 prerequisites ride separately).
#
# The jars are NOT committed (*.jar is gitignored). NeoForge 1.21.1 builds are
# official-mapped natively, so unlike the forge-1.20.1 line no remap pipeline
# runs here — the upstream jars land in the maven layout as-is.
#
# Source: the upstream maven (maven.theillusivec4.top), curios-neoforge
# 9.6.1+1.21.1. api.modrinth.com is unreachable from some networks; the
# upstream maven has served every 9.x+1.21.1 build directly.
set -euo pipefail

MAVEN_VERSION="9.6.1+1.21.1"
BASE="https://maven.theillusivec4.top/top/theillusivec4/curios/curios-neoforge"
ENC_VERSION="9.6.1%2B1.21.1"

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
MAVEN_DIR="${ROOT}/local-repo/top/theillusivec4/curios-neoforge/${MAVEN_VERSION}"
API_JAR="${MAVEN_DIR}/curios-neoforge-${MAVEN_VERSION}-api.jar"
FULL_JAR="${MAVEN_DIR}/curios-neoforge-${MAVEN_VERSION}.jar"
POM="${MAVEN_DIR}/curios-neoforge-${MAVEN_VERSION}.pom"
DEV_MODS="${ROOT}/v1_21_1/runs/client/mods"

fetch() {
    local url="$1" out="$2"
    local part="${out}.part"
    local attempt
    mkdir -p "$MAVEN_DIR"
    for attempt in 1 2 3; do
        echo "Downloading $(basename "$out") (curl attempt ${attempt}/3) ..."
        # -4/--http1.1 and no resume: same integrity reasoning as
        # download-curios-1201.sh (resumed or h2 streams can corrupt silently).
        if curl -4 --http1.1 -fL --retry 3 --retry-delay 2 \
                --connect-timeout 20 --max-time 300 -o "$part" "$url"; then
            if unzip -tq "$part" >/dev/null 2>&1; then
                mv "$part" "$out"
                return 0
            fi
            echo "download failed integrity check; retrying from scratch ..."
        fi
    done
    echo "ERROR: could not download a valid jar after all attempts." >&2
    return 1
}

[[ -f "$API_JAR" ]] || fetch "${BASE}/${ENC_VERSION}/curios-neoforge-${ENC_VERSION}-api.jar" "$API_JAR"
[[ -f "$FULL_JAR" ]] || fetch "${BASE}/${ENC_VERSION}/curios-neoforge-${ENC_VERSION}.jar" "$FULL_JAR"

if [[ ! -f "$POM" ]]; then
    # The upstream pom is minimal already; keep a committed-equivalent copy
    # shape so Gradle's mavenPom() metadata source resolves cleanly.
    cat > "$POM" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<project xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd"
         xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
  <modelVersion>4.0.0</modelVersion>
  <groupId>top.theillusivec4</groupId>
  <artifactId>curios-neoforge</artifactId>
  <version>${MAVEN_VERSION}</version>
</project>
EOF
fi

echo "Installed compileOnly artifact: $API_JAR"

# Dev client runtime (L4 testing): drop the full mod jar next to the other
# dev third-party mods when the runs tree exists. Idempotent; a missing runs
# directory (bare checkout / CI) just skips this.
if [[ -d "$DEV_MODS" ]]; then
    cp -f "$FULL_JAR" "${DEV_MODS}/curios-neoforge-${MAVEN_VERSION}.jar"
    echo "Deployed dev runtime jar: ${DEV_MODS}/curios-neoforge-${MAVEN_VERSION}.jar"
fi
