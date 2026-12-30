#!/usr/bin/env bash
# local-test-pipeline.sh — 本机完整测试流程一键入口（L1 静态/单测 → L2 九平台 → L3 GameTest）
#
# 与 .github/workflows/build.yml + gametest.yml 口径对齐，并严格遵循 AGENTS.md：
#   * 启动任何 Gradle 前做「并发协作探测」（java+gradle 进程 / daemon 日志 /
#     源码成批 mtime）+「机器负载确认」；命中即停，不自动重试。
#   * 所有 Gradle 调用串行，每次带 --max-workers=2，每次只构建一个 MC 版本
#     （-Pactive_versions=<v>），不动 gradle.properties 的内存参数。
#   * L2 每个平台单条 Gradle 调用串起 compileJava / test / checkDistSafety /
#     组装任务；随后跑产物门禁（jar 内容 + 热类字节码）。
#   * L3 覆盖六个有真实用例的平台；forge_26_1_2 / forge_26_2 上游不接
#     gatherTests、fabric_1_21_1 上游 dev 服务器 LanguageMixin 崩溃，均显式跳过。
#
# 用法:
#   scripts/local-test-pipeline.sh --dry-run              # 打印将执行的完整计划，不跑
#   scripts/local-test-pipeline.sh --layer l1              # 静态门禁 + common 单测
#   scripts/local-test-pipeline.sh --module forge_1_20_1   # 仅该平台的 L2 + L3
#   scripts/local-test-pipeline.sh --layer l2,l3           # 全平台编译与 GameTest
#   scripts/local-test-pipeline.sh                         # L1 + L2 + L3 全量
#   scripts/local-test-pipeline.sh --release               # 发布口径组装（SRG/remapJar）
#   scripts/local-test-pipeline.sh --rerun --continue      # 强制重跑且失败不中断
#   scripts/local-test-pipeline.sh --from-failed           # 仅重跑最近一次失败的层/平台
#
# 选项:
#   --layer <l1|l2|l3|l1,l2,l3|all>   默认 all
#   --module <module>[,<module>...]   仅跑指定平台（逗号分隔）
#   --dry-run                         只打印计划
#   --skip-env                        跳过环境自检中的 JDK/依赖检查（仍做并发探测）
#   --rerun                           Gradle 加 --rerun-tasks（拒绝 UP-TO-DATE 假绿）
#   --release                         L2 组装任务改用发布产物（renameJar / build）
#   --continue                        某阶段失败后继续后续阶段（最终仍返回非零）
#   --net-retries <n>                 仅网络/DNS 类 Gradle 失败的重试次数（默认 2）
#   --from-failed[=<目录>]            读取最近一次（或指定）summary.txt，仅重跑失败层/平台
#   --force-load                      忽略负载阈值（仍执行并发探测）
#   -h|--help                         显示本说明
#
# 退出码: 0 = 全绿；1 = 有阶段失败；2 = 环境/并发/负载前置不满足
#
# 日志: local-tmp/test-pipeline-<时间戳>/<stage>-<module>.log + summary.txt

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || { echo "ERROR: cannot cd to $ROOT" >&2; exit 2; }
[ -f gradle.properties ] || { echo "ERROR: not at repo root (gradle.properties missing)" >&2; exit 2; }

# ---------------------------------------------------------------------------
# 平台矩阵（字段: module|version_key|java|ci_assemble|release_assemble|dist_safety|gametest）
# gametest: yes / no（上游无注册路径）/ blocked（上游 dev 服务器已知崩溃）
# ---------------------------------------------------------------------------
PLATFORMS=(
  "v1_21_1|1.21.1|21|jar|jar|yes|yes"
  "v26_1_2|26.1.2|25|jar|jar|yes|yes"
  "v26_2|26.2|25|jar|jar|yes|yes"
  "forge_1_18_2|forge-1.18.2|17|jar|renameJar|yes|yes"
  "forge_1_20_1|forge-1.20.1|17|jar|renameJar|yes|yes"
  "forge_26_1_2|forge-26.1.2|25|jar|jar|yes|no"
  "forge_26_2|forge-26.2|25|jar|jar|yes|no"
  "fabric_1_21_1|fabric-1.21.1|21|remapJar|build|no|blocked"
  "fabric_26_1_2|fabric-26.1.2|25|jar|build|no|yes"
)

LAYERS="l1 l2 l3"
EXPLICIT_LAYER=0
EXPLICIT_MODULE=0
MODULE_FILTER=""
FROM_FAILED=0
RESUME_DIR=""
DRY_RUN=0
SKIP_ENV=0
RERUN=0
RELEASE_MODE=0
CONTINUE_ON_FAIL=0
FORCE_LOAD=0
NET_RETRIES=2
LOGDIR=""

while [ $# -gt 0 ]; do
  case "$1" in
    --layer=*)       LAYERS="${1#*=}"; EXPLICIT_LAYER=1; shift ;;
    --layer)         shift; [ $# -gt 0 ] || { echo "ERROR: --layer requires a value" >&2; exit 2; }; LAYERS="$1"; EXPLICIT_LAYER=1; shift ;;
    --module=*)      MODULE_FILTER="${1#*=}"; EXPLICIT_MODULE=1; shift ;;
    --module)        shift; [ $# -gt 0 ] || { echo "ERROR: --module requires a value" >&2; exit 2; }; MODULE_FILTER="$1"; EXPLICIT_MODULE=1; shift ;;
    --dry-run)       DRY_RUN=1; shift ;;
    --skip-env)      SKIP_ENV=1; shift ;;
    --rerun)         RERUN=1; shift ;;
    --release)       RELEASE_MODE=1; shift ;;
    --continue)      CONTINUE_ON_FAIL=1; shift ;;
    --net-retries=*) NET_RETRIES="${1#*=}"; shift ;;
    --net-retries)   shift; [ $# -gt 0 ] || { echo "ERROR: --net-retries requires a value" >&2; exit 2; }; NET_RETRIES="$1"; shift ;;
    --from-failed)   FROM_FAILED=1; shift ;;
    --from-failed=*) FROM_FAILED=1; RESUME_DIR="${1#*=}"; shift ;;
    --force-load)    FORCE_LOAD=1; shift ;;
    -h|--help)       sed -n '2,39p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "ERROR: unknown argument: $1" >&2; exit 2 ;;
  esac
done

if [ "$FROM_FAILED" -eq 1 ]; then
  if [ "$EXPLICIT_LAYER" -eq 1 ] || [ "$EXPLICIT_MODULE" -eq 1 ]; then
    echo "ERROR: --from-failed 不能与 --layer / --module 同时使用" >&2
    exit 2
  fi
  if [ -z "$RESUME_DIR" ]; then
    RESUME_DIR="$(ls -dt local-tmp/test-pipeline-*/summary.txt 2>/dev/null | head -n 1)"
    RESUME_DIR="${RESUME_DIR%/summary.txt}"
  fi
  [ -n "$RESUME_DIR" ] && [ -f "$RESUME_DIR/summary.txt" ] || {
    echo "ERROR: 找不到可续跑的 summary.txt（目录: ${RESUME_DIR:-无}）" >&2
    exit 2
  }
  fl_layers=""; fl_modules=""
  while IFS= read -r line; do
    case "$line" in
      "FAIL  L1 "*) fl_layers="$fl_layers l1" ;;
      "FAIL  L2 "*)
        fl_layers="$fl_layers l2"
        f_m="$(echo "$line" | awk '{print $3}')"
        case "$f_m" in jar-contents|hot-class) ;; *) fl_modules="$fl_modules $f_m" ;; esac
        ;;
      "FAIL  L3 "*)
        fl_layers="$fl_layers l3"
        f_m="$(echo "$line" | awk '{print $3}')"
        [ "$f_m" = "GameTest" ] && f_m="$(echo "$line" | awk '{print $4}')"
        case "$f_m" in no|blocked) ;; *) fl_modules="$fl_modules $f_m" ;; esac
        ;;
    esac
  done < "$RESUME_DIR/summary.txt"
  LAYERS="$(echo "$fl_layers" | tr ' ' '\n' | awk 'NF && !seen[$0]++' | tr '\n' ' ')"
  MODULE_FILTER="$(echo "$fl_modules" | tr ' ' '\n' | awk 'NF && !seen[$0]++' | paste -sd, -)"
  if [ -z "$LAYERS" ]; then
    echo "上次运行（${RESUME_DIR}）无失败项，无需续跑。"
    exit 0
  fi
  echo "续跑来源: $RESUME_DIR/summary.txt -> layers=$LAYERS module=${MODULE_FILTER:-all}"
fi

LAYERS="$(echo "$LAYERS" | tr ',' ' ')"
if [ "$LAYERS" = "all" ]; then LAYERS="l1 l2 l3"; fi
for l in $LAYERS; do
  case "$l" in l1|l2|l3) ;; *) echo "ERROR: unknown layer: $l" >&2; exit 2 ;; esac
done

# ---------------------------------------------------------------------------
# 汇总与执行器
# ---------------------------------------------------------------------------
PASS=0
FAIL=0
SKIP=0
declare -a RESULTS

record() {
  local status="$1" name="$2" detail="${3:-}"
  RESULTS+=("$status  $name${detail:+  ($detail)}")
  case "$status" in
    PASS) PASS=$((PASS + 1)) ;;
    FAIL) FAIL=$((FAIL + 1)) ;;
    SKIP) SKIP=$((SKIP + 1)) ;;
  esac
  printf '[%s] %s%s\n' "$status" "$name" "${detail:+ — $detail}"
}

finish() {
  if [ -n "$LOGDIR" ]; then
    {
      echo "CS2-Box local test pipeline  $(date '+%Y-%m-%d %H:%M:%S')"
      echo "layers=$LAYERS module=${MODULE_FILTER:-all} release=$RELEASE_MODE rerun=$RERUN"
      echo "PASS=$PASS FAIL=$FAIL SKIP=$SKIP"
      echo
      printf '%s\n' "${RESULTS[@]+"${RESULTS[@]}"}"
    } > "$LOGDIR/summary.txt"
    echo "日志目录: $LOGDIR"
  fi
  if [ "$FAIL" -ne 0 ]; then
    echo "LOCAL PIPELINE FAILED: $FAIL failed, $PASS passed, $SKIP skipped" >&2
    exit 1
  fi
  echo "LOCAL PIPELINE OK: $PASS passed, $SKIP skipped"
  exit 0
}

run_step() {
  local name="$1" logfile="$2"; shift 2
  if [ "$DRY_RUN" -eq 1 ]; then
    echo "[PLAN] $name"
    echo "       $*"
    return 0
  fi
  echo
  echo "===== $name"
  # 每个 Gradle 步骤前复查并发信号：长链路中途若其他 agent 开始改代码，
  # 立刻停（否则产物门禁会把竞态误报为陈旧 jar / 编译失败）。
  case "$name" in
    "L2 "*|"L3 GameTest"*)
      probe_concurrency || {
        echo "中途命中并发信号，终止本轮测试流程" >&2
        record "FAIL" "$name" "并发协作探测命中（中途中止）"
        finish
      }
      ;;
  esac
  echo "  \$ $*"
  if [ -n "$logfile" ]; then
    local attempt=0 rc=1
    while [ "$attempt" -le "$NET_RETRIES" ]; do
      "$@" > "$logfile" 2>&1
      rc=$?
      [ "$rc" -eq 0 ] && break
      # 仅对瞬时网络/DNS 下载错误重试；编译/测试/断言失败不重试，避免掩盖真问题。
      # 并发信号优先，命中即终止（AGENTS.md）。
      if [ "$attempt" -lt "$NET_RETRIES" ] && grep -qE 'UnresolvedAddressException|UnknownHostException|ConnectException|Failed to download|piston-meta\.mojang\.com|downloadLauncherManifest' "$logfile"; then
        attempt=$((attempt + 1))
        echo "  网络类失败，第 $attempt/$NET_RETRIES 次重试前复查并发信号..." >&2
        probe_concurrency || {
          echo "中途命中并发信号，终止本轮测试流程" >&2
          record "FAIL" "$name" "并发协作探测命中（中途中止）"
          finish
        }
        echo "  \$ $* (retry $attempt)"
        continue
      fi
      break
    done
    if [ "$rc" -eq 0 ]; then
      tail -n 6 "$logfile"
      record "PASS" "$name"
    else
      echo "  FAILED (rc=$rc), tail of $logfile:" >&2
      tail -n 40 "$logfile" >&2
      record "FAIL" "$name" "rc=$rc"
    fi
    return "$rc"
  fi
  "$@"
  local rc=$?
  if [ "$rc" -eq 0 ]; then
    record "PASS" "$name"
  else
    record "FAIL" "$name" "rc=$rc"
  fi
  return "$rc"
}

# ---------------------------------------------------------------------------
# L0: 环境自检 + 并发协作探测 + 机器负载门
# ---------------------------------------------------------------------------
probe_concurrency() {
  local hits=()
  local daemon_enabled=0
  grep -q '^org.gradle.daemon=true' gradle.properties && daemon_enabled=1

  # 信号 1: 真实 java 进程（comm 严格匹配）且命令行含 gradle；
  # 用 comm 过滤避免把 bash/zsh 包装命令行里的 "java"/"gradle" 字样误判。
  local procs
  procs="$(ps -Ao pid=,comm=,command= 2>/dev/null | awk '$2 ~ /(^|\/)java$/ && tolower($0) ~ /gradle/ {print $1" "$2}' || true)"
  if [ -n "$procs" ]; then hits+=("java+gradle 进程: $(echo "$procs" | head -n 2 | tr '\n' '; ')"); fi
  # 信号 2: daemon 日志近 1–2 分钟仍在更新；daemon=false 的「一进程一构建」
  # 模型下，刚结束的构建会留下新鲜日志，需配合活着的 java 进程才算活跃。
  local daemons
  daemons="$(find "$HOME/.gradle/daemon" -type f -name '*.log' -mmin -2 2>/dev/null | head -n 3)"
  if [ -n "$daemons" ] && { [ "$daemon_enabled" -eq 1 ] || [ -n "$procs" ]; }; then
    hits+=("daemon 日志活跃: $(echo "$daemons" | tr '\n' '; ')")
  fi
  # 信号 3: 工作区源码近 60 秒内成批 mtime 变化（>=3 个文件）
  # 排除 local-tmp/：该目录是日志/基线 worktree 等临时区，检出动作不代表他人在改产品源码。
  local src_count
  src_count="$(find "$ROOT" -path '*/src/*' -not -path "$ROOT/local-tmp/*" -type f -mmin -1 2>/dev/null | wc -l | tr -d ' ')"
  if [ "$src_count" -ge 3 ]; then hits+=("源码近 60 秒批量变更 ($src_count 个文件)"); fi
  # 信号 4: 同一文件两次读取不一致需人工确认（脚本无法可靠自动判定）

  if [ "${#hits[@]}" -gt 0 ]; then
    echo "并发协作探测命中，按 AGENTS.md 本轮不得启动编译:" >&2
    for h in "${hits[@]}"; do echo "  - $h" >&2; done
    return 1
  fi
  echo "并发协作探测: 无其他 agent 编译信号（信号 4 同文件竞态请人工确认）"
  return 0
}

probe_load() {
  local load1 cores threshold
  load1="$(uptime | sed -E 's/.*load averages?: ([0-9.]+).*/\1/')"
  cores="$(sysctl -n hw.ncpu 2>/dev/null || nproc 2>/dev/null || echo 4)"
  threshold="$(awk -v c="$cores" 'BEGIN { printf "%.1f", c * 1.5 }')"
  if [ "$FORCE_LOAD" -eq 1 ]; then
    echo "机器负载: load1=$load1 / cores=${cores}（--force-load 已忽略阈值）"
    return 0
  fi
  if awk -v l="$load1" -v t="$threshold" 'BEGIN { exit !(l > t) }'; then
    echo "机器负载过高: load1=$load1 > 阈值 $threshold (cores=$cores)，请等空闲时段或显式 --force-load" >&2
    return 1
  fi
  echo "机器负载: load1=$load1 / cores=$cores / 阈值=$threshold"
  return 0
}

probe_env() {
  local missing=()
  command -v python3 >/dev/null 2>&1 || missing+=("python3")
  [ -x ./gradlew ] || missing+=("gradlew (chmod +x)")
  [ -d local-repo ] || missing+=("local-repo/ (compileOnly 依赖)")

  # Gradle 自身至少 Java 21；17/21/25 toolchain 由本机安装提供
  local jv
  jv="$(java -version 2>&1 | head -n 1 | sed -E 's/.*"([0-9]+).*/\1/')"
  case "$jv" in
    21|25|2[6-9]|[3-9][0-9]) echo "Gradle 启动 JVM: Java $jv" ;;
    *) missing+=("Java >=21 for Gradle (当前 $jv)" ) ;;
  esac

  if [ "$SKIP_ENV" -eq 0 ]; then
    local found17=0 found21=0 found25=0 home
    for home in \
      "${JAVA_HOME:-}" \
      /Library/Java/JavaVirtualMachines/*/Contents/Home \
      "$HOME"/.gradle/jdks/*/Contents/Home \
      "$HOME"/.gradle/jdks/*/Home \
      /usr/lib/jvm/*; do
      [ -n "$home" ] && [ -x "$home/bin/javac" ] || continue
      local v
      v="$("$home/bin/javac" -version 2>&1 | grep -oE '[0-9]+' | head -n 1)"
      case "$v" in
        17) found17=1 ;;
        21) found21=1 ;;
        25) found25=1 ;;
      esac
    done
    echo "Toolchain 探测: Java17=$found17 Java21=$found21 Java25=$found25"
    [ "$found17" -eq 1 ] || missing+=("JDK 17 toolchain (forge_1_18_2 / forge_1_20_1)")
    [ "$found21" -eq 1 ] || missing+=("JDK 21 toolchain (v1_21_1 / fabric_1_21_1)")
    [ "$found25" -eq 1 ] || missing+=("JDK 25 toolchain (26.x 五平台)")

    # 三个 1.21.1 平台需要的非提交 compileOnly 依赖
    local dep_hints=()
    [ -f local-repo/com/tacz/tacz/1.1.8-hotfix/tacz-1.1.8-hotfix.jar ] || dep_hints+=("scripts/download-tacz.sh + scripts/download-tacz-1201.sh")
    [ -f local-repo/com/simibubi/create/create/6.0.10/create-6.0.10.jar ] || dep_hints+=("python3 scripts/download-create-deps.py")
    [ -f local-repo/top/theillusivec4/curios-neoforge/9.6.1+1.21.1/curios-neoforge-9.6.1+1.21.1.jar ] || dep_hints+=("bash scripts/download-curios-1211.sh")
    if [ "${#dep_hints[@]}" -gt 0 ]; then
      echo "local-repo 缺少部分 compileOnly 依赖，可按需执行: ${dep_hints[*]}" >&2
    fi
  fi

  if [ "${#missing[@]}" -gt 0 ]; then
    echo "环境自检未通过:" >&2
    for m in "${missing[@]}"; do echo "  - $m" >&2; done
    return 1
  fi
  echo "环境自检: OK"
  return 0
}

if [ "$DRY_RUN" -eq 1 ]; then
  echo "=== DRY RUN: 并发/环境探测 ==="
  probe_concurrency || exit 2
  probe_load || exit 2
  probe_env || exit 2
else
  mkdir -p local-tmp
  LOGDIR="local-tmp/test-pipeline-$(date +%Y%m%d-%H%M%S)"
  mkdir -p "$LOGDIR"
  echo "日志目录: $LOGDIR"
  probe_concurrency || exit 2
  probe_load || exit 2
  probe_env || exit 2
fi

GRADLE_FLAGS=(--console=plain --max-workers=2 --no-build-cache)
[ "$RERUN" -eq 1 ] && GRADLE_FLAGS+=(--rerun-tasks)

module_enabled() {
  [ -z "$MODULE_FILTER" ] && return 0
  local m wanted
  for wanted in $(echo "$MODULE_FILTER" | tr ',' ' '); do
    [ "$wanted" = "$1" ] && return 0
  done
  return 1
}

matrix_field() {
  # $1 = 行数据, $2 = 字段序号 (1-based)
  echo "$1" | awk -F'|' -v n="$2" '{print $n}'
}

# ---------------------------------------------------------------------------
# L1: 静态门禁 + common 单测
# ---------------------------------------------------------------------------
run_l1() {
  local rc=0
  local log="$LOGDIR/l1-preflight.log"
  [ "$DRY_RUN" -eq 1 ] && log=""
  run_step "L1 preflight (静态门禁 + common 单测)" "$log" \
    bash scripts/preflight.sh --with-gradle || rc=1
  return "$rc"
}

# ---------------------------------------------------------------------------
# L2: 九平台编译 / 冒烟 / distSafety / 组装 / 产物门禁
# ---------------------------------------------------------------------------
run_l2() {
  local row module vkey java assemble dist_safety tasks rc=0
  for row in "${PLATFORMS[@]}"; do
    module="$(matrix_field "$row" 1)"
    module_enabled "$module" || continue
    vkey="$(matrix_field "$row" 2)"
    java="$(matrix_field "$row" 3)"
    assemble="$(matrix_field "$row" $([ "$RELEASE_MODE" -eq 1 ] && echo 5 || echo 4))"
    dist_safety="$(matrix_field "$row" 6)"

    tasks=":${module}:compileJava :${module}:test"
    [ "$dist_safety" = "yes" ] && tasks="$tasks :${module}:checkDistSafety"
    tasks="$tasks :${module}:${assemble}"

    local log="$LOGDIR/l2-${module}.log"
    [ "$DRY_RUN" -eq 1 ] && log=""
    run_step "L2 $module ($vkey / Java $java / $assemble)" "$log" \
      ./gradlew $tasks -Pactive_versions="$vkey" "${GRADLE_FLAGS[@]}" || { rc=1; [ "$CONTINUE_ON_FAIL" -eq 1 ] || return 1; continue; }

    local jarlog="$LOGDIR/l2-jar-${module}.log"
    [ "$DRY_RUN" -eq 1 ] && jarlog=""
    run_step "L2 jar-contents $module" "$jarlog" \
      python3 -I scripts/check-jar-contents.py --module "$module" --strict --require-all || { rc=1; [ "$CONTINUE_ON_FAIL" -eq 1 ] || return 1; }
  done

  local hotlog="$LOGDIR/l2-hot-classes.log"
  [ "$DRY_RUN" -eq 1 ] && hotlog=""
  run_step "L2 hot-class bytecode gate" "$hotlog" \
    python3 -I scripts/check-hot-class-refs.py --bytecode-only || rc=1
  return "$rc"
}

# ---------------------------------------------------------------------------
# L3: 六平台 GameTest
# ---------------------------------------------------------------------------
run_l3() {
  local row module vkey gt rc=0
  for row in "${PLATFORMS[@]}"; do
    module="$(matrix_field "$row" 1)"
    module_enabled "$module" || continue
    vkey="$(matrix_field "$row" 2)"
    gt="$(matrix_field "$row" 7)"
    case "$gt" in
      no)
        record "SKIP" "L3 $module" "上游无 GameTest 注册路径（见 docs/TESTING-PIPELINE.md §L3）"
        continue
        ;;
      blocked)
        record "SKIP" "L3 $module" "上游 dev 服务器 LanguageMixin 崩溃（已知限制）"
        continue
        ;;
    esac
    local log="$LOGDIR/l3-${module}.log"
    [ "$DRY_RUN" -eq 1 ] && log=""
    run_step "L3 GameTest $module ($vkey)" "$log" \
      ./gradlew :"${module}":gameTestServer -Pactive_versions="$vkey" "${GRADLE_FLAGS[@]}" || { rc=1; [ "$CONTINUE_ON_FAIL" -eq 1 ] || return 1; }
  done
  return "$rc"
}

echo "CS2-Box 本机测试流程 | layers=$LAYERS | module=${MODULE_FILTER:-all} | release=$RELEASE_MODE | rerun=$RERUN"

for layer in $LAYERS; do
  case "$layer" in
    l1) run_l1 || { [ "$CONTINUE_ON_FAIL" -eq 1 ] || finish; } ;;
    l2) run_l2 || { [ "$CONTINUE_ON_FAIL" -eq 1 ] || finish; } ;;
    l3) run_l3 || { [ "$CONTINUE_ON_FAIL" -eq 1 ] || finish; } ;;
  esac
done

finish
