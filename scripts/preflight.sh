#!/usr/bin/env bash
# preflight.sh — 发布前静态门禁一键全跑（L1 收口）
#
# 把 build.yml 的 common-test job 与本地发布流程收敛成一条命令：十一道静态门禁
# + 门禁自测，顺序执行、逐项汇总，任一失败即非零退出。默认**不调用 Gradle**
# （秒级完成，适合每次提交前跑）；加 --with-gradle 追加单元测试与架构约束。
#
# 门禁清单（顺序 = 由快到慢）：
#   0. 门禁自测（meta）          scripts/check-gates-selftest.py
#   1. 版本四同步                scripts/check-version.sh
#   2. AnimRenderOps 签名漂移    scripts/check-animops-drift.sh
#   3. 平台镜像漂移（26 家族）   scripts/check-platform-drift.py
#   4. compat-pack 箱子 JSON     scripts/check-ids.py
#   5. 热类可选模组引用          scripts/check-hot-class-refs.py
#   6. 语言文件键集/占位符       scripts/check-lang-parity.py
#   7. 配方/战利品表/成就时代副本 scripts/check-era-resources.py
#   8. 物品模型定义/贴图引用     scripts/check-item-definitions.py
#   9. 发布 jar 内容完整性       scripts/check-jar-contents.py
#  10. dev 运行时缓存完整性      scripts/check-dev-cache.py
#  11. common 单测 + 架构约束    ./gradlew :common:test :common:checkCommonArchitecture
#
# 用法:
#   scripts/preflight.sh                 # 静态门禁（0-10）
#   scripts/preflight.sh --with-gradle   # 追加 11
#   scripts/preflight.sh --strict-jar    # jar 陈旧也判失败（发布前建议开）
#   scripts/preflight.sh --require-jars  # 九个平台缺 jar 判失败
#
# 退出码: 0 = 全绿；1 = 有门禁失败；2 = 环境错误（不在仓库根 / 缺 python）。

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || { echo "ERROR: cannot cd to $ROOT" >&2; exit 2; }

if [ ! -f gradle.properties ]; then
  echo "ERROR: gradle.properties not found — run from the repo root" >&2
  exit 2
fi

WITH_GRADLE=0
STRICT_JAR=0
REQUIRE_JARS=0
for arg in "$@"; do
  case "$arg" in
    --with-gradle) WITH_GRADLE=1 ;;
    --strict-jar) STRICT_JAR=1 ;;
    --require-jars|--require-all) REQUIRE_JARS=1 ;;
    -h|--help) sed -n '2,26p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "ERROR: unknown argument: $arg" >&2; exit 2 ;;
  esac
done

if command -v python3 >/dev/null 2>&1; then
  PY=python3
elif command -v python >/dev/null 2>&1; then
  PY=python
else
  echo "ERROR: python3/python not found" >&2
  exit 2
fi

JAR_ARGS=()
[ "$STRICT_JAR" -eq 1 ] && JAR_ARGS+=("--strict")
[ "$REQUIRE_JARS" -eq 1 ] && JAR_ARGS+=("--require-all")

FAILED=0
PASSED=0
declare -a SUMMARY

run_gate() {
  local name="$1"; shift
  echo
  echo "===== ${name}"
  "$@"
  local rc=$?
  if [ "$rc" -eq 0 ]; then
    PASSED=$((PASSED + 1))
    SUMMARY+=("PASS  ${name}")
  else
    FAILED=$((FAILED + 1))
    SUMMARY+=("FAIL  ${name} (rc=${rc})")
  fi
  return 0
}

START=$(date +%s)

run_gate "gate selftest (meta)"     "$PY" -I scripts/check-gates-selftest.py
run_gate "version sync"            bash scripts/check-version.sh
run_gate "AnimRenderOps drift"     bash scripts/check-animops-drift.sh
run_gate "platform mirror drift"   "$PY" -I scripts/check-platform-drift.py --baseline scripts/drift-baseline.json
run_gate "compat-pack ids"         "$PY" -I scripts/check-ids.py
run_gate "hot-class opt refs"      "$PY" -I scripts/check-hot-class-refs.py
run_gate "lang parity"             "$PY" -I scripts/check-lang-parity.py
run_gate "era resources"           "$PY" -I scripts/check-era-resources.py
run_gate "item definitions"        "$PY" -I scripts/check-item-definitions.py
run_gate "release jar contents"    "$PY" -I scripts/check-jar-contents.py "${JAR_ARGS[@]+"${JAR_ARGS[@]}"}"
run_gate "dev cache integrity"     "$PY" -I scripts/check-dev-cache.py

if [ "$WITH_GRADLE" -eq 1 ]; then
  # Windows 维护机曾把缓存放在 E:/Gradle/.gradle；本机（macOS/Linux）沿用
  # Gradle 默认 ~/.gradle，不覆盖调用方显式设置的 GRADLE_USER_HOME。
  case "$(uname -s 2>/dev/null || echo unknown)" in
    MINGW*|MSYS*|CYGWIN*)
      if [ -z "${GRADLE_USER_HOME:-}" ] && [ -d "E:/Gradle/.gradle" ]; then
        export GRADLE_USER_HOME="E:/Gradle/.gradle"
      fi
      ;;
  esac
  run_gate "common tests + arch" \
    ./gradlew :common:test :common:checkCommonArchitecture \
      --max-workers=2 --no-build-cache --console=plain -Pactive_versions=1.21.1
fi

ELAPSED=$(( $(date +%s) - START ))

echo
echo "================ PREFLIGHT SUMMARY (${ELAPSED}s) ================"
for line in "${SUMMARY[@]}"; do
  echo "  $line"
done
echo "==============================================================="

if [ "$FAILED" -ne 0 ]; then
  echo "PREFLIGHT FAILED: ${FAILED} gate(s) failed, ${PASSED} passed" >&2
  exit 1
fi
echo "PREFLIGHT OK: ${PASSED} gate(s) passed"
