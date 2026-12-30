# LiveCheck：真实客户端 + 专用服务端运行时测试

> 实现位于 [scripts/livecheck/](../scripts/livecheck/README.md)。
> 与 `scripts/fullcheck/`（dev runClient + TestHelper MCP）不同，LiveCheck 直接驱动
> 真实客户端与独立专用服务端，覆盖 GameTest（L3）触及不到的客户端 GUI 与联机同步路径。
> 本体系归 **L4 运行时 E2E**（L5 专指发布渠道 soak），有两套入口：
>
> | 入口 | 平台 | 客户端 / 服务端 | 说明 |
> |---|---|---|---|
> | 生产式套件（`run_livecheck.py` + `bridge/`） | Windows 维护机 | `D:\minceraft` HMCL 生产式实例 + 独立 NeoForge 21.1.268 服务端 | 按 seed 随机排列联动模组做 boot 冒烟 + sync，不依赖 Gradle run 配置；本文主体 |
> | 通用移植套件（`run_version_sync.py` + `bridge_universal/`） | macOS / Linux / Windows | 本机 `runClient` / `runServer` 直连（runconf 需保留 `MOD_CLASSES`）+ universal LiveBridge | 14 个联机同步场景，含视觉截图与性能探针；见本文末节与 `docs/TESTING-PIPELINE.md`「本机完整测试流程」 |

## 为什么需要这一层

GameTest（L3）只在服务端权威路径内跑，dev 环境常带着 TACZ / Create 等可选模组，
掩盖了「客户端未装某联动模组时，热点渲染类验证期解析可选类 → `NoClassDefFoundError`」
这一类只在生产式真实客户端出现的问题。LiveCheck 用真实 `mods/` 目录、真实启动命令、
真实 GUI 打开路径来覆盖这块盲区；同时用独立服务端验证真实客户端收包与同步。

## 运行入口

```powershell
python scripts/livecheck/bridge/build.py
python scripts/livecheck/setup_server.py          # 首次或服务端损坏时
python scripts/livecheck/run_livecheck.py --mode all --trials 4 --seed 20261222 `
  --jar v1_21_1/build/libs/csgobox-1.21.1-2.1.1.jar
```

可单独运行 `--mode boot`（随机排列启动矩阵）或 `--mode sync`（联机同步）。
报告落在 `build/livecheck/runs/<run>/report.md|report.json`。

## 测试观察/控制桥（LiveBridge）

`scripts/livecheck/bridge/` 是独立测试模组（不进 csgobox 源码、不上服务端），
客户端启动后开 `127.0.0.1:41521` 本地 HTTP API：

- `GET /state`：当前屏幕与快照、玩家/物品栏、客户端 `BoxRegistry` / `PriceTableRegistry` /
  `TextBlocksRegistry` / `configFiles`、已加载 mod；
- `POST /action`：`command`、`click`、`mouse_down/up`、`key`、`use_item`、`use_block`、
  `select_slot`、`open_bulk`、`stop` 等，全部在客户端线程执行。

详见 [bridge/README.md](../scripts/livecheck/bridge/README.md)；
macOS / Linux 通用套件改用 [bridge_universal/README.md](../scripts/livecheck/bridge_universal/README.md)
（反射式，无硬编码 MC 签名，兼容 1.18.2 ~ 26.2）。

## 随机排列（seed 可复现）

- **boot**：固定 `baseline`（零联动模组）与 `user-tlm`（真实客户端原装 TLM 1.5.4），
  其余按 seed 随机抽 3–6 个联动单元，最后跑 `all-integration` 全量（15 个单元 / 34 jar；排除与 TACZ 重复的 Daffa 单元并避免 WTHIT/Jade 冲突）。
  单元顺序、jar 文件名前缀（`NN__`）都用同一种子打乱，覆盖模组发现顺序。
- **sync**：全量联动模组同时装到服务端与客户端；登录同步固定第一，其余 13 个场景按 seed 打乱。
- 每个 trial 的 `plan.json` 与 `scenario_order.json` 记录实际排列。

## 覆盖范围

**启动排列（boot，每 trial）**：进入单人测试世界 → 打开 `CsboxScreen` →
`TerminalBootScreen` → `ArmoryRecyclerScreen` → `WeaponCrateScreen` → 断言无崩溃、
无 `NoClassDefFoundError`、无注册表失配、实际加载 mod 集合符合预期。

**服务端 + 真实客户端（sync）**：

- 登录同步：`PacketSyncBoxDefinitions` 全量箱定义、服务端箱名、本地独有箱不入表；
  `PacketSyncConfigFiles` 落盘、`_pulled.json` 账本、本地同名/独有文件保留、
  价格表合并、`quoteCaps`、`PacketSyncTextBlocks`；
- `/csbox reload` 在线热更新（新增箱 / 改名 / 价格与报价上限变化，无需重登）；
- 单开 E2E：`PacketRequestBoxItems` → `PacketSyncBoxItems` → `PacketCsgoProgress` →
  `PacketBoxOpenResult` → 结果屏 / 奖励入包 / 箱子消耗；
- 钥匙消耗、wear 磨损、`pity.first_open`、`max_per_player`；
- 终端 `PacketTerminalOpen` → `PacketTerminalState`（stateReceived / uid / round / 报价）；
- 武器箱 `PacketStorageView` → `PacketStorageState`；**存入/取出 E2E**（真实点击：
  热键栏拾取 → 格 0 存入 2 件 → `clientTotalStored` 2 → 再点取出 → 0），并做
  短 soak：`CSBOX_SOAK_ROUNDS`（默认 3）轮存取必须每轮回零、`CSBOX_SOAK_REOPENS`
  （默认 5）次反复开关屏每次都能收到状态快照（抓菜单关闭泄漏与陈旧快照）；
- 军火回收机 GUI；批量开箱（总览 → 进度 → 结果屏）与 `/csbox upgrade`；
- **性能探针 `S13`**：服务端 tick 均值 / TPS（console `tps` 输出）、客户端 FPS
  （bridge state）、bridge 状态读取延迟中位数、武器箱开屏耗时——阈值刻意宽松
  （MSPT < 50ms、TPS ≥ 18、延迟中位数 < 250ms、开屏 < 5s），只抓数量级回归；
- **视觉截图 `S15`**：打开武器箱 / 终端屏时抓真实帧缓冲（bridge `screenshot`
  → 原版 `Screenshot.grab`），存进 run 目录 `shots/`；纯黑/白帧记 SKIP；
  `scripts/livecheck/baselines/<name>.png` 存在时做像素差分（基线由维护者
  目视认可后入库）。GDI `PrintWindow` 对该 GL 客户端只返回白帧，已由实测排除；
  macOS 上 `screencapture` 窗口兜底同样可用，且 `S15` 两张 1708×960 真实帧缓冲 PNG
  已实跑通过；
- `/csbox help|info|validate|info error|scope` 服务端命令面。

## 结果与限制

- 详见 [scripts/livecheck/README.md](../scripts/livecheck/README.md) 与最近一次 `report.md`。
- 客户端使用生产式 HMCL 实例；日志来自 stdout 重定向（`client-stdout.log`），不依赖 `latest.log`。
- 测试结束自动还原真实客户端 `mods/` 与 `config/csbox/`，并恢复服务端原模组备份。
- 若中途强杀，重跑会重新备份/恢复；原始备份在 `build/livecheck/backup/`。
- 本套件不替代 GameTest / 单测：它是 L4 真实运行时的补充门禁，建议与 `docs/TESTING-PIPELINE.md` 一起使用。

## 全 MC 版本（九平台 dev run）

同一套 LiveCheck 思路已扩展到九个平台（NeoForge 3 / Forge 4 / Fabric 2），入口是
`run_all_versions.py`（各平台 dev 客户端 boot + 四类 GUI 冒烟）与 `run_version_sync.py`
（NeoForge 26.x 专用服 + 真实客户端全场景 sync），观察模组为 `bridge_universal/`。
实测结果、各平台启动方式（direct runconf / Gradle fallback）、Forge 菜单导航与已知环境阻塞见
[LIVECHECK-ALL-VERSIONS.md](LIVECHECK-ALL-VERSIONS.md)。

```powershell
python scripts\livecheck\bridge_universal\build.py
python scripts\livecheck\run_all_versions.py --platform v26_1_2 --out build\livecheck\all-versions-v26_1_2
python scripts\livecheck\run_version_sync.py --platform v26_1_2 --out build\livecheck\sync-v26_1_2
```

**前置条件（否则客户端在登录前就退出，日志只有 `Stopping!`）**：quick-play 单人要
落到一个**已存在**的存档——默认档名 `livecheck_world`（`dev_platform.DEFAULT_LEVEL_NAME`）。
每个平台首次跑之前要么在该平台 `run/saves/livecheck_world` 造一次世界（或从
`build/livecheck/dev-backups/<platform>/` 恢复），要么显式 `--world "<已有存档名>"`。
2026-12-23 实测：多数平台只有 `New World` / `新的世界` 等手存档，直接跑九平台矩阵会
全部停在「client exited before login」——这是环境前置缺失，不是模组问题。

## macOS / Linux 通用入口（2026-12-30 落地）

不依赖 HMCL、`D:\minceraft` 与 Win32 API，直接用 Gradle 导出的本机 runconf 启动
`v1_21_1` dev 客户端/专用服，配合 universal LiveBridge 跑全量 14 个联机同步场景。
`MOD_CLASSES` 是必需项：缺失会让 NeoForge `UserdevLocator` 把 `build/resources/main`
当独立 mod 根扫描，找不到 `@Mod` 类，服务端启动报 `csbox=no`。

```bash
./gradlew :v1_21_1:printLivecheckRun -Pactive_versions=1.21.1 -PrunTarget=:v1_21_1 \
  -I scripts/livecheck/print_run.gradle --console=plain --max-workers=2 --no-build-cache \
  > build/livecheck/runconf-v1_21_1.txt
python3 scripts/livecheck/dev_platform.py --platform v1_21_1 \
  --import-runconf build/livecheck/runconf-v1_21_1.txt
python3 scripts/livecheck/bridge_universal/build.py --module v1_21_1
python3 scripts/livecheck/run_version_sync.py --platform v1_21_1 \
  --out build/livecheck/sync-mac-v1_21_1
```

macOS 注意：首次启动 `AccessibilityOnboardingScreen` 由 `dev_platform.py` 写入
`onboardAccessibility:false` 跳过；还原/夹具清理改用移动到 `build/livecheck/dev-backups/`
替代批量删除以避开 safe-delete 保护；窗口焦点走 `osascript`（`win_focus.py`）。
完整命令与实跑结果见 `docs/TESTING-PIPELINE.md`「本机完整测试流程」。

