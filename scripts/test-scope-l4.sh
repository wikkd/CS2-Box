#!/usr/bin/env bash
# test-scope-l4.sh — 存档/服务器生效范围 + 进服落盘 的 L4 运行时自动化（v2.1.1 scope 批次）。
#
# 真实 dev 专用服 + dev 客户端实弹（forge_1_20_1 基准平台，Windows / Git Bash / macOS）：
# 服务器走 RCON 断言，客户端走 --quickPlay 自动进服/进存档，按重试策略规避
# dev 直连偶发握手冻结（服务器发出全部 FML 协商包但客户端 netty 不读取、
# 30 秒登录超时——与功能代码无关，同参数重试即通）。
#
# 阶段:
#   P0 preflight    — dev run 目录 / eula / server.properties(RCON) / 端口 / 残留检查
#   P1 compile      — :forge_1_20_1:compileJava（真实编译）+ checkDistSafety
#   P2 stage        — 暂存 mods 与 config/csbox，装夹具，patch server.properties
#   P3 server       — runServer 后台 → Done → RCON 断言（scope / info / error / validate）
#   P4 join#1       — 客户端首进服：日志计数 + 落盘箱 / 本地箱 / 价格追加 / 台账断言
#   P5 join#2       — 重复进服零写入
#   P6 refresh      — 服务器改夹具 + /csbox reload → 客户端重进刷新断言
#   P7 singleplayer — 停服 → 拷存档 → quickPlaySingleplayer 惰性断言（拉取箱被过滤移除）
#   P8 restore      — 还原 mods / csbox / server.properties，删测试目录（trap 保护）
#
# 用法:
#   scripts/test-scope-l4.sh                # 全量
#   scripts/test-scope-l4.sh --keep         # 结束后保留测试现场（调试用，不还原）
#   scripts/test-scope-l4.sh --skip-compile # 跳过 P1（刚编译过）
#   BOOT_TIMEOUT=240 JOIN_ATTEMPTS=3 scripts/test-scope-l4.sh   # 超时/重试覆盖
#
# 退出码: 0 = 全部通过  1 = 有断言失败  2 = 前置失败（环境/工具错误）
#
# Gradle 纪律（AGENTS.md）：串行、每次调用 --max-workers=2、单 MC 版本、不动内存参数。

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

MODULE="forge_1_20_1"
ACTIVE="forge-1.20.1"
SERVER_ID="scope-test-a"
WORLD_NAME="scope-world"
SP_WORLD="L4World"
RUN_DIR="$MODULE/run"
CL_DIR="$MODULE/run-l4-client"
FIX="scripts/l4/fixtures"
LOGDIR="$MODULE/build/l4/$(date +%H%M%S)"
RCON_PORT=25576
SERVER_PORT=25565
BOOT_TIMEOUT="${BOOT_TIMEOUT:-240}"
JOIN_ATTEMPTS="${JOIN_ATTEMPTS:-5}"
JOIN_TIMEOUT="${JOIN_TIMEOUT:-300}"
KEEP=0
SKIP_COMPILE=0
GRADLE=(./gradlew --console=plain -Pactive_versions="$ACTIVE" --max-workers=2)
PYTHON="${PYTHON:-python3}"
command -v "$PYTHON" >/dev/null 2>&1 || PYTHON="python"

# 跨平台小工具（Windows Git Bash / macOS）
sed_inplace() {
  if [ "$(uname -s)" = "Darwin" ]; then sed -i '' "$@"; else sed -i "$@"; fi
}
port_listening() {
  local port="$1"
  if command -v lsof >/dev/null 2>&1; then
    lsof -nP -iTCP:"$port" -sTCP:LISTEN >/dev/null 2>&1
  else
    netstat -ano 2>/dev/null | grep -qE ":$port .*LISTENING"
  fi
}
mc_java_pids() {
  local include_nogui="${1:-0}"
  if [ "$(uname -s)" = "Darwin" ] || [ "$(uname -s)" = "Linux" ]; then
    ps -Ao pid=,command= | awk -v inc="$include_nogui" '
      /java/ && /fml\.mcpVersion/ && (inc == 1 || !/--nogui/) {print $1}'
  else
    powershell -NoProfile -Command \
      "(Get-CimInstance Win32_Process -Filter \"name='java.exe'\" | Where-Object { \$_.CommandLine -match 'fml.mcpVersion' -and ($([int]$include_nogui) -eq 1 -or \$_.CommandLine -notmatch '--nogui') } | ForEach-Object { \$_.ProcessId })"
  fi
}

# Move a directory aside instead of bulk-deleting it (safe-delete guard on macOS,
# plus keeps the last test artifacts for post-mortem).
move_aside() {
  local target="$1"
  [ -e "$target" ] || return 0
  local trash="$MODULE/build/l4-backups/$(date +%Y%m%d-%H%M%S)"
  mkdir -p "$trash"
  mv "$target" "$trash/$(basename "$target")-$$"
}

for arg in "$@"; do
  case "$arg" in
    --keep)         KEEP=1 ;;
    --skip-compile) SKIP_COMPILE=1 ;;
    -h|--help)
      sed -n '2,34p' "${BASH_SOURCE[0]}"
      exit 0
      ;;
    *)
      echo "ERROR: unknown option: $arg" >&2
      exit 2
      ;;
  esac
done

PASS=0
FAIL=0
STAGED=0
SERVER_UP=0
CLIENT_PID=""

ok()  { PASS=$((PASS+1)); echo "PASS  $1"; }
bad() { FAIL=$((FAIL+1)); echo "FAIL  $1"; }

check_contains()    { local n="$1" hay="$2" needle="$3"; [[ "$hay" == *"$needle"* ]] && ok "$n" || bad "$n (missing: $needle)"; }
check_not_contains() { local n="$1" hay="$2" needle="$3"; [[ "$hay" != *"$needle"* ]] && ok "$n" || bad "$n (unexpected: $needle)"; }

rcon() { "$PYTHON" -I scripts/l4/rcon.py 127.0.0.1 "$RCON_PORT" csboxdev "$1" 2>&1; }

log() { echo "[L4] $*"; }

client_log() { echo "$CL_DIR/logs/latest.log"; }

kill_client() {
  local pids
  pids="$(mc_java_pids 0 | tr '\n' ' ')"
  for p in $pids; do kill -9 "$p" 2>/dev/null || true; done
  sleep 6
}

server_drops() {
  local c
  c=$(grep -ac "lost connection" "$RUN_DIR/logs/latest.log" 2>/dev/null)
  echo "${c:-0}"
}

restore_env() {
  # Idempotent; runs on exit unless --keep. Only touches script-owned names;
  # reverts nothing when the failure happened before staging (P2).
  [ "$STAGED" -eq 1 ] || return 0
  log "restore: begin"
  rcon stop >/dev/null 2>&1
  kill_client
  # wait for every MC JVM (client + server) to exit so rm -rf cannot race
  local t=0 alive
  while [ "$t" -lt 60 ]; do
    alive="$(mc_java_pids 1 | wc -l | tr -d '[:space:]')"
    [ "$alive" = "0" ] && break
    sleep 5; t=$((t+5))
  done
  local p="$RUN_DIR/server.properties"
  [ -f "$p" ] && sed_inplace "s/^online-mode=.*/online-mode=true/; s/^level-name=.*/level-name=world/" "$p"
  [ -d "$RUN_DIR/config/csbox.l4-orig" ] && { move_aside "$RUN_DIR/config/csbox"; mv "$RUN_DIR/config/csbox.l4-orig" "$RUN_DIR/config/csbox"; }
  [ -d "$RUN_DIR/mods.l4-orig" ] && { move_aside "$RUN_DIR/mods"; mv "$RUN_DIR/mods.l4-orig" "$RUN_DIR/mods"; }
  move_aside "$CL_DIR"
  move_aside "$RUN_DIR/$WORLD_NAME"
  log "restore: done (mods/csbox/server.properties back, test dirs removed)"
}
trap restore_env EXIT

# ---------------------------------------------------------------- P0
log "P0 preflight"
case "$(uname -s)" in CYGWIN*|MINGW*|Darwin|Linux) ;; *) echo "ERROR: unsupported OS for process control: $(uname -s)" >&2; exit 2 ;; esac
[ -d "$RUN_DIR" ] || { echo "ERROR: dev run dir $RUN_DIR 不存在（先跑过 runClient/runServer 生成 dev 环境）" >&2; exit 2; }
grep -q "eula=true" "$RUN_DIR/eula.txt" 2>/dev/null || { echo "ERROR: $RUN_DIR/eula.txt 未接受 eula" >&2; exit 2; }
PROP="$RUN_DIR/server.properties"
[ -f "$PROP" ] || { echo "ERROR: $PROP 不存在（先手动跑一次 runServer 让其生成，或补 rcon 配置）" >&2; exit 2; }
grep -q "^enable-rcon=true" "$PROP" || { echo "ERROR: $PROP 未开启 enable-rcon=true（L4 需要 RCON 断言）" >&2; exit 2; }
grep -q "^rcon.password=" "$PROP" || { echo "ERROR: $PROP 缺 rcon.password" >&2; exit 2; }
grep -q "^rcon.port=" "$PROP" || { echo "ERROR: $PROP 缺 rcon.port" >&2; exit 2; }
if port_listening "$SERVER_PORT" || port_listening "$RCON_PORT"; then
  echo "ERROR: 端口 $SERVER_PORT / $RCON_PORT 已被占用（上次服务器未退干净？）" >&2
  exit 2
fi
for stale in "$RUN_DIR/mods.l4-orig" "$RUN_DIR/config/csbox.l4-orig"; do
  if [ -d "$stale" ]; then
    echo "ERROR: 发现上次中断的暂存 $stale —— 先手工还原（把其中内容移回 mods / config/csbox）再跑本脚本" >&2
    exit 2
  fi
done
if [ -n "$(find ~/.gradle/daemon -name 'daemon-*.out.log' -mmin -2 2>/dev/null | head -1)" ]; then
  echo "WARN  最近 2 分钟有 Gradle daemon 日志活动（IDEA 空闲 daemon 也会命中）；若另一会话正在编译请先等待"
fi
mkdir -p "$LOGDIR"
ok "P0 preflight"

# ---------------------------------------------------------------- P1
if [ "$SKIP_COMPILE" -eq 0 ]; then
  log "P1 compile"
  if "${GRADLE[@]}" "$MODULE:compileJava" "$MODULE:checkDistSafety" > "$LOGDIR/compile.log" 2>&1; then
    ok "P1 compileJava + checkDistSafety"
  else
    tail -20 "$LOGDIR/compile.log"
    echo "ERROR: P1 编译失败，日志 $LOGDIR/compile.log" >&2
    exit 2
  fi
fi

# ---------------------------------------------------------------- P2
log "P2 stage（暂存 mods 与 csbox 配置，装夹具）"
mv "$RUN_DIR/mods" "$RUN_DIR/mods.l4-orig"
mkdir -p "$RUN_DIR/mods"
mv "$RUN_DIR/config/csbox" "$RUN_DIR/config/csbox.l4-orig"
mkdir -p "$RUN_DIR/config/csbox" "$CL_DIR/config/csbox"
cp "$FIX"/server/*.json "$RUN_DIR/config/csbox/"
cp "$FIX"/client/*.json "$CL_DIR/config/csbox/"
sed_inplace "s/^online-mode=.*/online-mode=false/; s/^level-name=.*/level-name=$WORLD_NAME/" "$PROP"
STAGED=1
ok "P2 stage"

# ---------------------------------------------------------------- P3
log "P3 server boot"
rm -f "$RUN_DIR/logs/latest.log"   # stale "Done (" from an earlier session would win the poll
"${GRADLE[@]}" "$MODULE:runServer" > "$LOGDIR/server.log" 2>&1 &
SERVER_GRADLE=$!
t=0
while [ "$t" -lt "$BOOT_TIMEOUT" ]; do
  if grep -q "Done (" "$RUN_DIR/logs/latest.log" 2>/dev/null; then break; fi
  if grep -qE "Exception in thread .main.|FAILURE: Build failed" "$LOGDIR/server.log" 2>/dev/null; then
    tail -30 "$LOGDIR/server.log"; echo "ERROR: 服务器启动失败，日志 $LOGDIR/server.log" >&2; exit 2
  fi
  sleep 5; t=$((t+5))
done
if ! grep -q "Done (" "$RUN_DIR/logs/latest.log" 2>/dev/null; then
  echo "ERROR: 服务器 ${BOOT_TIMEOUT}s 内未完成启动" >&2; exit 2
fi
SERVER_UP=1
ok "P3 server up (${t}s)"

sleep 3
SCOPE_OUT=$(rcon "csbox scope")
INFO_OUT=$(rcon "csbox info")
ERR_OUT=$(rcon "csbox info error")
VAL_OUT=$(rcon "csbox validate")
check_contains "S1 scope 列出显式 id"            "$SCOPE_OUT" "$SERVER_ID"
check_contains "S2 scope 列出世界文件夹名"       "$SCOPE_OUT" "$WORLD_NAME"
check_contains "S3 scope canonical=显式 id"      "$SCOPE_OUT" "tagged with: $SERVER_ID"
check_contains "S4 info 含无 scope 箱"           "$INFO_OUT" "csgobox:plain_box"
check_contains "S5 info 含命中 scope 箱"         "$INFO_OUT" "csgobox:scoped_box"
check_not_contains "S6 info 不含外域箱"          "$INFO_OUT" "csgobox:foreign_box"
check_not_contains "S7 诊断无外域箱（预检零噪音）" "$ERR_OUT" "foreign_box"
check_contains "S8 validate 全部合法"            "$VAL_OUT" "0 file(s) failed"

# ---------------------------------------------------------------- P4/P5/P6 helpers
# client_join <address> <成功标记 grep -F 字符串> <服务器掉线基线>
# 成功=客户端日志出现标记；失败信号=服务器 lost connection 计数上升。
# 返回 0 并把客户端日志路径留在 CLIENT_LOG。
client_join() {
  local addr="$1" marker="$2" base_drops="$3"
  local attempt=1
  while [ "$attempt" -le "$JOIN_ATTEMPTS" ]; do
    rm -f "$(client_log)"
    "${GRADLE[@]}" "$MODULE:runClient" -PgameDir=run-l4-client \
        --args="--quickPlayMultiplayer $addr" > "$LOGDIR/join-$4-a$attempt.log" 2>&1 &
    local gpid=$!
    local t=0
    while [ "$t" -lt "$JOIN_TIMEOUT" ]; do
      if grep -qF "$marker" "$(client_log)" 2>/dev/null; then
        log "join#'$4' attempt $attempt: 成功（${t}s）"
        return 0
      fi
      sleep 5; t=$((t+5))
      if [ "$(server_drops)" -gt "$base_drops" ]; then break; fi
    done
    log "join#'$4' attempt $attempt: 失败（${t}s）—— 清理后重试"
    kill "$gpid" 2>/dev/null
    sleep 2
    kill_client
    base_drops=$(server_drops)
    attempt=$((attempt+1))
  done
  return 1
}

drop_baseline=$(server_drops)
if client_join "localhost:$SERVER_PORT" "stored 1 box file(s) and 1 price(s), left 1 local box file(s) and 1 local price(s) alone" "$drop_baseline" "leg1"; then
  ok "P4 join#1 日志计数（1 箱 1 价，本地 1+1 不动）"
else
  bad "P4 join#1 落盘（重试 $JOIN_ATTEMPTS 次仍失败）"
fi
CLIENT_LOG="$(client_log)"
CSBOX_DIR="$CL_DIR/config/csbox"
check_contains   "P4 拉取箱带 only 标记"        "$(cat "$CSBOX_DIR/scoped_box.json" 2>/dev/null)" '"only"'
check_contains   "P4 拉取箱标记=本服 id"        "$(cat "$CSBOX_DIR/scoped_box.json" 2>/dev/null)" "$SERVER_ID"
check_contains   "P4 本地同名箱未被覆盖"        "$(cat "$CSBOX_DIR/plain_box.json" 2>/dev/null)" "Client Own Box"
check_contains   "P4 价格追加保留本地原值"      "$(cat "$CSBOX_DIR/_prices.json" 2>/dev/null)" '"minecraft:diamond": 999'
check_contains   "P4 拉取价带本服标记"          "$(cat "$CSBOX_DIR/_prices.json" 2>/dev/null)" "$SERVER_ID"
check_contains   "P4 台账含拉取箱"              "$(cat "$CSBOX_DIR/_pulled.json" 2>/dev/null)" "scoped_box.json"
check_contains   "P4 台账含拉取价键"            "$(cat "$CSBOX_DIR/_pulled.json" 2>/dev/null)" "minecraft:emerald"
check_contains   "P4 台账键=本服 id"            "$(cat "$CSBOX_DIR/_pulled.json" 2>/dev/null)" "$SERVER_ID"
check_contains   "P4 服务器侧 offered 日志"     "$(cat "$RUN_DIR/logs/latest.log" 2>/dev/null)" "offered 3 config file(s)"

kill_client

# ---------------------------------------------------------------- P5
drop_baseline=$(server_drops)
if client_join "localhost:$SERVER_PORT" "stored 0 box file(s) and 0 price(s), left 1 local box file(s) and 1 local price(s) alone" "$drop_baseline" "leg2"; then
  ok "P5 join#2 重复进服零写入"
else
  bad "P5 join#2 零写入"
fi
kill_client

# ---------------------------------------------------------------- P6
log "P6 refresh：服务器改夹具 + /csbox reload"
sed_inplace 's/"name": "Scoped Box"/"name": "Scoped Box v2"/' "$RUN_DIR/config/csbox/scoped_box.json"
rcon "csbox reload" >/dev/null
sleep 2
drop_baseline=$(server_drops)
if client_join "localhost:$SERVER_PORT" "stored 1 box file(s) and 0 price(s)" "$drop_baseline" "leg3"; then
  ok "P6 join#3 刷新日志计数（1 箱 0 价格）"
else
  bad "P6 join#3 刷新"
fi
check_contains "P6 落盘箱内容已刷新" "$(cat "$CSBOX_DIR/scoped_box.json" 2>/dev/null)" "Scoped Box v2"
kill_client

# ---------------------------------------------------------------- P7
log "P7 singleplayer 惰性"
rcon stop >/dev/null
SERVER_UP=0
t=0
while port_listening "$SERVER_PORT"; do
  [ "$t" -ge 60 ] && break
  sleep 3; t=$((t+3))
done
sleep 8   # let the server's gradle wrapper flush and release the world dir
mkdir -p "$CL_DIR/saves"
cp -r "$RUN_DIR/$WORLD_NAME" "$CL_DIR/saves/$SP_WORLD"
sp_attempt=1
sp_ok=0
while [ "$sp_attempt" -le 2 ]; do
  rm -f "$(client_log)"
  "${GRADLE[@]}" "$MODULE:runClient" -PgameDir=run-l4-client \
      --args="--quickPlaySingleplayer $SP_WORLD" > "$LOGDIR/sp-a$sp_attempt.log" 2>&1 &
  gpid=$!
  t=0
  while [ "$t" -lt "$JOIN_TIMEOUT" ]; do
    if grep -qE "do not apply to this save/server" "$(client_log)" 2>/dev/null; then sp_ok=1; break; fi
    if grep -qE "Failed to load world|Crash report" "$(client_log)" 2>/dev/null; then break; fi
    sleep 5; t=$((t+5))
  done
  [ "$sp_ok" -eq 1 ] && break
  kill "$gpid" 2>/dev/null; sleep 2; kill_client
  sp_attempt=$((sp_attempt+1))
done
if [ "$sp_ok" -eq 1 ]; then
  ok "P7 单人存档：拉取箱被 scope 过滤移除"
else
  bad "P7 单人存档惰性"
fi
CLIENT_LOG="$(client_log)"
check_contains "P7 单人标识键=存档文件夹名"  "$(cat "$CLIENT_LOG" 2>/dev/null)" "$SP_WORLD"
check_not_contains "P7 单人无 csbox-sync（不发落盘包）" "$(cat "$CLIENT_LOG" 2>/dev/null)" "csbox-sync"

# ---------------------------------------------------------------- summary
echo
echo "================================ L4-SUMMARY ================================"
echo "  PASS $PASS / FAIL $FAIL   （日志: ${LOGDIR}）"
if [ "$FAIL" -eq 0 ]; then
  echo "  scope + config-sync L4: ALL GREEN"
fi
echo "==========================================================================="
[[ "$FAIL" -eq 0 ]] && exit 0 || exit 1
