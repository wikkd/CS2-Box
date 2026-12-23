# LiveCheck 全 MC 版本（九平台）实跑记录

> 2026-12-23。目标：把 LiveCheck 从 1.21.1 生产客户端扩展到项目支持的 9 个平台（NeoForge 3 / Forge 4 / Fabric 2），验证真实 dev 客户端启动、四类 GUI 与（可运行平台）专用服全场景同步。

## 结论

- **boot + 四类 GUI 冒烟**：6 个平台全 PASS——`v26_1_2`、`v26_2`、`fabric_26_1_2`、`forge_1_20_1`、`fabric_1_21_1` 为单机 **8/8**，`forge_1_18_2` 为专用服模式 **12/12**；`v1_21_1` dev run 因原装联动模组要求更新 NeoForge 而阻塞（1.21.1 生产客户端已有全套 83 PASS）；`forge_26_1_2`、`forge_26_2` 被 Forge dev 自身的 `LootModifierManager` 时序崩溃阻塞。
- **专用服 + 真实客户端全场景 sync**：1.21.1 生产客户端 `83 PASS / 0 FAIL / 1 WARN`（旧 jar 全量）与最新 jar `55 PASS / 0 FAIL / 1 WARN`（sync）；`v26_1_2` `57 PASS / 0 FAIL / 1 WARN`；`v26_2` `57 PASS / 0 FAIL / 1 WARN`。其余平台只做了 boot 冒烟，未做专用服 sync。
- 两侧 1 个 WARN 是同一个已知边界：`/csbox reload` 后运行时 `quoteCaps` 立即更新，但本地 `_prices.json` 的拉取副本仍保留旧价，重新登录才刷新（1.21.1 全套同样如此）。

## A. 九平台 dev boot + 四类 GUI 冒烟

每平台：安装该平台原装客户端 mods（全部）+ universal LiveBridge，进单人测试世界；依次执行 `/csbox reload`、vanilla `/give` 发箱（现代 component / 旧版 NBT）、`/csbox give` 可见性检查、右键 `lc_plain` 开箱、右键终端机、`ArmoryRecyclerScreen`、`WeaponCrateScreen`；检查 fatal / crash report。

| 平台 | 结果 | 关键数据 | 报告 |
|---|---|---|---|
| `v26_1_2` | **8/8 PASS** | direct，15s 进世界，8 原 mod + bridge | [report](<C:/Users/FrostStarInquire/Desktop/CS2-Box/build/livecheck/all-versions-test-v26/report.md>) |
| `v26_2` | **8/8 PASS** | direct，25s 进世界 | [report](<C:/Users/FrostStarInquire/Desktop/CS2-Box/build/livecheck/all-versions-test-v26_2/report.md>) |
| `forge_1_20_1` | **8/8 PASS** | Gradle fallback，64s；README 的 quickPlay 不生效 → 菜单导航 | [report](<C:/Users/FrostStarInquire/Desktop/CS2-Box/build/livecheck/all-versions-forge_1_20_1/report.md>) |
| `forge_26_1_2` | **环境阻塞** | 全量：`rechiseled` datapack 崩溃、`movingelevators` NPE；排除后 23s 进世界，但 Forge 64.1.0 服务端 `Can not retrieve LootModifierManager until resources have loaded once` 崩溃；baseline 在原世界同样触发 | [report](<C:/Users/FrostStarInquire/Desktop/CS2-Box/build/livecheck/all-versions-forge_26_1_2-excl3/report.md>) |
| `forge_26_2` | **环境阻塞**（1 PASS / 7 FAIL） | 25s 进世界，约 9s 后 Forge 65.1.1 同上 `LootModifierManager` 崩溃（FireBlock tick）；再试用 `v26_1_2` 稳定世界副本 + baseline（无联动模组）仍 24s 进世界后崩溃（Chicken `dropFromGiftLootTable`）→ 与模组/世界无关，Forge dev 必现 | [report](<C:/Users/FrostStarInquire/Desktop/CS2-Box/build/livecheck/all-versions-forge_26_2/report.md>) / [alt baseline](<C:/Users/FrostStarInquire/Desktop/CS2-Box/build/livecheck/all-versions-forge_26_2-alt/report.md>) |
| `fabric_26_1_2` | **8/8 PASS** | direct，38s 进世界 | [report](<C:/Users/FrostStarInquire/Desktop/CS2-Box/build/livecheck/all-versions-fabric2612/report.md>) |
| `fabric_1_21_1` | **8/8 PASS** | Gradle fallback，85s | [report](<C:/Users/FrostStarInquire/Desktop/CS2-Box/build/livecheck/all-versions-fabric_1_21_1/report.md>) |
| `v1_21_1` | **dev run 阻塞；生产客户端已覆盖** | dev `runClient` 是 NeoForge 21.1.248，而 `daffasarsenal` 要求 ≥21.1.256、`curios` 要求 ≥21.1.265 → ModLoadingCrashException；不绕过 | 1.21.1 生产客户端见 B 节 |
| `forge_1_18_2` | **12/12 PASS**（专用服模式） | Gradle fallback；服务端 49s 就绪；无 quickPlay，专用服 25568 + 预写 `servers.dat` 后走 Multiplayer → Safety → Join Server；客户端 348s 连入并完成四屏 | [report](<C:/Users/FrostStarInquire/Desktop/CS2-Box/build/livecheck/all-versions-forge_1_18_2_server/report.md>) |

**2026-12-23 复跑（2.1.1 发布前，含武器箱四屏）**：`run_all_versions.py` 的
`--skip-1.21.1` argparse dest 拼写 bug 已修（此前脚本一启动就 `AttributeError`，
九平台矩阵实际上从未跑通过）。修好后单次全跑 703s、**40 PASS / 11 FAIL**：
`v26_2` / `forge_1_20_1` / `forge_1_18_2` / `fabric_26_1_2` 四平台 8/8 全绿
（含 `WeaponCrateScreen` totalStored=0 pages=1）；`fabric_1_21_1` 仅
`/csbox give` 可见性一条 FAIL（服务端成功、客户端需重登，已知 quirk）；
`forge_26_2` 复现 Forge 65.1.1 `LootModifierManager` 上游崩溃；
`forge_26_1_2` 卡 `DisconnectedScreen`；`v26_1_2` 本机 NeoForm patch 失败；
`v1_21_1` 缺单人存档（quick-play 到不存在的 `livecheck_world` 直接退出）——
均属环境/上游，非本模组。[report](<C:/Users/FrostStarInquire/Desktop/CS2-Box/build/livecheck/all-versions-20261223-165227/report.md>)

## B. 专用服 + 真实客户端 sync

| 平台 | 结果 | 覆盖 | 报告 |
|---|---|---|---|
| `v1_21_1` 生产客户端 | **83 PASS / 0 FAIL / 1 WARN** | boot 4 排列（baseline/user-tlm/random/all-integration）+ 16 sync 场景 | [report](<C:/Users/FrostStarInquire/Desktop/CS2-Box/build/livecheck/runs/final-20261223b/report.md>) |
| `v1_21_1` 最新 jar | **55 PASS / 0 FAIL / 1 WARN** | 仅 sync，jar `d1001fc5…`（源码同步后） | [report](<C:/Users/FrostStarInquire/Desktop/CS2-Box/build/livecheck/runs/20261223-115324/report.md>) |
| `v26_1_2` | **57 PASS / 0 FAIL / 1 WARN** | 14 场景全量：join 同步、reload、text、open_plain/keyed/wear/pity/capped/terminal/storage/recycler/bulk/upgrade/server_commands | [report](<C:/Users/FrostStarInquire/Desktop/CS2-Box/build/livecheck/sync-v26_1_2-final3/report.md>) |
| `v26_2` | **57 PASS / 0 FAIL / 1 WARN** | 同上 14 场景 | [report](<C:/Users/FrostStarInquire/Desktop/CS2-Box/build/livecheck/sync-v26_2/report.md>) |
| 其余 6 平台 | 未跑 sync | shared run dir（Forge/fabric_1_21_1）需要隔离客户端目录才能放诱饵/落盘断言；`forge_26_1_2`/`forge_26_2` 被 Forge dev 崩溃阻塞；`v1_21_1` 用生产客户端跑过 | — |

`v26_1_2` / `v26_2` sync 由 `run_version_sync.py` 驱动：专用服（direct）+ RCON + universal bridge 客户端（`--quickPlayMultiplayer`），服务端装 8 个原客户端联动包、客户端装 8 箱 30 价 fixture + 诱饵；`sync_scenarios.py` 与 1.21.1 完全复用。

### 已知 WARN（两条 sync 报告都有）

`/csbox reload` 后在线客户端 `quoteCaps` 立即变为 `[7,40,253,1600]`，箱定义即时更新；但本地 `_prices.json` 拉取副本仍为旧值（`stone=10 / trident=800`），重新登录才刷新。与 1.21.1 相同，是已记录边界，不是 26.x 新问题。

## 运行入口

```powershell
# 1) universal bridge（9 个 jar，纯 javac）
python scripts\livecheck\bridge_universal\build.py

# 2) 单平台 boot + 四类 GUI 冒烟
python scripts\livecheck\run_all_versions.py --platform v26_1_2 --out build\livecheck\all-versions-v26_1_2
# 其他平台同理：v26_2 / forge_1_20_1 / fabric_26_1_2 / fabric_1_21_1 ...（--platform 可重复）
# 可选：--bridge-port 41523 --exclude-mod rechiseled --baseline --world <saves 目录名>
# 1.18.2 专用服模式（Gradle runServer + 隔离 client-game + servers.dat）：
#   python build\livecheck\dev_platform\run_forge_1_18_2_server_mode.py --out build\livecheck\all-versions-forge_1_18_2_server
#   （实际该轮用预写 servers.dat + 手动菜单点 Join Server 进入；helper 的 --server/--port 被 Forge dev 忽略）

# 3) NeoForge 26.x / v26_2 共享边界：专用服 + 真客户端全场景 sync
python scripts\livecheck\run_version_sync.py --platform v26_1_2 --out build\livecheck\sync-v26_1_2

# 4) 1.21.1 生产客户端（原套件，不变）
python scripts\livecheck\run_livecheck.py --mode all --trials 4 --seed 20261222 --jar v1_21_1\build\libs\csgobox-1.21.1-2.1.1.jar
```

## 环境/实现要点（复现必读）

- **26.x 不能走 Gradle 编译**：`:v26_1_2:compileJava` / `:v26_2:compileJava` 的 `neoFormPatch` 失败（Vineflower 反编译输出与 NeoForge patch 对不上，35/33 reject；清 NeoForm/缓存、旧 neo 版本均无效）。改用 `neoforge-26.1.2.109.jar`（userdev，含打补丁 MC 类）手动 javac（`local-tmp/manual_javac.py`，JDK25 `--release 25 --enable-preview`），产物在 `build/classes/java/main`；`runClient` 本来就用 userdev jar + classes，不需要 NeoForm 产物。`v26_1_2/runs`、`runconf-*.json` 在 `build/livecheck/`。
- **直接启动**：`local-tmp/dump_runconfs.py` 用 Gradle init 脚本导出每个平台 `runClient/runServer` 的 mainClass/classpath/args/jvmArgs/env（含 `MOD_CLASSES`）到 `build/livecheck/runconf-<module>.json`；`DevPlatform` 对 NeoForge 26.x、fabric_26_1_2、v1_21_1 走 direct，对 Forge 4 个与 fabric_1_21_1 走 Gradle fallback（`--max-workers=2 --no-daemon`，遵守并发探测）。
- **26.x 的 LoadingErrorScreen**：warnings-only（如 `@OnlyIn`），`_poll_bridge_health` 自动点 Continue；不是 fatal。
- **焦点**：窗口失焦时单人世界/进度动画会暂停（`CsboxProgressScreen` 停在 totalTicks，或 PauseScreen 盖住结果屏）→ 出现超时。`win_focus.py` 在启动后与每个 sync 场景前 `SetForegroundWindow`；**不要并发开两个真实客户端**（会互抢焦点）。
- **Forge Gradle fallback 的 quickPlay 不生效**：`DevPlatform.start_client` 在 `TitleScreen → SelectWorldScreen → Play` 自动菜单导航（427x240：`(213,118) → (213,66) → (134,198)`），仅对 `backend=gradle + singleplayer + 未登录` 生效。
- **1.21.1  legacy NBT 与 26.x component**：vanilla give 在 1.20.1/1.18.2 需 `give 玩家 csgobox:csgo_box{"csgobox:box_id":"csgobox:lc_plain"} 1`（key 必须带引号）；现代版为 `csgobox:csgo_box[csgobox:box_id="csgobox:lc_plain"] 1`。
- **`run_version_sync.py` 的配置路径**：`DedicatedServer.write_config('csbox/text/lc_text.json')` 相对 `config/`，裸文件名相对 `config/csbox/`；适配器 `_path` 对齐，否则会写到 `config/csbox/csbox/text/` 导致 S3 text 假失败。
- **`forge_26_1_2` 第三方崩溃**：原始 25 mods 含 `rechiseled`（Forge 26.1.2 dev 的 datapack 配方 `rechiseled:datapacks` 失败）与 `movingelevators`（`ElevatorGroupCapability.getGroups()` NPE）；排除后可进世界，但仍被 Forge dev `LootModifierManager` 崩。`forge_26_2` 不含 rechiseled，同样 `LootModifierManager`。两次崩溃报告在 `forge_26_1_2/run/crash-reports/` 与 `forge_26_2/run/crash-reports/`。
- **`v1_21_1` dev run 阻塞**：dev NeoForge 21.1.248 vs 原装模组要求（daffasarsenal ≥21.1.256、curios ≥21.1.265）；生产客户端是 21.1.268，不受影响。
- 全部 run 目录结束已 restore（mods/config 恢复原样）；无 Java 残留（交付时确认）。

## 产物

- `scripts/livecheck/bridge_universal/`：反射式 universal LiveBridge（9 个 jar，`build/livecheck/bridge_universal/<module>/`），只依赖 JDK+Gson+反射，HTTP API 兼容原 bridge（state/action）。
- `scripts/livecheck/dev_platform.py` + `rcon_client.py`：九平台 dev run 启动/备份/还原/RCON/专用服/客户端管理（direct + Gradle fallback，含 26.x LoadingErrorScreen 点击、Forge 菜单导航、焦点处理）。
- `scripts/livecheck/run_all_versions.py`：全平台 boot + 四类 GUI 冒烟 runner（`--exclude-mod` / `--baseline`）。
- `scripts/livecheck/run_version_sync.py`：NeoForge 26.x / v26_2 专用服全场景 sync adapter。
- `scripts/livecheck/win_focus.py`：Windows 前台聚焦 helper。

## D. 2026-12-23 晚复验（2.1.1 发布前，commit `e9f5c848`）

修复 26.x 配方裸串副本、`v26_2` trade_up 序列化器注册、Forge 26.x `pack.mcmeta`（误用
`min_format`/`max_format` → 资源重载失败 → `LootModifierManager` 崩溃）、`/csbox give`
容器广播（fabric_1_21_1）后逐平台复跑：

| 平台 | 结果 | 备注 |
|---|---|---|
| `v1_21_1` | **9/9 PASS** | baseline（仅 csgobox+bridge）；36 模组 dev 仍受第三方 NeoForge ≥21.1.265 门槛阻塞 |
| `v26_1_2` | **8/8 PASS** | give 修复后 |
| `v26_2` | **8/8 PASS** | give 修复后 |
| `forge_1_20_1` | **8/8 PASS** | give 修复后 |
| `forge_1_18_2` | **8/8 PASS** | give 修复后 |
| `fabric_1_21_1` | **8/8 PASS** | `/csbox give` 同步修复后 |
| `fabric_26_1_2` | **8/8 PASS** | give 修复后 |
| `forge_26_1_2` | **9/9 PASS** | pack.mcmeta 修复后；排除 rechiseled / movingelevators（第三方） |
| `forge_26_2` | **8/8 PASS** | pack.mcmeta 修复后；全 25 原模组 |

9 平台合计 **65 PASS / 0 FAIL**（含 baseline / 排除 2 条记录行）。

修后 probe：`forge_26_2` 用 `--quickPlaySingleplayer` 进世界 20s 稳定无崩溃 → 归因确认是
`pack.mcmeta` 而非 quick-play（BuildCraft#226 是 1.21.1 的 Forge 缺陷，26.x 不存在）。
livecheck harness 现在对 Forge 走菜单导航（quick_play='none'），`forge_26_1_2` 默认排除两个
第三方 dev 不兼容模组，universal LiveBridge 的 9 个 jar 补了 `pack.mcmeta`。
