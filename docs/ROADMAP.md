# CS2-Box 路线图

> 阶段性总体规划（非历史快照）。当前版本基线：**2.1.1**（2026-12-23 发布，九平台同步，CI 全绿；`fabric_26_1_2` 随 2.1.1 首发）。
> 每个方向给出目标、复用点、影响面与前置条件；**不承诺排期**，由维护者按收益/成本取舍。
> 落地进度的权威记录仍是 `CHANGELOG.md`，本文件只做方向目录与决策依据。

---

## 0. 现状快照

### 0.1 平台矩阵（九平台，`docs/ARCHITECTURE.md`）

| 平台 | 加载器 | MC | Java | 备注 |
|---|---|---|---|---|
| `v1_21_1` | NeoForge | 1.21.1 | 21 | legacy 渲染；TACZ / JEI / REI / EMI / Jade / WTHIT / TOP / Create / SBW 门控 |
| `v26_1_2` | NeoForge | 26.1.2 | 25+preview | decoupled 渲染（跨平台基准）；JEI/REI + Jade/WTHIT/TOP |
| `v26_2` | NeoForge | 26.2 | 25+preview | decoupled 渲染；JEI/REI + Jade/WTHIT/TOP |
| `forge_1_20_1` | Forge | 1.20.1 | 17 | legacy；TACZ / JEI / REI / EMI / Jade / WTHIT / TOP / Create / SBW 门控 |
| `forge_26_1_2` | Forge | 26.1.2 | 25+preview | decoupled；WTHIT（唯一信息显示） |
| `forge_26_2` | Forge | 26.2 | 25+preview | decoupled；WTHIT |
| `fabric_1_21_1` | Fabric | 1.21.1 | 21 | Loom；TaCZ: Refabricated / JEI / REI / EMI / Jade / WTHIT / Cloth / Mod Menu；SBW 门控 |
| `forge_1_18_2` | Forge | 1.18.2 | 17 | 无 GuiGraphics（全 PoseStack）；JEI / REI / Jade / Cloth；TACZ 数据级联动 |
| `fabric_26_1_2` | Fabric | 26.1.2 | 25 | 非混淆时代（fabric-loom 1.15.5 无重映射）；JEI / REI / Jade / WTHIT / Cloth / Mod Menu |

> 已知缺口（详见方向 RP-06 / RP-07）：`forge_26_1_2` / `forge_26_2` 无 JEI/REI（Modrinth 无 26.x Forge 构建）；26.x 无 Create 适配（上游无构建）；`fabric_1_21_1` 无 Create/TOP、`forge_1_18_2` 无 EMI/WTHIT/TOP、`fabric_26_1_2` 无 EMI/TACZ/TOP/Create（上游无对应构建）。

### 0.2 已交付能力（截至 2.1.x）

- **开箱线**：5 档稀有度、5 档钥匙、自定义 JSON 箱子、批量开箱、滚动动画、3D 检视、磨损、保底（pity）、档内权重、count 区间、tag / loot_table 条目、随机附魔、`enabled/requires` 门控、`/csbox` 命令族（info / reload / validate / editor / nbt hand / scope）
- **经济线**：终端机（5 轮谈判、批量购买、3 小时倒计时）、军火商村民、武库拆解台、`_prices.json` 全局价格表（固定价 / 区间价 / 变体键）、钥匙合成与锻造
- **配置与工具**：`config/csbox/*.json` 热重载、`box.schema.json` / `prices.schema.json`、`box-editor/` 网页工具、`scripts/boxgen.py` / `check-ids.py`、在线双语教程（Gitee，`/csbox help` 可点击链接）
- **联动**：JEI/REI/EMI 概率面板、Jade/WTHIT/TOP、TACZ 枪械（变体 / NBT / 检视）、KubeJS 事件（开箱 / 终端购买 / 实体掉落 / 拆解）、**Create**（机械手开箱 + 拆解台自动化，反射零编译依赖）
- **安全与工程**：CSPRNG 种子（48 位 LCG 不外泄约定）、`OpenBlockGuard` 服务端权威冷却、common 纯业务约束（`checkCommonArchitecture`）、AnimRenderOps 渲染门面（漂移守护）、GitHub Actions 门禁（见 `docs/CI-PROTECTION.md`）
- **2.0.2 体检批次**：终端 `restock_minutes` 整体移除、批量开箱按每玩家剩余额度裁剪、拆解台大额产出流转、同步包容量护栏、保底进度 UI 可见化、配置未知字段警告 + `format_version`、tooltip 缓存与行数上限；CI 补齐 Create compileOnly 依赖供给与平台漂移 baseline 修复
- **2.0.3 收口批次**：跨平台一致性（批量分片容量与单包护栏统一）、`/csbox editor` 配置内嵌导入（`#pack=`）+ box-editor 工作区分享 / EV 面板 / 应用到游戏、Cloth lambda 专用服务器崩溃修复（issue #2）+ `checkDistSafety` 门禁、`mcshared` 跨时代源码根下沉
- **平台扩张批次（2.0.4 已发布）**：`fabric_1_21_1` / `forge_1_18_2` 首发（八平台 CI 全量编译 + 冒烟 + 五平台 GameTest 门禁）、Superb Warfare 零依赖 3D 预览（`v1_21_1` / `forge_1_20_1` / `fabric_1_21_1`）、村民经济防套利修复（key1 双输入报价、铁收购锚定 key0）
- **2.0.4 玩法批次**：可配置档位（顶层 `grades`，≤64 档）+ 玩法字段一批（`keys` 多钥匙 / `wear` / `bonus` / `announce_above` / 时间窗 / `open_cost` / `pity.first_open` / `negotiation` / `/csbox upgrade` / `sound` / `hide_odds` / `allow_bulk`）、1.18.2 / 1.20.1 时代资源映射修复（共享配方 / 成就 / 小屋结构恢复生效）
- **2.1.0 检视/预览大批次（2026-11-29 发布）**：模组预览策略链统一 + 实体预览泛化（八平台）+ 预览/检视音频开放接口（mcshared `api/preview` / `api/audio`）、Epic Fight / 拔刀剑 / TACZ 检视扩展、终端机 UI 优化批次、`/csbox nbt look` 三类目标、村民经济扩展；Box JSON 解析内核下沉 common + 终端/命令/GUI 内核下沉 mcshared（两轮合计净删约 1.75 万行）、20+ 模组数据包收编
- **2.1.1 玩法与平台批次（2026-12-23 发布）**：Trade Up 升级合成（RP-01，九平台）、掉落源扩展 `fishing_rate` / `chest_rate`（RP-04 第一部分与第二部分，九平台）、KubeJS 事件扩充（RP-05：`GradeRolledEvent` / `PityTriggerEvent` / `DropRateEvent` / `TradeUpAttemptEvent` 等）、第九平台 `fabric_26_1_2` 首发、库存存储组件 `csgobox:weapon_crate`（九平台，1000 总量 / 540 种分页）、`scope` 限域生效与进服自动保存到配置文件（`/csbox scope`、`_server.json`）、发布后存储加固（网格交换与克隆、540 种类上限、重建追踪）与 Jade 武器箱 provider、石斧级采集要求（`weapon_crate` / `armory_recycler`）

### 0.3 硬边界（历史决策，勿翻案）

- **不新增方块**（2026-08 决议）：机械手开箱等自动化一律落在现有方块/实体/平台交互上——**例外：库存存储组件 `csgobox:weapon_crate`**（2026-12-19 维护者指示建模并「接入游戏」：九平台注册方块与物品，同日接入存储功能——仅存箱子/终端机，总量上限 1000，同种无限叠、终端按箱定义合并，大箱子 54 格分页 + 名称搜索 + 缩写自缩放计数，活塞可推、整箱掉落携带库存）
- **军火商经济大改**（`docs/archive/superpowers/archived/2026-08-09-arms-dealer-economy.md`）已归档：不做整体经济重设计；`_prices.json` 价格体系是当前权威
- **玩家间交易**（player-to-player trading）：早期规划的 out-of-scope，除非单独提决议
- **Cloth Config 回归**：out-of-scope
- **运行时零外联**：无联网下载（v2.0.1 起已是硬约束；教程仅在线版，由玩家浏览器打开，模组自身零网络请求）

---

## 1. 方向总览

| 编号 | 方向 | 类别 | 成本 | 前置/依赖 | 收益 |
|---|---|---|---|---|---|
| RP-01 | Trade Up 升级合成（**已结项**：2.1.1 落地，九平台，`config/csbox/_tradeups.json`） | 玩法 | — | 无（复用 grade 印记 + 价格表） | 已结项 |
| RP-03 | 限时活动箱时间窗（**已结项**：2.0.4 `available_from`/`available_until`；`serverEvents` 全服加成 2026-12-24 决议砍掉） | 玩法/运营 | — | 无 | 已结项 |
| RP-04 | 掉落源扩展（**钓鱼/宝箱 loot 已落地** 2.1.1；结构战利品表字面注入冻结待拍板，形态 C 数据包约定文档见 `docs/STRUCTURE-LOOT.md`） | 玩法 | S–M | 无（事件监听即可） | 中 |
| RP-05 | KubeJS 事件扩充（**已结项**：2.1.1 落地 `GradeRolledEvent` / `PityTriggerEvent` / `DropRateEvent` / `TradeUpAttemptEvent` 等） | 联动 | — | 无（仿既有事件） | 已结项 |
| RP-06 | Create 26.x 适配 | 联动 | M | **上游 Create 26.x 构建** | 中（平台一致性） |
| RP-07 | JEI/REI 26.x Forge 补齐 | 联动 | S | **上游 Modrinth 构建** | 中（平台一致性） |
| RP-09 | 统计与稀有掉落广播（**已收敛**：广播 2.0.4 `announce_above`；统计只走原版统计页，独立命令/排行榜已下架——2026-12-13 决议） | 运营 | — | 无（原版 `Stats.CUSTOM` 已覆盖开箱/终端计数） | 已结项 |
| RP-10 | 发布自动化（九平台 CI 矩阵已就位） | 工程 | S–M | 无（CI 矩阵已覆盖 9 平台） | 高：省人力 |

---

## 2. 方向明细

### RP-01 · Trade Up 升级合成（已结项，2.1.1 落地）

**进度（2.1.1，九平台）**：已随 2.1.1 交付——N 件同档盖章物品合成 1 件高一档物品，原版合成格交付（3x3 满格 9 件，数量可配 5 或 9），产出从来源箱目标档物品池按权重掷取、保底不参与、产出携带档位与来源箱印记；规则文件 `config/csbox/_tradeups.json`（可选，缺省全档开启、目标 +1、同箱池内、数量 9，支持逐档开关/目标覆盖/跨箱开关），随 `/csbox reload` 热重载；合成预览独立掷骰、确认时服务端权威重掷。原 0.2 条目中的“默认 10 / 可配 5/10”因合成格上限调整为 5/9。

**目标**：N 件**同档盖章物品**（带 `csgobox:grade`）合成 1 件**高一档**物品——保留磨损/附魔随机，产出从该档物品池按权重抽取。

- **复用点**：`common/box/GradeMapCache`（物品池）、`BoxGrades`（档位序）、grade 印记校验（拆解台资格逻辑）、`PriceTable`（可选：合成产物定价提示）
- **形态**：优先 Crafting（shaped 9 格 × N）或专属「升级台」独立交互界面——需遵守「不新增方块」约束，若选界面则挂在现有方块/手持物品上（类似终端机入口），或纯合成配方
- **配置**：`config/csbox/*.json` 或单独 `_tradeups.json`：档位、所需数量 N（可配 5/9，受合成格上限约束）、目标档、是否允许跨箱（默认同箱池内）
- **影响面**：common（规则 + 单测）+ 九平台（注册/配方/界面各一处）；可用事件 hook（`TradeUpAttemptEvent`）留给 KubeJS
- **验证**：`common` 单测（N 守恒、同档校验、权重抽取、保底不参与）、九平台 compile、JEI 配方页展示


### RP-03 · 限时活动箱时间窗（已结项）

**进度（2026-11）**：核心时间窗已随 2.0.4 落地——箱子配置 `available_from` / `available_until`（ISO-8601，窗外拒绝开箱，`/csbox info` 可见）；与原提案形态不同（顶层双字段 vs `availability` 对象）。

**2026-12-24 维护者决议**：`serverEvents` 全服加成（按日期窗口生效的全局掉落率/权重倍率）**砍掉不做**，活动状态展示亦不再列入后续范围。本方向随 2.0.4 已落地的时间窗能力结项；全局掉率调节仍可通过既有的 KubeJS `DropRateEvent`（RP-05，2.1.1 已落地）由服主脚本自行实现。

**已落地复用点**：`enabled/requires` 门控机制、`BoxJsonLoader` 校验、box-editor 时间窗字段；common（schema 校验 + 时间判定，纯 JDK `Instant`）+ 九平台（门控接线 + 界面文案）。

### RP-04 · 掉落源扩展

**进度（2026-12-01，2.1.1 周期）**：钓鱼源已落地（九平台，2.1.1 交付）——箱子 JSON 新增可选 `fishing_rate`（0 = 不启用，缺省向后兼容）；钩子 = NeoForge/Forge 线的 `ItemFishedEvent`（可改 drops 列表，26.1.2 universal jar 实证存在）+ fabric 的 `FishingHook.getRandomItems` `@WrapOperation` mixin（项目已有 mixin 基建）；掷骰复用实体掉落线的 SecureRandom 静态派生，逐箱 `BoxFishedEvent`（可取消、可调率）在掷骰前触发，全局 `DropRateEvent` 倍率同样适用。**chest / structure loot 已落地（2026-12-08，2.1.1 第二部分，选路线②容器开启授予）**——钩子 = NeoForge/Forge 各线 `PlayerInteractEvent.RightClickBlock` + fabric `UseBlockCallback`（恒 PASS，不改原版行为）；守卫按时代分线：26.x/1.21.1/fabric 走 `RandomizableContainer.getLootTable() != null`（钩在原版懒填充之前，表仍非空即首开），1.18.2/1.20.1 无公开 getter，走 `RandomizableContainerBlockEntity.saveWithoutMetadata().contains("LootTable")`（javap 实证 `saveWithoutMetadata`→`saveAdditional` 虚分派→`trySaveLootTable` 写标记链，箱子/木桶/发射器全覆盖；`getUpdateTag()` 是空 tag 死路）；真开启清空 loot 表即防刷闸，潜行右键跳过；中奖箱子以 `ItemEntity` 落在容器处，逐箱 `BoxChestEvent`（可取消、可调率）。L4 运行时实测待排。

**结构战利品表注入（RP-04 剩余路线，2026-12-09 决议记录）**：路线②「容器首开授予」（`chest_rate`）已随 2.1.1 落地，覆盖「地牢宝箱开出箱」玩法。**形态 B——模组直接向原版结构战利品表注入箱子物品——冻结**，待维护者拍板：注入项将由原版战利品表 RNG（世界种子派生）决定，与「全部随机入口 CSPRNG 种子派生、serverSeed 永不出服」的既有纪律冲突（见 `docs/archive/2026-09-13-随机抽奖算法审查与修复报告.md`）；`BoxLootTableEvent` 事件名预留备未来启用。本周期默认走**形态 C——零代码数据包约定**：服主用自家 loot table / loot modifier 模板把箱子物品注入结构战利品（注入时机与概率由原版 RNG 决定，模组只交付约定文档），见 `docs/STRUCTURE-LOOT.md`。

**目标**：箱子掉落从「实体击杀」扩展到可配置来源：`source: entity | fishing | chest|structure_loot`（钓鱼钓到箱 / 地牢宝箱开出箱 / 结构战利品表注入）。

- **复用点**：`BoxEntityDropEvent` → 新增 `BoxFishedEvent` / `BoxLootTableEvent`（或统一 `BoxDropSourceEvent`），RNG 纪律与现有实体掉落一致（CSPRNG 派生、可取消、可调概率）
- **影响面**：common（事件定义 + drop 概率表扩展）+ 九平台（钓鱼事件监听 / loot 注入各一处）

### RP-05 · KubeJS 事件扩充（已结项，2.1.1 落地）

**进度（2.1.1，九平台）**：已随 2.1.1 交付 `PityTriggerEvent`（保底触发，可广播/通知）、`GradeRolledEvent`（掷骰结果只读，供统计/广播）、`TradeUpAttemptEvent`（配合 RP-01）、`DropRateEvent`（全局掉落率查询/覆盖），以及钓鱼/宝箱掉落源相关事件；详见 `docs/KUBEJS-EVENTS.md`。

**目标**：补齐运营向事件：`PityTriggerEvent`（保底触发，可广播/通知）、`GradeRolledEvent`（掷骰结果只读，供统计/广播）、`TradeUpAttemptEvent`（配合 RP-01）、`DropRateEvent`（全局掉落率查询/覆盖）。

- **复用点**：现有事件总线模式与 `docs/KUBEJS-EVENTS.md`
- **影响面**：common（事件类）+ 九平台（发布点接线，注意 1.20.1 Forge 与 NeoForge 总线差异，参照 `BoxOpeningEvent.BUS` 既有处理）

### RP-06 · Create 26.x 适配（前置：上游）

**目标**：把 `v1_21_1` / `forge_1_20_1` 的 `CreatePlatformItems` + `DeployerBoxOpen` 反射层平移到 26.x（NeoForge + Forge）。

- **前置**：Create 发布 26.x 构建并公开 `TransportedItemStackHandlerBehaviour`（API 契约与 0.5.x/0.6.x 同构）
- **风险**：Create 26.x 若改包名/API 需重核对；反射失败静默降级（与现状一致）
- **落地时**：更新 `docs/CREATE-COMPAT.md` 平台矩阵

### RP-07 · JEI/REI 26.x Forge 补齐（前置：上游）

**目标**：`forge_26_1_2` / `forge_26_2` 恢复 JEI/REI 概率面板（当前仅 WTHIT）。

- **前置**：Modrinth/官方渠道出现可用构建（`docs/ARCHITECTURE.md` §2.2 已有待办记录）
- **落地时**：以 `v26_1_2`（NeoForge JEI/REI）为基准迁移，逐平台 compile + 冒烟


### RP-09 · 统计与稀有掉落广播

**进度（2026-11）**：稀有掉落广播已随 2.0.4 落地（箱子配置 `announce_above`，开出达到指定档位全服播报）。

**2026-12-13 维护者决议**：统计只走 **Minecraft 原版统计页面**，不提供独立命令。
2026-12-09 曾实现的 `/csbox stats`、`/csbox top`、`enableTopBoard` 开关与
`BoxStatsTracker` / `stats.bin` 持久化内核已整体下架（commit 反向回退）——
开箱与终端购买次数仍经既有的 `Stats.CUSTOM` 自定义统计
（`stat.csgobox.opened_boxes` / `stat.csgobox.terminal_buys`）累计，跟随原版
统计页展示与玩家数据持久化，模组不再维护第二套统计存储与排行榜命令。

**目标（已收敛）**：
- 开箱 / 终端购买计数：原版统计页可见（既有能力，`OpenedBoxTrigger` / `TerminalDealTrigger` 的 `Stats.CUSTOM`）
- 稀有掉落广播：`announce_above`（已落地）
- **不做**：独立统计命令、排行榜、磨损/档位/保底统计的第二套持久化视图

- **复用点**：`OpenedBoxTrigger`、`TerminalDealTrigger`、原版 `Stats.CUSTOM`
- **注意**：广播内容不得含 `serverSeed` / 可复现随机流信息（遵守种子纪律）

### RP-10 · 发布自动化（九平台 CI 矩阵已就位）

**目标**：`build.yml` 九平台矩阵已就位（compileJava + 冒烟 + jar；2026-10 八平台收口，2026-12 `fabric_26_1_2` 入列）；剩余为发布自动化——Modrinth / CurseForge 上传、`-srg.jar` 产物命名与发布说明聚合。

- **复用点**：`docs/CI-PROTECTION.md`、`docs/RELEASE.md`
- **影响面**：`.github/workflows/` + `scripts/`，无运行时改动


---

## 3. 建议里程碑

| 里程碑 | 范围 | 理由 |
|---|---|---|
| **v2.2（玩法批次）** | 范围待定（RP-01 Trade Up、RP-03 活动时间窗、RP-05 事件扩充已随 2.1.1 落地；RP-03 全服加成已砍） | — |
| **v2.3（运营批次）** | RP-09 已结项（广播 2.0.4；统计走原版统计页）——v2.3 范围待新运营方向立项 | 独立统计命令/排行榜已按 2026-12-13 决议下架 |
| **v2.4（生态批次）** | RP-06 / RP-07（视上游进度）+ RP-04 掉落源 + RP-10 CI 发布 | 平台一致性收尾；上游就绪即插入 |

> 里程碑为建议而非承诺；任何上游发布（Create 26.x / JEI-REI 26.x）可打断插入对应项。

---

## 4. 已否决 / 不采纳（供回溯）

| 提案 | 来源 | 否决理由 |
|---|---|---|
| 军火商经济大改（武库点数循环数值重设） | `docs/archive/superpowers/archived/2026-08-09-arms-dealer-economy.md` | 已归档（2026-08-13）：不整体重设计；沿用 `_prices.json` |
| 机械手开箱专用新方块 | 2026-08 讨论 | 不新增方块；落在 Create 传送带/置物台 |
| 玩家间物品交易 | 早期规划 | out-of-scope |
| Cloth Config 回归 | 早期规划 | out-of-scope |
| RP-02 开箱图鉴 / 收集册 | ROADMAP 方向 | 砍掉（2026-12-09 维护者决议）：不再做 |
| RP-08 权限/付费接入范例（LuckPerms 等） | ROADMAP 方向 | 砍掉（2026-12-09 维护者决议）：不再做 |
| RP-11 军械库整合包 v2 落地 | ROADMAP 方向 + spec 草案 | 砍掉（2026-12-09 维护者决议）：不再做 |
| RP-03 `serverEvents` 全服加成 | ROADMAP 方向 | 砍掉（2026-12-24 维护者决议）：不做按日期窗口生效的全局掉落率/权重倍率；时间窗已随 2.0.4 落地，RP-03 结项 |

---

## 5. 演进规则

1. **落地信号**：任何方向进入实现前，先更新本文件状态（`[ ]` → `[~]` → `[x]`）并在 `CHANGELOG.md` 增加对应条目。
2. **架构纪律**：common 不得 import MC/加载器类（`checkCommonArchitecture`）；平台改动先落基准模块（`v26_1_2` 或 `v1_21_1`）再定点合入，禁止整文件覆盖。
3. **随机纪律**：任何新掷骰路径一律 CSPRNG 派生；`serverSeed` 永不写日志/发客户端/进事件。
4. **配置驱动优先**：玩法数值先做 JSON 可配，再考虑硬编码。
5. **上游卡点**：RP-06 / RP-07 以外链构建为准；未就绪时保持静默降级（反射 + 可选集成）。