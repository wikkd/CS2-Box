# CS2-Box 2.1.1 发布前测试报告（2026-12-23）

> 对象：`mod_version=2.1.1`（`gradle.properties`，版本四同步已核）。
> 最终代码状态：`release/2.1.1-preflight` 分支 commit `83df14b5`（含 `472035b5`），
> 含上一轮 TACZ/Curios 类加载隔离修复、武器箱存储组件收尾、终端机模型重制、
> 本轮测试流程加固与 §11 的 26.x 配方修复；尚未合入 main / 未打 tag。
> §1–§10 为 17:42 本地状态；§11 为 21:25 CI 复验（commit `83df14b5`）。
> 所有数据来自本机/CI 实跑日志，逐条列出来源，未跑的一律标「未覆盖」。

## 1. 结论

**发布判定：自动化门禁全绿（§11 CI 复验通过）；§12 第二轮修复后 9 平台 livecheck 74/0、三套 CI 绿、main 已合并并打 tag `v2.1.1`，2026-12-23 已正式发布（§13）。真实 2.1.0 存档升级、双客户端联机等仍列人工待办（见 §10/§12.5）。**

| 层 | 内容 | 结果 |
|---|---|---|
| L1 静态门禁 | `scripts/preflight.sh` 11 道 | 11/11 PASS（10s），门禁负向自测 23/23 PASS |
| L1 单元测试 | `:common:test` 强制重跑 | 571 用例 / 70 套件，0 失败 0 跳过 |
| L1 平台单测 | 8 套 `PlatformSmokeTest` + `BoxItemCodecTest` | 52 用例，0 失败 |
| L2 编译矩阵 | 九平台 `compileJava`（串行、`--max-workers=2`） | 7/9 通过；`v26_1_2`、`v26_2` 本机 NeoForm patch 环境失败 |
| L2 产物门禁 | 发布 jar 内容 / 字节码热类引用 | 7 个 jar OK；1 个 WARN（`forge_1_20_1` jar 旧于 GameTest 源码，发布前需重打） |
| L3 GameTest | `forge_1_20_1` `gameTestServer` | 15/15 PASS（含新增 gt15 包边界、gt13 旧 NBT 容错） |
| L4 LiveCheck | 1.21.1 生产客户端 + 专用服 + 真实客户端 sync | sync 70 PASS / 0 FAIL / 1 WARN；all 模式 83 PASS / 0 FAIL / 1 WARN |
| L4 多平台 | 九平台 dev boot + 四类 GUI 冒烟 | 40 PASS / 11 FAIL（全部为环境/上游，见 §5） |
| L4 26.x sync | `v26_1_2` / `v26_2` 专用服全场景 | 57 PASS / 0 FAIL / 1 WARN（各） |
| L5 渠道 soak | beta 渠道 | 未执行（发布后） |
| CI 复验（§11） | Build Matrix 9 平台 + GameTest 6 平台 + box-editor smoke | 全绿（commit `83df14b5`） |

唯一的 WARN 两侧一致，是已记录边界：`/csbox reload` 后运行时 `quoteCaps` 即时更新，
但客户端本地 `_prices.json` 拉取副本要重登才刷新。

## 2. 版本变更范围（本轮要测什么）

2.1.1 相对 2.1.0 的改动（详见 `CHANGELOG.md`）：

- 新玩法：Trade Up、钓鱼/箱子掉落来源、KubeJS 事件；
- 库存存储组件 `weapon_crate`（九平台）：1000 总量上限、同种合并、终端按箱定义归一、
  54 格分页 + 名称搜索、红石比较器、机械动力物品栏、配方四时代副本；
- 终端机物品模型重制（7 元素 / 32 面 / 256² 图集）；
- 检视界面重做、scope 存档/服务器生效范围、进服落盘；
- 稳定性：TACZ/Curios 热类类加载隔离（2.1.0 崩溃类）、热类零可选模组引用；
- 瘦身：`-Pslim`、资源重编码、终端模型压缩。

## 3. L1 — 静态门禁与单元测试

### 3.1 一键预检（`scripts/preflight.sh`）

结果：**PREFLIGHT OK: 11 gate(s) passed（10s）**

| 门禁 | 结果 | 防什么 |
|---|---|---|
| gate selftest (meta) | PASS 23/23 | 每个门禁对坏夹具必须失败，防止退化为 no-op |
| version sync | PASS（2.1.1 四同步） | `gradle.properties`/CHANGELOG/README/mods.toml 漂移 |
| AnimRenderOps drift | PASS（9 平台） | 渲染门面签名不一致 |
| platform mirror drift | PASS | 26 系镜像越界改动 |
| compat-pack ids | PASS（110 文件） | 联动包 JSON 语法/结构/id 失效 |
| hot-class opt refs | PASS（源码 1059 文件 + 106 个热类 class） | 热类带 TACZ/Curios 类型 → 未装即 `NoClassDefFoundError` |
| lang parity | PASS（346 键 × zh/en） | 缺键、重复键、占位符漂移 |
| era resources | PASS（9 配方 / 1 战利品 / 13 成就 × 旧 Forge，7 个 fabric 副本） | 漏写复数/裸串时代副本 |
| item definitions | PASS（15 定义 × 5 平台、18 贴图） | 26.x `items/` 集合漂移、紫黑图标 |
| release jar contents | PASS 7 jar（1 WARN） | 缺资源、版本未注入、jar 陈旧 |
| dev cache integrity | PASS（181 jar 逐条目 CRC） | 缓存单条目坏包导致 vanilla 类 ASM 崩溃 |

本日额外单跑：`check-hot-class-refs.py --source-only` / `--bytecode-only` 均
`HOT-CLASS REFS OK`；`check-ids.py` rc=0；`check-animops-drift.sh` rc=0；
`check-version.sh` rc=0。

### 3.2 common 单元测试

`./gradlew :common:test --rerun-tasks --max-workers=2 --no-build-cache`（14:07 与
17:41 两次，最新一次 571 PASSED）：**571 用例 / 70 套件，0 失败，0 跳过**，
日志 `build/tmp/releasecheck/common-test-final.log`。

覆盖重点：
- 概率/档位/保底/约束/解析：`BoxOddsTest`、`OddsCalculatorTest`、`PityPolicyTest`、
  `BoxJsonV201FullFeatureTest`、`BoxJsonSchemaValidator*`、`BoxRegistryStore(Concurrency)Test`；
- 新增数值 fuzz：`BoxOddsPropertyTest`（3 用例，1000 轮：档位概率分布归一、加权物品
  概率和不越界、均匀分配不除零）、`StorageRulesPropertyTest`（2 用例，5000 轮：
  容量/插入夹取、搜索归一幂等与 locale 无关）；
- 存储规则 `StorageRulesTest`（8 用例：总量 1000、同种合并、负数/溢出计数、截断缩写、
  搜索大小写/去空格/子串、空搜索）；
- 终端 3 小时边界、村民价格/交易池、坏箱子诊断、成就资源、`_prices` scope、Trade Up 配置；
- 平台 `PlatformSmokeTest` 8 套 52 用例（v1_21_1 `BoxItemCodecTest` 27 例 + 各平台
  `PlatformSmokeTest` 1–6 例，14:18–14:23 强制重编时产出）。

### 3.3 门禁负向自测

`scripts/check-gates-selftest.py`：**23/23 PASS**。每道门禁对干净夹具 rc=0、对故意破坏
夹具 rc=1，覆盖：热类白名单外 TACZ import、字节码斜杠类型引用、反射字符串放行、
lang 缺键/占位符/重复键、旧 Forge 缺复数副本、26.x 对象形 ingredient、jar 缺资源、
`${mod_version}` 未注入、`--strict` 陈旧 jar、26.x items 漂移、贴图缺失、模型悬空、
坏 zip 条目、无缓存跳过。

## 4. L2 — 平台编译与产物

串行矩阵（`build/tmp/releasecheck/compile-matrix.log`、`rebuild-matrix.log`）：

- 全矩阵（`compileJava`）：7 平台成功，`v26_1_2`/`v26_2` 在 `neoFormPatch` 失败
  （本机 NeoForm 缓存问题，见 `dev-cache-crc-corruption` 同类环境记录，非源码问题）。
- 强制重建（删 `build/classes` + `build/resources` 后 `compileJava test jar`）：
  `v1_21_1`、`forge_26_1_2`、`forge_26_2`、`fabric_1_21_1`、`fabric_26_1_2`、
  `forge_1_18_2` 全部 BUILD SUCCESSFUL（总 6/6，`failures=0`）；`forge_1_20_1`
  单独重建含 `checkDistSafety` 与 SRG `renameJar`。

产物（`scripts/check-jar-contents.py`，内容/元数据/资源/版本）：

| 产物 | 大小 | 结果 |
|---|---|---|
| `v1_21_1/build/libs/csgobox-1.21.1-2.1.1.jar` | 1.19 MB | OK（sha256 `d1001fc5…`） |
| `forge_1_20_1/.../csgobox-forge-1.20.1-2.1.1-srg.jar` | 1.21 MB | OK，**WARN 旧于源码**（GameTest 追加后未重打） |
| `forge_1_18_2/.../csgobox-forge-1.18.2-2.1.1-srg.jar` | 1.03 MB | OK |
| `forge_26_1_2/.../csgobox-forge-26.1.2-2.1.1.jar` | 1.03 MB | OK |
| `forge_26_2/.../csgobox-forge-26.2-2.1.1.jar` | 1.03 MB | OK |
| `fabric_1_21_1/.../csgobox-fabric-1.21.1-2.1.1.jar` | 1.11 MB | OK |
| `fabric_26_1_2/.../csgobox-fabric-26.1.2-2.1.1.jar` | 1.73 MB | OK |
| `v26_1_2` / `v26_2` | — | SKIP（无 jar，NeoForm 本机失败） |

## 5. L3 — GameTest（`forge_1_20_1`）

`./gradlew :forge_1_20_1:gameTestServer -Pactive_versions=forge-1.20.1 --max-workers=2`
→ **All 15 required tests passed**（17:29，`build/tmp/releasecheck/gametest-gt13-legacy.log`）。

15 条用例：gt1 registry 加载、gt2 开箱发奖+消耗、gt3 缺钥匙拒开、gt4 first_open 保底、
gt5 max_per_player、gt6 terminal 被 box executor 拒绝、gt7 终端 3 小时超时销毁、
gt8 坏箱子配置优雅报错、gt9 指令树全量、gt10 item-spec count/NBT 解析、gt11
`PacketSyncBoxDefinitions` 全注册表 wire 往返、gt12 军火商报价、gt13 武器箱存储规则
（含 NBT 持久化往返、配方可获取、**旧/敌对 NBT 容错**：空 tag 载空、count≤0/缺 Stack/
非可存物品跳过、超上限夹到 1000、重复 kind 合并）、gt14 机械动力物品栏+比较器、
**gt15 存储包负向边界**（超长 query 拒绝、负页号/55 格页拒绝、54 格与 >99 计数往返）。

同日排障：gt15 编译与首跑曾因缺 `helper.succeed()` 超时；随后 GameTest 在 vanilla
`FireBlock.bootStrap` 报 ASM `ClassReader` 异常，定位为本机 ForgeGradle mavenizer 的
`forge-1.20.1-47.4.22.jar` 内 `DropperBlockEntity.class` CRC 损坏，按 sources jar
重编译并就地修补后 15/15 通过；该事故已固化为 `check-dev-cache.py` + 自测用例。

## 6. L4 — LiveCheck 运行时

### 6.1 1.21.1 sync（最新产物 `d1001fc5…`, 70 用例）

`run_livecheck.py --mode sync --trials 1 --sync-minimal-mods`，126.2s，
**70 PASS / 0 FAIL / 1 WARN**（`build/livecheck/runs/20261223-163608/report.md`）：

- S1 join：10 个箱子定义 / 9 配置文件 / 30 价格条目同步，本地独有文件保留、
  同名文件不被覆盖、`_pulled.json` 记账、`quoteCaps` 与检视文字同步；
- S4 单开：`PacketRequestBoxItems→PacketSyncBoxItems→PacketCsgoProgress→BoxOpenResult`
  全链，stone +1、箱子 -1；S5 钥匙消耗、S6 wear 扣损、S7 保底、S8 max_per_player、
  S12 批量开箱、S13 升级、S14 指令、S2 reload、S3 text 热更新；
- **S10 武器箱真实客户端 E2E**：存入 2 → 取出整叠 × 3 轮，每轮回 `totalStored=2→0`，
  5 次反复开关屏；54 格分页、`PacketStorageState` 断言通过；
- **S13 性能探针**：服务端均值 1.451 ms/tick、TPS 20.0；客户端 FPS 中位 119
  （118–119）；状态读取延迟中位 17.0 ms（p90 34.2 ms）；武器箱开屏 0.06 s；
- **S15 视觉抓帧**：bridge `screenshot` → 原版 `Screenshot.grab`，`crate_screen.png`
  （854×480，mean 80.69，std 62.97）与 `terminal_screen.png`（mean 58.8，std 29.25）
  均非空白；GDI 抓帧对 GL 窗口只回白帧，已弃用并记 SKIP。

（更早一次 63 PASS 的 soak 专项日志：`build/tmp/releasecheck/livecheck-sync-soak.log`。）

### 6.2 1.21.1 all 模式（生产客户端，旧 livecheck jar `063bdc6f…`）

`--mode all --trials 4 --seed 20261222`：**83 PASS / 0 FAIL / 1 WARN**，244.2s
（`build/livecheck/runs/final-20261223b/report.md`）。4 个 boot 排列（baseline /
user-tlm / random-1 / all-integration 61 mods）四类 GUI 均过，无崩溃无
`NoClassDefFoundError`。

### 6.3 26.x 专用服全场景 sync

- `v26_1_2`：**57 PASS / 0 FAIL / 1 WARN**（`build/livecheck/sync-v26_1_2-final3`）
- `v26_2`：**57 PASS / 0 FAIL / 1 WARN**（`build/livecheck/sync-v26_2`）
- 覆盖 14 场景：join 同步、reload、text、open_plain/keyed/wear/pity/capped/terminal/
  storage/recycler/bulk/upgrade、server_commands。

### 6.4 九平台 dev boot + 四类 GUI 矩阵（`run_all_versions.py`）

703s，**40 PASS / 11 FAIL**（`build/livecheck/all-versions-20261223-165227/report.md`）：

- 8/8 全绿：`v26_2`、`forge_1_20_1`、`forge_1_18_2`、`fabric_26_1_2`
  （含 `WeaponCrateScreen` totalStored=0 pages=1）；
- `fabric_1_21_1` 7/8：`/csbox give` 客户端可见失败（服务端成功、客户端需重登）；
- `forge_26_2`：进世界 29s 后 Forge 65.1.1 上游 `LootModifierManager` 崩溃（与模组/世界无关）；
- `forge_26_1_2`：卡 `DisconnectedScreen`（上游）；
- `v26_1_2`：本机 `neoFormPatch` 失败；
- `v1_21_1`：缺 `livecheck_world` 存档（quick-play 直接退出）。

脚本修复：`run_all_versions.py` 的 `--skip-1.21.1` argparse dest 拼写 bug（此前一启动即
`AttributeError`，矩阵从未真正跑通）。

## 7. 失败/异常分类（均非本模组缺陷）

| 现象 | 归类 | 处理 |
|---|---|---|
| `v26_1_2`/`v26_2` `neoFormPatch` 失败 | 本机 NeoForm 缓存环境 | 交 CI 或换机重试；两平台已有 26.x sync 运行证据 |
| `forge_26_2` `Can not retrieve LootModifierManager` | Forge 65.1.1 上游 | 等上游；已记 `dev_platform` 文档 |
| `forge_26_1_2` `DisconnectedScreen` | Forge dev 上游 | 同上 |
| `fabric_1_21_1` `/csbox give` 需重登 | 已知 quirk（服务端成功） | 记录，不阻断 |
| `v1_21_1` 缺 `livecheck_world` | 测试世界前置 | 不阻断（1.21.1 生产客户端已 83/70 用例覆盖） |
| S2 reload 本地拉取副本旧价 | 已知边界（WARN） | 重登刷新；release notes 说明 |
| `forge_1_20_1` jar 旧于源码 | 流程告警 | 发布前重打 SRG jar |

## 8. 未覆盖缺口与风险

1. **真实 2.1.0 存档 → 2.1.1 升级夹具**：只覆盖 NBT 层容错（gt13），未用真存档实跑；
   降级（2.1.1 → 2.1.0 读武器箱）风险需写入 release notes。
2. **双客户端并发**：同点一箱 / 开箱屏同时 `/csbox reload` 未自动覆盖。
3. **生产 jar 真启动**：`fabric_1_21_1` remapJar（已验证 mixin class 用 intermediary
   名、无 refmap）与 `forge_1_20_1` SRG 产物只验内容未启动。
4. **第三方 GUI 模组**：Mouse Tweaks / Item Scroller 对 display-only 54 格槽的交互。
5. **长时 soak**：反复开关屏 500 次的显存/内存、L5 beta 渠道 soak。
6. **模组卸载后**的失效方块路径（orphan block entity）。
7. **L3 平台缺口**：`fabric_1_21_1`（Loom dev 服务器上游崩溃）、
   `forge_26_1_2`/`forge_26_2`（Forge 26.x 无 `gatherTests` 调用方）。

## 9. 证据索引

- 预检与门禁：`scripts/preflight.sh`、`scripts/check-gates-selftest.py`（23 例）
- common 单测：`build/tmp/releasecheck/common-test-final.log`、`common/build/test-results/test/`
- 编译矩阵：`build/tmp/releasecheck/compile-matrix.log`、`rebuild-matrix.log`
- 产物门禁：`python scripts/check-jar-contents.py --strict`（7 jar，1 WARN）
- GameTest：`build/tmp/releasecheck/gametest-gt13-legacy.log`（15/15）
- LiveCheck：`build/livecheck/runs/20261223-163608/report.md`（sync 70）、
  `build/livecheck/runs/final-20261223b/report.md`（all 83）、
  `build/livecheck/sync-v26_1_2-final3/report.md`、`build/livecheck/sync-v26_2/report.md`
- 九平台矩阵：`build/livecheck/all-versions-20261223-165227/report.md`（40/11）
- 截图：`build/livecheck/runs/20261223-163608/shots/{crate_screen,terminal_screen}.png`
- 流程文档：`docs/TESTING-PIPELINE.md`、`docs/RELEASE.md §3`、`docs/LIVECHECK.md`、
  `docs/LIVECHECK-ALL-VERSIONS.md`

## 10. 发布前待办（按优先级）

1. 重打 `forge_1_20_1` SRG jar（消除 stale WARN），并跑
   `scripts/preflight.sh --strict-jar --require-jars`（需 v26_1_2/v26_2 jar 齐）。
2. CI 跑九平台 build + GameTest（覆盖本机 NeoForm/上游环境失败项）。
3. 生产 jar 冒烟：`fabric_1_21_1` remapJar 与 `forge_1_20_1` SRG jar 各启一次。
4. 人工双客户端联机 + 真实 2.1.0 存档升级检查（清单见 `docs/RELEASE.md §3`）。
5. 提交全部改动后打 tag `v2.1.1`，按 `docs/RELEASE.md` 走 beta 渠道 soak。

> 更新（§11）：第 1、2 项已完成（preflight 11/11、CI 全绿，且发现并修复 26.x 配方问题）；第 3 项已有 1.21.1 / 1.18.2 PCL 启动日志，其余平台待补；第 4、5 项待办。

## 11. 2026-12-23 晚 — CI 复验与 26.x 配方修复

### 11.1 第一轮 CI（commit `472035b5`，临时分支 `release/2.1.1-preflight`）

| 工作流 | run | 结果 |
|---|---|---|
| Build Matrix | 51334919803 | success（common-test + 9 平台 job 全过） |
| GameTest Integration | 51334927230 | success（v1_21_1 12/12、forge_1_18_2 12/12、forge_1_20_1 15/15、v26_1_2 13/13、v26_2 13/13、fabric_26_1_2 13/13） |
| box-editor smoke | 51334938722 | success |

CI 的 26.x 日志暴露出两个真实缺陷（§11.2）。

### 11.2 发现的两个 26.x 缺陷

1. **五个 26.x 平台的 8 份 vanilla 配方全部解析失败**：CI GameTest 的
   `v26_1_2` / `v26_2` 服务器日志与 `forge_26_1_2` / `forge_26_2` 客户端日志均报
   `Couldn't parse data file 'csgobox:*'`（8 份：`weapon_crate`、`armory_point_exchange`、
   `armory_recycler`、`csgo_key0/1/2/copper`、`csgo_key3_smithing`）。根因：26.x
   vanilla `Ingredient` codec 只接受裸 id 字符串 / 数组；common 的
   `{"item": ...}` 对象形态只在 1.21.1 及旧版有效。此前只有 `fabric_26_1_2`
   有裸串副本，其余四个 26.x 模块没有。
2. **`v26_2` 的 `csgobox:trade_up` 序列化器未注册**：`v26_2` 的 `CsgoBox`
   构造器漏调 `ModRecipes.register(modEventBus)`，26.2 日志报
   `Unknown registry key ... csgobox:trade_up`（26.1.2 / forge_26_* / fabric 无此问题）。

### 11.3 修复（commit `83df14b5`）

- 给 `v26_1_2` / `v26_2` / `forge_26_1_2` / `forge_26_2` 各补 8 份与
  `fabric_26_1_2` 逐字节一致的裸串配方副本（`trade_up` 不拷）。
- `v26_2/CsgoBox.java` 补 `ModRecipes.register(modEventBus)`。
- `scripts/check-era-resources.py` 扩展为五个 26.x 模块全查，并把 smithing 的
  `template` / `base` / `addition` 纳入材料槽位；`check-gates-selftest.py` 新增
  「26.x 缺副本」「26.x smithing 对象槽位」2 条负向用例（25/25 PASS）。
- `scripts/drift-baseline.json` 仅更新两处受控条目：`v26_1_2|fabric_26_1_2`
  `gametest/CsgoBoxGameTests.java` 780→790、`v26_1_2|v26_2` `CsgoBox.java`
  333→379（由本次新增用例/补注册造成的行位置漂移）。
- 三个 26.x GameTest 各新增 `gametest_recipes_load_without_errors`：断言
  `weapon_crate` 等 9 个 `csgobox:*` 配方都能从 datapack 加载（`RecipeManager.byKey`）。
- 同步更新 `AGENTS.md` / `docs/AGENT-KNOWLEDGE/RECIPE-AND-TESTING.md` /
  `docs/PORTING-fabric.md` / `docs/TESTING-PIPELINE.md` / `CHANGELOG.md`。

### 11.4 修复后 CI 复验（commit `83df14b5`）

| 工作流 | run | 结果 |
|---|---|---|
| Build Matrix | 51341444840 | success（9/9 平台 + common-test） |
| GameTest Integration | 51341453407 | success（v26_1_2 14/14、v26_2 14/14、fabric_26_1_2 14/14、v1_21_1 12/12、forge_1_18_2 12/12、forge_1_20_1 15/15） |
| box-editor smoke | 51341460412 | success |

- 六个 GameTest 日志中 `Couldn't parse data file` 计数 **0**（修复前 26.1.2=8、26.2=9）。
- 新增配方用例在 26.1.2 / 26.2 日志可见并随 14/14 通过；fabric_26_1_2 从 13→14 通过。
- 已下载 CI 的 26.x 构建产物并核对：4 个 jar 内 8 份配方均为裸串，含 `trade_up.json`；
  本地 `build/libs` 的四个 26.x jar 已替换为 CI 产物。
- 本地 `scripts/preflight.sh --strict-jar --require-jars`：11/11 PASS。
- 说明：CI Build Matrix 的 `forge_1_18_2` / `forge_1_20_1` artifact 仍是 `jar`（dev）
  产物，SRG 发布物由 `publish-stores.yml` 的 `renameJar` 构建；本地 preflight 已校验
  SRG jar 内容/新鲜度（`-srg.jar`）。

## 12. 第二轮修复与 livecheck 复验（2026-12-23 晚，commit `e9f5c848`）

第一轮 CI 全绿之后继续清「已知问题」，又抓到并修掉 2 个真实缺陷（都在此前被归为
「上游/环境限制」的条目里），并把 9 平台 dev livecheck 矩阵补绿。

### 12.1 Forge 26.x `pack.mcmeta` — LootModifierManager 崩溃的真根因

- 现象：`forge_26_1_2` / `forge_26_2` dev 客户端进世界 ~10 s 后崩
  `Can not retrieve LootModifierManager until resources have loaded once`
  （`ForgeInternalHandler.INSTANCE` 只在 `AddReloadListenerEvent` 里赋值）。
- 根因：两个 Forge 26.x 模块的 `pack.mcmeta` 写成 `min_format`/`max_format`，而 26.1.2 /
  26.2 在 pack format < 82 时要求 `pack_format` + `supported_formats`；日志明确报
  `Pack declares support for format 80, but game versions supporting formats 17 to 81
  require a supported_formats field`。资源重载因此失败，后续第一次掉落就炸
  （与 minecraft-mod-mcp#40 同型）。NeoForge 的 `v26_1_2` / `v26_2` 一直是
  `supported_formats`，只有两个 Forge 26.x 模块写错。此前误判为 Forge 上游或
  quick-play（BuildCraft#226）所致的崩溃，实际是本模组元数据错误。
- 修复：两个 `pack.mcmeta` 改为 `supported_formats: [80,80]` / `[81,81]`；
  `check-era-resources.py` 增加五平台 26.x `pack.mcmeta` 门禁（必须 `supported_formats`、
  不得有 `min_format`/`max_format`、`pack_format` 与 gradle.properties 一致）；
  `check-gates-selftest.py` 增加负向用例（26/26 PASS）。
- 一并修复：universal LiveBridge jar 缺 `pack.mcmeta`（Forge 日志
  `Missing metadata in pack mod:csbox_livebridge`）→ 9 个模块的 bridge 资源补 `pack.mcmeta`。
- 修复后：`forge_26_1_2` livecheck 9/9 PASS、`forge_26_2` 8/8 PASS。
- 归因确认：修复后另做 probe——`forge_26_2` 用 `--quickPlaySingleplayer` 进世界并稳定
  20s 无崩溃（inWorld=True，无 crash report）→ 根因就是 `pack.mcmeta`，Forge 26.x 不存在
  BuildCraft#226 的 1.21.1 quick-play 事件总线缺陷。
- livecheck harness 改动（`scripts/livecheck/`）：Forge 客户端改走 `quick_play='none'`
  （TitleScreen → Singleplayer → 选中世界 → Play 的菜单导航；已跑通，稳妥避开 quick-play
  路径）；`forge_26_1_2` 默认排除两个第三方不兼容模组 `rechiseled`
  （`Recipes can only be queried when in a game!`）与 `movingelevators`（NPE）。

### 12.2 `/csbox give` 客户端不刷新（fabric_1_21_1）

- 现象：fabric_1_21_1 八平台矩阵唯一 FAIL——服务端成功、客户端物品栏为空，重登才见。
- 根因：`CsboxCommandCore.giveBox` 只 `inventory.add()`，没有广播容器菜单；vanilla `/give`
  会 `player.containerMenu.broadcastChanges()`。Fabric 单机集成服不会自动补发。
- 修复：发放循环后按 vanilla 做法调用 `player.containerMenu.broadcastChanges()`（共享
  mcshared，九平台同源）。fabric_1_21_1 livecheck 复跑 `/csbox give 客户端可见` PASS，
  整平台 8/8 PASS。

### 12.3 v1_21_1 dev 运行环境

- 全 36 模组 dev 仍被第三方模组门槛阻塞：`daffasarsenal` 要求 NeoForge ≥21.1.256、
  `curios` 要求 ≥21.1.265，而 dev 基线是 21.1.248。尝试把 `neo_version_1_21_1` 升到
  21.1.268（bmclapi 镜像无 fancymodloader 4.0.45 → 用 PCL 生产实例的 4.0.45 jar + 4.0.43
  POM 补 local-repo，编译成功），但手工 runconf 启动触发 ModLauncher 模块层
  `ResolutionException`（fml_earlydisplay/fml_loader 重复）→ 已回退 21.1.248，避免
  把未验证的版本变更带入发布。
- 采用 `--baseline`（仅 csgobox + bridge）跑 v1_21_1 dev boot + 四类 GUI：**9/9 PASS**
  （18s 进世界、fixtures 10、give 同步、CsboxScreen/TerminalBootScreen/ArmoryRecyclerScreen/
  WeaponCrateScreen 全过，无崩溃）。21.1.1 全模组覆盖仍由 1.21.1 生产客户端（NeoForge
  21.1.268，83 PASS）承担。

### 12.4 修复后 9 平台 livecheck 结果（逐平台复跑）

| 平台 | 结果 | 备注 |
|---|---|---|
| `v1_21_1` | **9/9 PASS** | baseline（仅 csgobox+bridge）；全模组 dev 受第三方门槛阻塞 |
| `v26_1_2` | **8/8 PASS** | give 修复后（build/resources 从 CI jar 还原后 direct 启动） |
| `v26_2` | **8/8 PASS** | give 修复后 |
| `forge_1_20_1` | **8/8 PASS** | give 修复后 |
| `forge_1_18_2` | **8/8 PASS** | give 修复后 |
| `fabric_1_21_1` | **8/8 PASS** | give 修复后 |
| `fabric_26_1_2` | **8/8 PASS** | give 修复后 |
| `forge_26_1_2` | **9/9 PASS** | pack.mcmeta 修复后；排除 rechiseled / movingelevators（第三方）；含排除计数 |
| `forge_26_2` | **8/8 PASS** | pack.mcmeta 修复后；全 25 原模组 |

9 平台合计 74 PASS / 0 FAIL（含 baseline / 排除 2 条记录行；纯断言 72 条）。

### 12.5 其余说明

- 仍属上游（非本模组）：`forge_26_1_2`/`forge_26_2` 无 GameTest 注册路径（Forge 26.x 的
  `ForgeGameTestHooks.gatherTests` 只返回 TestReference，需自行注册 TEST_FUNCTION 并
  用 datagen 写 TEST_INSTANCE 数据包；本轮未扩此覆盖）；`fabric_1_21_1` 的
  Gametest 仍被 Loom dev 服务器 `server.LanguageMixin` 上游崩溃阻断。
- 仍为已知边界（WARN）：`/csbox reload` 后在线客户端 `quoteCaps` 立即更新，
  本地 `_prices.json` 拉取副本要重登才刷新（livecheck S2 记录，非阻断）。
- 真实 2.1.0 存档升级、双客户端并发、`fabric_1_21_1`/`forge_1_20_1` 生产 jar 真启动仍列
  为人工待办（见 §10）。

## 13. 正式发布记录（2026-12-23）

- **GitHub Release**：https://github.com/wikkd/CS2-Box/releases/tag/v2.1.1 （Latest，9 个资产）
  —— 资产为 Modrinth 上刚上传的 9 个 slim jar（`2.1.1` 版本号），逐个校验 `sha512` 一致。
- **Modrinth**：项目 `iDaAY8xt` 新增 9 个 `2.1.1+<loader>` 版本（channel 全部 `release`，
  `2026-12-23T15:20Z`），文件名 `csgobox-<...>-2.1.1.jar`（Forge 1.18.2/1.20.1 为 `-srg.jar`）。
- **Publish Stores**：run `51366375523`（`dry_run=false`, `version_type=release`）success
  （Modrinth 9 步 success、CurseForge 9 步 skipped——未配置 `CURSEFORGE_TOKEN` /
  `CURSEFORGE_PROJECT_SLUG`）；此前 dry-run run `51355400466` success。
- **tag**：`v2.1.1`（annotated，指向 `5acb49c5`），已推送 origin；main 与 tag 一致。
- **main CI**：`83e252db` / `5acb49c5` push 的 Build Matrix + GameTest 均 success；
  `e9f5c848` 上 build/gametest/box-editor-smoke 三套 success；`box-editor` 无 2.1.1 期间改动，
  Pages 线上 `js/data.js` 已含 2.1.1 字段描述（无需再次部署）。
- **发布前门禁**：`scripts/preflight.sh --strict-jar --require-jars` 11/11 PASS（本地 jar 为
  CI `e9f5c848` 产物 + forge 1.18.2/1.20.1 SRG 本地重建）；9 平台 livecheck 74 PASS / 0 FAIL。
