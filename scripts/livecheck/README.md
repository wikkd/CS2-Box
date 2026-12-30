# CS2-Box LiveCheck — 真实客户端 + 专用服务端运行时测试

围绕真实 NeoForge 1.21.1 生产式客户端 `D:\minceraft` 的自动化测试（Windows 维护机入口）：

- **boot 模式**：按种子随机排列/组合「适配联动模组」，用真实客户端启动单人测试世界，实际打开四类 GUI（`CsboxScreen` / `TerminalBootScreen` / `ArmoryRecyclerScreen` / `WeaponCrateScreen`），捕获可选依赖缺失导致的类加载崩溃。
- **sync 模式**：启动独立 NeoForge 1.21.1 专用服务端，真实客户端通过 `--quickPlayMultiplayer` 连入；验证登录同步、`/csbox reload` 热更新、检视文字同步、价格/报价上限同步、配置落盘，以及开箱/批量/终端/存储/回收机等真实网络包与功能链路。

## 前置

- 真实客户端：`D:\minceraft`（HMCL 3.17.3 安装的 `1.21.1-NeoForge`，NeoForge 21.1.268，Java 21）。脚本会从最近一次 HMCL 日志提取完整启动命令并缓存到 `build/livecheck/launch_template.json`；缺失时可用同样方式先启动一次 HMCL。
- 专用服务端：`D:\minceraft\server`（`setup_server.py` 幂等安装；默认端口 25565，`online-mode=false`）。
- 依赖 jar：`build/livecheck/mods/cloth-config-15.0.166-neoforge.jar`；联动模组池来自 `v1_21_1/runs/client/mods` 以及真实客户端自带的 TLM 1.5.4。
- 首次运行会备份真实客户端的 `mods/` 与 `config/csbox/` 到 `build/livecheck/backup/`，结束时自动还原；测试世界复制到 `saves/livecheck_world`，不动原存档。

## 使用

```powershell
# 0) 仅首次：安装独立服务端（已装则跳过）
python scripts/livecheck/setup_server.py

# 1) 构建测试观察模组（纯 javac，无 Gradle；产物 build/livecheck/bridge/csbox-livebridge-0.1.0.jar）
python scripts/livecheck/bridge/build.py

# 2) 用当前构建的 csgobox jar 跑全量（boot 随机排列 + sync）
python scripts/livecheck/run_livecheck.py --mode all --trials 4 --seed 20261222 \
  --jar v1_21_1/build/libs/csgobox-1.21.1-2.1.1.jar

# 仅随机排列启动矩阵 / 仅联机同步
python scripts/livecheck/run_livecheck.py --mode boot --trials 4
python scripts/livecheck/run_livecheck.py --mode sync

# 只跑最小服务端模组集合（排查用；默认全量 16 个联动单元）
python scripts/livecheck/run_livecheck.py --mode sync --sync-minimal-mods
```

输出：`build/livecheck/runs/<run>/report.md|report.json`、`boot/<trial>/client-stdout.log`、`sync/client/`、`sync/mods-staged/`、`sync/scenario_order.json`；服务端原始日志在 `build/livecheck/server-logs/`。

## 组件

| 文件 | 作用 |
|---|---|
| `run_livecheck.py` | 总编排：boot 随机排列、sync 启服/连服、结果汇总 |
| `client_session.py` | 从 HMCL 日志提取启动命令；备份/还原真实客户端 mods 与 config；启动 `java.exe`、等待 Bridge、读日志、收尾 |
| `server_session.py` | 独立服务端启动/停止/控制台命令/配置写入/模组安装备份（由 server-dev 实现） |
| `bridge/` | 独立测试观察模组 LiveBridge：localhost HTTP API，读取真实客户端状态并执行 GUI/命令动作 |
| `integration_units.py` | 联动模组单元（含依赖打包）、mod id 映射、带随机文件名前缀的 staging |
| `sync_scenarios.py` | 联机同步与功能场景断言 |
| `livecheck_util.py` | 状态/坐标/物品栏/屏幕等待辅助 |
| `fixtures/` | `lc_*` 测试箱、价格表、检视文字、客户端独有诱饵 |
| `report.py` | Markdown/JSON 报告 |
| `bridge_universal/` | 反射式 universal LiveBridge（跨平台、无硬编码 MC 签名，覆盖 1.18.2 ~ 26.2） |
| `dev_platform.py` | 九平台 dev run 控制：JDK 定位、runconf 导出/导入、备份还原、client/server 编排 |
| `print_run.gradle` / `export_cp.gradle` | 导出 Gradle `runClient`/`runServer`（含必需 `MOD_CLASSES` 环境变量）与 runtime classpath |

## LiveBridge HTTP API（端口 41521）

- `GET /health`：不占客户端线程的存活探测。
- `GET /state`：当前屏幕类/标题/快照、GUI/帧缓冲尺寸、玩家、hotbar/inventory、`csgobox` 客户端注册表（BoxRegistry / PriceTableRegistry / TextBlocksRegistry / configFiles）、已加载 mod 列表。
- `POST /action`：`command`、`chat`、`click`、`mouse_down`、`mouse_up`、`mouse_move`、`scroll`、`key`、`close`、`screenshot`、`use_item`、`use_block`、`select_slot`、`open_bulk`、`open_screen`、`stop`。全部在客户端线程执行。
- `screenshot`：走原版 `Screenshot.grab` 抓真实帧缓冲（异步写盘），返回
  `{"dir": "<gameDir>/screenshots", "name": "csbox-<name>"}`——文件按原版规则
  **不带扩展名**，调用方按前缀轮询即可（视觉回归用，见 `window_shot.py`）。
- 仅客户端启动；服务端不加载 LiveBridge。详细字段与示例见 `scripts/livecheck/bridge/README.md`。

## 随机排列策略

- `boot`：固定包含 `baseline`（无联动模组，专门暴露可选依赖类加载问题）与 `user-tlm`（真实客户端原有 TLM 1.5.4 场景），再按 `--seed` 抽取 3–6 个联动单元和 `all-integration` 全量集（15 个单元 / 34 jar，排除与 TACZ 重复的 Daffa's Arsenal 单元并避免 WTHIT/Jade 冲突）。
- 单元顺序用种子打乱；staging 时给每个 jar 加 `NN__` 序号前缀，使 NeoForge 的模组发现顺序也随种子变化。
- `sync`：登录同步固定第一，其余 13 个场景按同一 seed 的另一随机序列执行；`scenario_order.json` 记录实际顺序。
- 所有随机选择、顺序、实际 jar 清单写入各 trial 的 `plan.json` 与报告 meta，可复现。

## 覆盖清单

**boot（每个 trial）**：加载模组集合 → 进入测试世界 → 打开 CsboxScreen → TerminalBootScreen → ArmoryRecyclerScreen → WeaponCrateScreen → 无崩溃/无 `NoClassDefFoundError`。

**sync**：
1. 登录同步：全量箱子定义、本地独有箱不入表、服务端箱名、`PacketSyncConfigFiles` 落盘 + `_pulled.json` 账本 + 本地同名/独有文件保留、价格表合并、`quoteCaps`、`PacketSyncTextBlocks`、服务端/客户端日志、联动模组全部加载。
2. `/csbox reload`：新增箱子、改名、价格变更、报价上限变更在线推送到已连接客户端（无需重登）。
3. 检视文字热更新。
4. 单开 E2E：`PacketRequestBoxItems`→`PacketSyncBoxItems`→`PacketCsgoProgress`→`PacketBoxOpenResult`→结果屏→奖励入包/箱子消耗。
5. 钥匙消耗（`csgobox:csgo_key0`）与固定档奖励。
6. `wear` 磨损扣耐久。
7. `pity.first_open` 首开保底。
8. `max_per_player` 首开成功/二次拒绝。
9. 终端：`PacketTerminalOpen`→`PacketTerminalState`→`TerminalScreen.stateReceived`/uid/round/pending。
10. 武器箱：`PacketStorageView`→`PacketStorageState`→`WeaponCrateScreen` 状态。
11. 军火回收机 GUI。
12. 批量开箱：总览 → 进度 → 结果屏，3 箱消耗与奖励发放。
13. `/csbox upgrade` 升档。
14. `/csbox help|info|validate|info error|scope` 服务端命令面。

## 注意

- `boot` 的 fatal 判定只认 `NoClassDefFoundError` / `Failed to synchronize registry data` / 崩溃报告；可选联动 mixin 的 `Error loading class ... ClassNotFoundException` 是加载器正常警告，不判失败。
- 真实客户端是生产式实例：不加 `-Dfml.onlyForgeMods` 等 dev 参数；日志走 stdout 重定向（`client-stdout.log`），不依赖 `logs/latest.log`。
- 测试结束会恢复 `D:\minceraft` 原始 mods/config；若中途强杀，重跑一次或调用 `RealClient.restore_original()`。

## 全 MC 版本（九平台 dev run）

新增 `bridge_universal/`（反射式 LiveBridge，9 个 jar）、`dev_platform.py`（九平台 dev run 控制）、
`run_all_versions.py`（boot 冒烟）、`run_version_sync.py`（NeoForge 26.x 专用服 sync）与 `win_focus.py`。
实测结果与限制见 `docs/LIVECHECK-ALL-VERSIONS.md`。示例：

```powershell
python scripts\livecheck\bridge_universal\build.py
python scripts\livecheck\run_all_versions.py --platform v26_1_2 --out build\livecheck\all-versions-v26_1_2
python scripts\livecheck\run_version_sync.py --platform v26_1_2 --out build\livecheck\sync-v26_1_2
```

**macOS / Linux 通用入口（2026-12-30 落地）**：不依赖 HMCL 与 Win32 API，导出带
`MOD_CLASSES` 的 runconf 后直连本机 dev 客户端/专用服跑 `v1_21_1` 全量 14 场景；
`MOD_CLASSES` 缺失会导致 NeoForge 扫不到 `@Mod` 类（`csbox=no` 启动超时）。
完整命令与平台注意事项见 `docs/TESTING-PIPELINE.md`「本机完整测试流程」与
`docs/LIVECHECK.md`「macOS / Linux 通用入口」。

