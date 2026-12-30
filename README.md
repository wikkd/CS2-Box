<div align="center">

# CS2-Box

**把 CS:GO 的开箱体验搬进 Minecraft**

[![Build](https://github.com/wikkd/CS2-Box/actions/workflows/build.yml/badge.svg)](https://github.com/wikkd/CS2-Box/actions/workflows/build.yml)
[![PR checks](https://github.com/wikkd/CS2-Box/actions/workflows/pr-checks.yml/badge.svg)](https://github.com/wikkd/CS2-Box/actions/workflows/pr-checks.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-green.svg)](./LICENSE)
[![Release](https://img.shields.io/github/v/release/wikkd/CS2-Box?sort=semver&label=release)](https://github.com/wikkd/CS2-Box/releases)
![Minecraft](https://img.shields.io/badge/MC-1.18.2%20%7C%201.20.1%20%7C%201.21.1%20%7C%2026.1.2%20%7C%2026.2-blueviolet)
![Loader](https://img.shields.io/badge/loader-NeoForge%20%7C%20Forge%20%7C%20Fabric-8A2BE2)
![Java](https://img.shields.io/badge/Java-17%20%7C%2021%20%7C%2025-critical)

**简体中文** | [English](./README.en.md)

</div>

---

CS2-Box 把 CS:GO 的开箱逻辑搬到 Minecraft：手持箱子右键打开预览，放入钥匙点「开启」，**服务端权威 RNG** 决定结果，客户端只播放滚动动画，最后揭晓稀有度分级物品。不花真钱，一切都在游戏里。

- **五档稀有度（v2.0.4 起档位可自定义）** + 服务端真随机 + 批量开箱 + 开箱保底
- **JSON 配置驱动**：改文件就上新箱子，无需重新编译
- **一套代码，九端同步**：覆盖 NeoForge / Forge / Fabric 共 9 个平台
- **在线配置编辑器**：[wikkd.github.io/CS2-Box](https://wikkd.github.io/CS2-Box/) —— 浏览器里可视化编辑箱子，也可游戏内输入 `/csbox editor` 获取链接

当前版本 **`2.1.1`**，License MIT。这是 Reclizer 原版 CsgoBox 的重制维护版：重做了界面、修复了已知漏洞、重写了 NBT 处理，不再依赖 CraftTweaker。

## 快速开始

1. 安装对应 Minecraft 版本的 NeoForge（或 Forge / Fabric），从 [Releases](https://github.com/wikkd/CS2-Box/releases) 下载 jar 放入 `mods/`
2. 进入世界后获取物品：

   ```bash
   /give @p csgobox:csgo_box        # 武器供应箱
   /give @p csgobox:csgo_key0       # 铁钥匙
   ```

3. 手持箱子 **右键** 打开预览 → 放入钥匙 → 点 **「开启」**
4. 手持箱子 **Shift+右键** 一次性批量开箱

安装细节与各平台版本要求见下方 [安装](#安装)。

## 核心特性

### 开箱体验

- **5 档稀有度分级**：consumer / industrial / mil_spec / restricted / classified，每档独立权重
- **服务端授权 RNG**：服务端在 `PacketCsgoProgress` 内计算中奖索引与物品，客户端只渲染动画，杜绝作弊
- **批量开箱**：Shift+右键进入批量总览屏，一键开整组箱子，结果流水屏可滚动查看
- **开箱概率可查**：箱子 tooltip 显示 5 档概率（v2.0.1 起档内加权时逐物品显示；按 <kbd>F3</kbd>+<kbd>H</kbd> 开启高级提示框可见概率行），另有 JEI / REI / EMI 分类查询与 Jade / WTHIT / The One Probe 准星信息
- **成就系统**：「全新的开始」（首次主动开箱）+ 隐藏紫色挑战「导购」（累计主动开 200 箱）
- **统计看原版页面**：开箱数与终端机购买次数经原版自定义统计累计，在 Minecraft 统计页「自定义」分类查看（「开启的 CS 箱子数」/「终端机购买次数」），随原版玩家数据持久化；模组不提供独立统计 / 排行榜命令
- **5 把钥匙**：铜 / 铁 / 金 / 钻石 / 下界合金（铜钥匙 = 3 铜锭合成；下界合金**仅**通过锻造台升级 `csgo_key2` 获得）
- **Trade Up 升级合成（v2.1.1，九平台）**：原版 3×3 合成格放入 N 件同档盖章物品（数量可配 5 或 9，受合成格上限约束）合成 1 件高一档物品；产出从来源箱目标档物品池按权重掷取（保底不参与），磨损/随机附魔照常掷取，并携带档位与来源箱印记；规则文件 `config/csbox/_tradeups.json` 可选（缺省全档开启、目标 +1、同箱池内、数量 9），随 `/csbox reload` 热重载
- **掉落源扩展（v2.1.1，九平台）**：箱子 JSON 可选 `fishing_rate`（收竿时按箱独立掷骰，中奖箱子加入渔获）与 `chest_rate`（右键未开启过的原版随机容器时掷骰，中奖箱子以掉落物落在容器处；容器真被打开后不再触发，天然防刷）；两者都复用实体掉落线的 CSPRNG 静态随机源与全服掉率倍率
- **库存存储组件 `csgobox:weapon_crate`（v2.1.1）**：专门收纳箱子与终端机的方块——全格合计 1000 件、同种无限叠、终端按箱定义合并；54 格分页 + 箱名搜索 + 缩写计数，服务端权威，拆块掉落内容物。存储箱与武库拆解台均为**石斧级**采集：任意斧有挖掘加速，但只有石斧及以上才正常掉落

### 配置表达力（v2.0.1）

- **可配置档位（v2.0.4）**：可选顶层 `grades` 数组整体替代 `random` + `grade1..5`（缺省 = 默认 5 档），每档 `id` / `name` / `color` / `weight` / `stock` 自定义
- **玩法字段（v2.0.4，全部可选、缺省 = 旧行为）**：`hide_odds` / `allow_bulk` / `keys` 多钥匙 / `wear` 磨损区间 / `bonus` 单开奖励 / `announce_above` 全服播报 / `available_from`+`until` 时间窗 / `open_cost` 开箱扣点 / `pity.first_open` 首开保底 / `negotiation` 终端谈判参数 / `upgrade` 箱子升档（`/csbox upgrade`）/ `sound` 自定义音效
- **JSON 配置箱数据**：`config/csbox/*.json` 即可新增箱子类型，`/csbox reload` 或自动热重载生效，无需重编译
- **档内物品加权**：每件物品独立 `weight`
- **`count:[min,max]` 区间**：掉落量随机区间
- **`#tag` 物品标签引用 / `loot_table` 战利品表引用**：直接引用 MC 内容
- **随机附魔 `enchant`** 快捷写法
- **Minecraft 1.21+ Data Components**：`components` 字段（同时兼容旧版 `tag` 字符串）
- **联动门控与身份**：`requires`（缺模组整箱跳过）、`enabled`、每箱 `icon`；未知物品 id 区分「模组未装 vs 拼写错」
- **存档/服务器生效范围 `scope`（v2.1.1）**：箱子 JSON（终端机同用）可选顶层 `{"only": [...]}` 白名单 / `{"except": [...]}` 黑名单；标识来自可选的 `config/csbox/_server.json` 显式 `id` + 世界文件夹名（单人另加存档显示名），`/csbox scope` 列出当前标识。专用服务器进服时还会把当前生效的箱子配置与价格表自动保存到玩家本地 `config/csbox/` 并统一打上该服务器范围（价格表只补本地缺失键）
- **JSON Schema**：[docs/box-schema/box.schema.json](./docs/box-schema/box.schema.json)，IDE 补全与校验
- **工具脚本**：`scripts/boxgen.py` 生成箱子配置、`scripts/check-ids.py` 核查物品 id

### 终端经济（v2.0.1）

- `discount` 折扣、`stock` 终端全局库存（售罄即止）
- 开箱约束：`max_per_player` 每人上限、`cooldown_seconds` 冷却、`permission` 权限节点
- 武库商村民、武库拆解台与终端机围绕 `_prices.json` 价格表联动定价

### 生态联动

- **配方查看**：JEI / REI / EMI（可选客户端 mod，自动检测）
- **准星信息**：Jade / WTHIT / The One Probe（可选，自动检测）
- **Create 机械动力**：武库拆解台开放物品处理（机械臂/传送带/管道可自动化拆解），机械手可自动开箱（详见 [docs/CREATE-COMPAT.md](./docs/CREATE-COMPAT.md)）
- **TACZ 永恒枪械工坊**：`v1_21_1` / `forge_1_20_1` / `fabric_1_21_1` / `forge_1_18_2` 检视视口集成，未安装时自动降级
- **KubeJS**：开箱/终端/实体掉落/回收事件钩子，v2.1.1 扩充 `GradeRolledEvent` / `PityTriggerEvent` / `DropRateEvent` / `BoxFishedEvent` / `BoxChestEvent` / `TradeUpAttemptEvent`（详见 [docs/KUBEJS-EVENTS.md](./docs/KUBEJS-EVENTS.md)）
- **Cloth Config（可选）**：安装后可获得配置 GUI；TOML 仍是唯一持久化来源
- **联动数据包示例**：[compat-packs/](./compat-packs/README.md) 提供 Apotheosis / Iron's Spells / TACZ 示例箱配置

## 多平台支持

仓库是 multiloader 结构，通过 `gradle.properties` 中的 `active_versions` 切换当前构建版本：

| 模块 | Minecraft | NeoForge / Forge | Java | 角色 |
|---|---|---|---|---|
| `common/` | — | — | 21 | 跨版本业务逻辑 + 共享资源（无 MC/NeoForge 依赖） |
| `v1_21_1/` | 1.21.1 | 21.1.248 | 21 | 旧 API 平台实现 |
| `v26_1_2/` | 26.1.2 | 26.1.2.109 | 25 `--enable-preview` | decoupled rendering API + PIP 3D |
| `v26_2/` | 26.2 | 26.2.0.59 | 25 `--enable-preview` | 最新版；decoupled API + PIP 3D 重写 |
| `forge_26_1_2/` | 26.1.2 | MinecraftForge 26.1.2-64.1.0 | 25 `--enable-preview` | 正式发布：随 v26_1_2 同步开发 |
| `forge_26_2/` | 26.2 | MinecraftForge 26.2-65.1.1 | 25 `--enable-preview` | 正式发布：2.0.0 线已追平 |
| `forge_1_20_1/` | 1.20.1 | MinecraftForge 47.4.22 | 17 | 正式发布：1.20.1 回移（ForgeGradle 7.x） |
| `fabric_1_21_1/` | 1.21.1 | Fabric Loader 0.16.14（Loom 1.17.21） | 21 | 新平台：2.0.4 首发 |
| `forge_1_18_2/` | 1.18.2 | MinecraftForge 40.3.0 | 17 | 新平台：2.0.4 首发 |
| `fabric_26_1_2/` | 26.1.2 | Fabric Loader 0.20.1（fabric-loom 1.15.5） | 25（无 preview） | 新平台：2.1.1 首发（非混淆时代，无重映射） |

<details>
<summary><strong>已归档（EOL）平台</strong></summary>

v1_21_0 / v1_21_3 / v1_21_4 / v1_21_5 / v1_21_8 / v1_21_10 / v1_21_11 已于 2026-08-09 移出仓库，最后状态保留在 tag [`eol-legacy-21x-1.0.6`](https://github.com/wikkd/CS2-Box/tree/eol-legacy-21x-1.0.6)。旧版本玩家仍可继续使用既有发布产物。

</details>

`common/src/main/resources/` 由所有平台通过 `srcDir project(':common').file('src/main/resources')` 共享（v26_1_2 / v26_2 额外设置 `duplicatesStrategy = EXCLUDE`）。

## 安装

### 玩家安装（使用发布版）

1. 确认已安装对应 Minecraft 版本的 **NeoForge**（或 Forge）加载器：

   | Minecraft | 加载器 |
   |---|---|
   | 1.21.1 | NeoForge **21.1.248+** |
   | 26.1.2 | NeoForge **26.1.2.109**（loader 11+） |
   | 26.2 | NeoForge **26.2.0.59** |
   | 1.20.1（Forge） | MinecraftForge **47.4.22** |
   | 1.18.2（Forge） | MinecraftForge **40.3.0** |
   | 26.1.2（Forge） | MinecraftForge **26.1.2-64.1.0** |
   | 26.2（Forge） | MinecraftForge **26.2-65.1.1** |
   | 1.21.1（Fabric） | Fabric Loader **0.16.0+** + Fabric API |
   | 26.1.2（Fabric） | Fabric Loader **0.18.4+** + Fabric API |

2. 从 [Releases](https://github.com/wikkd/CS2-Box/releases) 下载对应版本的 jar
3. 将 jar 放入 `mods/` 文件夹
4. 启动游戏，世界内用 `/give @p csgobox:csgo_box` 获取箱子即可开箱

<details>
<summary><strong>jar 命名规则</strong></summary>

全部平台共享同一 `mod_version`：

- NeoForge：`csgobox-<mc>-<mod_version>.jar`（如 `csgobox-26.1.2-2.1.1.jar`）
- Forge：`csgobox-forge-<mc>-<mod_version>.jar`
- Fabric：`csgobox-fabric-<mc>-<mod_version>.jar`
- **例外**：Forge 1.20.1 / 1.18.2 发布物为 `csgobox-forge-<mc>-<mod_version>-srg.jar`（SRG 重映射版，两平台生产必需）

已归档（EOL）的 1.21.0/3/4/5/8/10/11 旧版玩家可继续使用既有发布产物。

</details>

### 开发者构建（从源码）

**前置要求**

| 要求 | v1_21_1 | v26_1_2 / v26_2 | forge_26_1_2 / forge_26_2 | forge_1_20_1 / forge_1_18_2 | fabric_1_21_1 | fabric_26_1_2 |
|---|---|---|---|---|---|---|
| Java JDK | 21 | 25（`--enable-preview`） | 25（`--enable-preview`） | 17 | 21 | 25（无 preview） |
| Minecraft | 1.21.1 | 26.1.2 / 26.2 | 26.1.2 / 26.2 | 1.20.1 / 1.18.2 | 1.21.1 | 26.1.2 |
| NeoForge / Forge / Fabric | 21.1.248+ | 26.1.2.109 / 26.2.0.59（loader 11+） | MinecraftForge 26.1.2-64.1.0 / 26.2-65.1.1 | MinecraftForge 47.4.22 / 40.3.0 | Fabric Loader 0.16.14 + Fabric API 0.116.17+1.21.1 | Fabric Loader 0.20.1 + Fabric API 0.155.4+26.1.2 |
| Gradle | 9.5.1（wrapper 自动下载，无需手动安装） | 同左 | 同左 | 同左 | 同左 | 同左 |
| NeoGradle / ForgeGradle / Loom | 7.1.38 | 7.1.38 | ForgeGradle 7.0.31/7.0.34 | ForgeGradle 7.0.31 | Loom 1.17.21 | fabric-loom 1.15.5（无重映射） |

> 互联网连接：首次构建需下载 NeoForged userdev 与依赖。

**构建步骤**

```bash
# 1. 克隆仓库
git clone https://github.com/wikkd/CS2-Box.git
cd CS2-Box

# 2. 选择活动版本（默认 1.21.1，便于 IDEA 直接导入；CI 与 run 配置均显式传 -P）：编辑 gradle.properties
#    active_versions=1.21.1
#    可选值：1.21.1 / 26.1.2 / 26.2 / forge-26.1.2 / forge-26.2 / forge-1.20.1 / fabric-1.21.1 / fabric-26.1.2 / forge-1.18.2

# 3. 构建当前平台的 jar
./gradlew :v26_1_2:jar        # 产物：v26_1_2/build/libs/csgobox-26.1.2-2.1.1.jar

# 4. 启动开发客户端（自动下载并注入 NeoForge 到 run/ 目录）
./gradlew :v26_1_2:runClient
```

验证 Java 版本：

```bash
java -version   # v1_21_1 应显示 21.x；v26_1_2 / v26_2 应显示 25.x
```

> 由于 NeoGradle userdev 限制，**每次 Gradle 调用只能构建一个 MC 版本**（历史限制，见 `settings.gradle`）。需要各平台产物时逐个切换 `active_versions`（或用 `-Pactive_versions=<v>` 覆盖）串行构建，详见 [docs/RELEASE.md](./docs/RELEASE.md)。

<details>
<summary><strong>v1_21_1 / forge_1_20_1 的 TACZ 依赖</strong></summary>

永恒枪械工坊检视视口集成：jar 不入库（仓库惯例 `*.jar` 全局忽略），首次构建前分别运行 `scripts/download-tacz.sh`（v1_21_1）或 `scripts/download-tacz-1201.sh`（forge_1_20_1）填充 `local-repo/com/tacz/`（CI 自动执行），并从 jarjar 提取编译所需的 `simplebedrockmodel`。无 TACZ 环境时相关功能**自动降级**，不影响编译与运行。

</details>

## 使用示例

### 获取物品

发放箱子有两种方式：

- **原版 `/give`**（获取箱子与钥匙本体）：

```bash
/give @p csgobox:csgo_box          # 武器供应箱
/give @p csgobox:csgo_key0 3       # 铁钥匙 ×3
/give @p csgobox:csgo_key1         # 金钥匙
/give @p csgobox:csgo_key2         # 钻石钥匙
# 下界合金钥匙 csgo_key3 只能通过锻造台升级 csgo_key2 获得（smithing_transform）
```

- **`/csbox give <玩家> <箱子ID> [数量]`**（v2.0.1 起，OP）：按箱子 ID 直接发放配置箱，例如：

```bash
/csbox give @p csgobox:weapon_supply_box 1
```

钥匙梯度：铁（key0）→ 金（key1）→ 钻石（key2）→ 下界合金（key3，锻造台 `smithing_transform`）。

### 开箱流程

1. 手持箱子 **右键** 打开预览界面（2 行 × 10 列物品网格）
2. 将对应钥匙放入钥匙槽，点击 **开启** 按钮
3. 服务端权威 RNG 决定结果 → 客户端播放滚动动画 → 揭晓稀有度分级物品
4. **批量开箱**：手持箱子 **Shift+右键** 进入批量开箱总览屏，点「开启」直接开箱（无二次确认屏），结果以流水屏展示并可滚动查看全部

### `/csbox` 命令参考

| 命令 | 权限 | 说明 |
|---|---|---|
| `/csbox help` | 全员 | 显示帮助，含可点击链接：在线教程、网页配置工具 |
| `/csbox info [<箱子ID>]` | OP | 列出所有箱子与加载错误（含物品来源模组统计）；加 `<箱子ID>` 查看该箱权重、掉落实体、各档物品等详情 |
| `/csbox info error` | OP | 仅显示当前箱子加载错误（无错误时绿色提示） |
| `/csbox reload` | OP | 重新加载 `config/csbox/*.json` 箱子定义 |
| `/csbox validate [<箱子ID>]` | OP | v2.0.1 干跑校验，不发布到运行时 |
| `/csbox give <玩家> <箱子ID> [数量]` | OP | v2.0.1 发放配置箱 |
| `/csbox nbt hand` | 任意玩家 | 打印主手物品序列化后的 JSON（可直接粘贴进箱子 `items`） |
| `/csbox nbt look` | 任意玩家 | v2.1.0 准星指向目标（生物 / 方块实体 / 方块）导出为箱子 `items` 条目 JSON |
| `/csbox upgrade` | 任意玩家 | v2.0.4 手持箱子升档（消耗 N 件同箱换升档目标；v2.1.1 起另有 3x3 合成配方形态） |
| `/csbox scope` | OP | v2.1.1 打印当前存档 / 服务器的生效范围标识（供箱子 JSON 的 `scope` 白/黑名单照抄） |
| `/csbox editor` | 任意玩家 | 输出可点击的网页配置工具链接 |

示例：

```bash
/csbox info csgobox:weapon_supply_box
/csbox validate
/csbox give @p csgobox:weapon_supply_box 1
/csbox nbt hand
```

### 配置一个自定义箱子

箱子数据放在 `config/csbox/<箱子ID>.json`，**文件名即箱子 ID**。下面是最简示例（完整字段见 [docs/CONFIGURATION.md](./docs/CONFIGURATION.md)）：

```json
{
  "name": "我的箱子",
  "key": "csgobox:csgo_key0",
  "drop": 1.0,
  "random": [625, 125, 25, 6, 4],
  "entity": ["minecraft:zombie", 1, "minecraft:skeleton", 1],
  "grade1": [
    { "id": "minecraft:iron_ingot", "count": 1 }
  ],
  "grade5": [
    { "id": "minecraft:netherite_ingot", "count": 1,
      "components": { "minecraft:custom_name": "{\"text\":\"欧皇专属\",\"italic\":false}" } }
  ]
}
```

- 箱子类型由 JSON 的 `type` 字段判定（v2.0.0 起唯一机制）：`"type": "terminal"` 为终端机（注册为 `ItemTerminal`，打开终端谈判屏），`"type": "csbox"`（或省略，默认）为普通宝箱。**终端机与普通箱字段严格分离**：终端机不使用 `key` 字段（出现即报 schema 错误），普通箱用 `key` 指定所需钥匙（`minecraft:air` 免钥匙）
- `random` 为 5 档权重（grade1→grade5，越高越稀有）；`grade1`~`grade5` 各为一个物品数组，每档按 `random` 对应权重抽取
- `components` 使用 MC 1.21+ DataComponent 语法（同时兼容旧版 `tag` 字符串）
- `entity` 为「实体 ID + 掉落率」成对列表，全局 `drop` 为默认掉落率
- **不会写 JSON？** 用在线编辑器 [wikkd.github.io/CS2-Box](https://wikkd.github.io/CS2-Box/) 可视化编辑，导出后放进 `config/csbox/` 即可

> 修改 JSON 后执行 `/csbox reload` 即时生效；`enableHotReload`（默认开启）开启时 `config/csbox/*.json` 文件变化会自动热重载（300ms 防抖）。可用 `/csbox nbt hand` 把手中物品导成 JSON 片段直接复用。

## 配置

- `config/csgobox.toml`：TOML 配置（动画速度、稀有度权重、音量、调试开关等）—— 见 [docs/CONFIGURATION.md](./docs/CONFIGURATION.md)
- `config/csbox/*.json`：箱子数据文件，文件名即箱子 ID —— schema 见 [docs/CONFIGURATION.md](./docs/CONFIGURATION.md)
- `config/csbox/_prices.json`：全局价格表（终端机售价与拆解产出依据，未定价物品不可拆解；支持限域 `scope` 多档价）
- `config/csbox/_tradeups.json`：可选 Trade Up 规则（逐档开关 / 目标覆盖 / 跨箱开关 / 数量 5 或 9）
- `config/csbox/_server.json`：可选显式服务器标识 `{"id": "..."}`（供 `scope` 匹配）
- `config/csbox/text/*.json`：检视页描述文字块（样式/匹配器/文本）
- 配置持久化统一走 NeoForge/Forge 原生 `ModConfigSpec`（TOML 是唯一持久化来源）；安装可选 mod Cloth Config 可获得配置 GUI
- **资源路径必须单数** `data/csgobox/recipe/`（Minecraft `RecipeManager` 的 `Registries.elementsDirPath(Registries.RECIPE)` 要求）

## 文档导航

| 文档 | 内容 |
|---|---|
| [docs/PLAYER-INTRO.md](./docs/PLAYER-INTRO.md) | 面向玩家的模组介绍与玩法说明 |
| [docs/PLAYER-CHANGELOG-2.0.4.md](./docs/PLAYER-CHANGELOG-2.0.4.md) | 玩家向 2.0.4 更新说明 |
| [docs/archive/player-changelogs/](./docs/archive/player-changelogs/) | 2.0.3 及更早的玩家向更新说明（已归档） |
| [docs/GETTING-STARTED.md](./docs/GETTING-STARTED.md) | 完整安装与首次运行步骤 |
| [docs/CONFIGURATION.md](./docs/CONFIGURATION.md) | TOML / JSON 配置参考（v2.0.1 全字段 + [JSON Schema](./docs/box-schema/box.schema.json)） |
| [docs/ARCHITECTURE.md](./docs/ARCHITECTURE.md) | 九平台模块拓扑、核心抽象、数据流、GUI 渲染管线（legacy/decoupled 双 era）、终端机子系统与工程门禁 |
| [docs/PLATFORM-APIS.md](./docs/PLATFORM-APIS.md) | 多平台 API 差异速查矩阵 + 主题展开开发指南（含 AnimRenderOps 渲染门面章节） |
| [docs/DEVELOPMENT.md](./docs/DEVELOPMENT.md) | 本地开发配置、构建命令、数据生成 |
| [docs/ROADMAP.md](./docs/ROADMAP.md) | 总体规划：后续可做方向、优先级、前置依赖与已否决项 |
| [docs/CREATE-COMPAT.md](./docs/CREATE-COMPAT.md) | Create（机械动力）联动说明 |
| [docs/KUBEJS-EVENTS.md](./docs/KUBEJS-EVENTS.md) | KubeJS 事件参考 |
| [docs/BIOME-INTEGRATION.md](./docs/BIOME-INTEGRATION.md) | 让武库商小屋在模组群系/村庄生成（纯数据 + `add-biome.py` 脚本） |
| [docs/SHADER-COMPAT.md](./docs/SHADER-COMPAT.md) | Iris/Oculus shader 兼容策略与回归清单（3D 预览降级 2D） |
| [docs/TESTING.md](./docs/TESTING.md) | 测试实操总览（九平台构建矩阵、六平台 GameTest、单测与 L4 运行时回归入口） |
| [docs/TESTING-PIPELINE.md](./docs/TESTING-PIPELINE.md) | 测试分层（L1–L5）、本机一键流程（L1–L3）与 L4 双平台命令、GameTest 编写须知 |
| [docs/CI-PROTECTION.md](./docs/CI-PROTECTION.md) | 分支保护与 17 个必需 check 清单 |
| [docs/PORTING-fabric.md](./docs/PORTING-fabric.md) | Fabric 1.21.1 平台移植记录（dev 环境限制与 TACZ 适配） |
| [docs/PORTING-forge-1182.md](./docs/PORTING-forge-1182.md) | Forge 1.18.2 平台移植记录（API 降级与结构缺失说明） |
| [CHANGELOG.md](./CHANGELOG.md) | 各版本发布记录 |

<details>
<summary><strong>设计与协议（落地状态见各文档头部）</strong></summary>

- [docs/DESIGN-rarity-mapping.md](./docs/DESIGN-rarity-mapping.md) — 跨模组稀有度映射协议（已落地：协议 + 映射表 + 九平台接线；Apotheosis 桥留作后续）
- [docs/DESIGN-terminal-protocol.md](./docs/DESIGN-terminal-protocol.md) — 终端机谈判 → 通用 NPC 交互协议（阶段 1 已落地：村民军火商谈判化）

</details>

## 贡献指南

欢迎通过 Issue 与 PR 参与贡献，完整流程见 [CONTRIBUTING.md](./CONTRIBUTING.md)。

### 开发环境

- JDK 17（`forge_1_18_2` / `forge_1_20_1`）/ JDK 21（`v1_21_1` / `fabric_1_21_1`）/ JDK 25 + `--enable-preview`（`v26_1_2` / `v26_2` / `forge_26_1_2` / `forge_26_2`）/ JDK 25 无 preview（`fabric_26_1_2`）
- Gradle（wrapper 自带 9.5.1，无需手动安装）
- 编辑 `gradle.properties` 的 `active_versions` 切换构建目标

### 分支与提交约定

- 长期分支：`main`（稳定）
- 功能分支命名：`feat/描述`、`fix/描述`、`docs/描述`、`refactor/描述`
- 提交信息推荐 [Conventional Commits](https://www.conventionalcommits.org/)：`feat:` / `fix:` / `docs:` / `refactor:`

### PR 流程

1. 从目标分支（通常是 `main`）切出功能分支
2. 改动涉及的模块运行 `./gradlew :<module>:build` 确保编译通过
3. 用 `./gradlew :<module>:runClient` 在游戏内手动验证
4. 若改动 `common/`，**必须各平台模块都验证**（CI 已覆盖九平台编译 + 冒烟 + 六平台 GameTest 门禁，Forge 模块另有发布门禁脚本，详见 [docs/CODE-REVIEW.md](./docs/CODE-REVIEW.md)；默认 `active_versions` 只构建一个，增量缓存可能造假象，必要时 `clean` 编译确认）
5. 同步更新文档（`docs/*.md`、`README.md`）与 `CHANGELOG.md`
6. 提交 PR，附改动说明、测试方式、影响的 MC 版本

<details>
<summary><strong>关键约束（务必遵守）</strong></summary>

- **`common/` 不得 `import net.minecraft.*` 或 `import net.neoforged.*`** —— 版本敏感代码留在平台模块。该约束由 `:common:checkCommonArchitecture` Gradle task 自动挂载在编译上
- 跨平台改动先改基准模块：新功能以 `v26_1_2` 为基准，legacy 唯一模块 `v1_21_1` 直接改；纯新增文件用 `scripts/mirror.sh new`，有适配差异的文件定点合入；**禁止用 `v26_1_2` 整文件覆盖 `v26_2` / `forge_26_1_2`**（会破坏平台适配）
- 新增/改动 `AnimRenderOps` 公开原语须同步漂移门禁覆盖的**四个平台**（`v1_21_1` / `v26_1_2` / `v26_2` / `fabric_26_1_2`），否则 `scripts/check-animops-drift.sh` 漂移检查失败（CI 已接线）；其余五平台按镜像纪律手工同步
- `CONFIG` 是 `public static final`，不要写 `null` 守卫
- 升级版本号时四处同步：`gradle.properties` 的 `mod_version` + 各平台 `neoforge.mods.toml`（模板变量自动注入）+ `CHANGELOG.md` + `README.md`；一致性由 `scripts/check-version.sh` 守护
- **`premium_supply_box` / `ItemPremiumBox` 已永久移除（2026-08-19）**：该「军火商高级箱」物品及其全部痕迹（代码 / 资源 / 配置 / 文档）已被彻底删除，**请勿再次引入**——`forge_26_1_2` / `forge_26_2` 的 `PlatformSmokeTest` 反向守卫会直接断言失败

</details>

### 报告问题

在 [GitHub Issues](https://github.com/wikkd/CS2-Box/issues) 提交。报告 bug 请包含：MC 版本、NeoForge 版本、模组版本、重现步骤、预期/实际行为、相关日志（`runs/client/logs/latest.log` 或 `.minecraft/logs/latest.log`）。功能请求请描述使用场景与收益。

## 许可证

[MIT License](./LICENSE) —— Copyright 2024 Reclizer

## 项目状态

- **当前发布版本**：`2.1.1`（正式版；九平台同步发行——NeoForge 1.21.1 / 26.1.2 / 26.2 + Forge 1.18.2 / 1.20.1 / 26.1.2 / 26.2 + Fabric 1.21.1 / 26.1.2，共享同一 `mod_version`；`fabric_26_1_2` 第九平台随本版首发）
- **上一发布版本**：`2.1.0`（八平台；本版变更详见 [CHANGELOG.md](./CHANGELOG.md)）；后续方向见 [docs/ROADMAP.md](./docs/ROADMAP.md)

<details>
<summary><strong>近期进度</strong>（详见 <a href="./CHANGELOG.md">CHANGELOG.md</a>）</summary>

- **2.1.1**：Trade Up 升级合成、掉落源扩展（`fishing_rate` / `chest_rate`）、KubeJS 事件扩充（`GradeRolledEvent` / `PityTriggerEvent` / `DropRateEvent` / `BoxFishedEvent` / `BoxChestEvent` / `TradeUpAttemptEvent`）、第九平台 `fabric_26_1_2` 首发、库存存储组件 `csgobox:weapon_crate`、`scope` 限域生效与进服自动保存到配置文件、检视页 CS2 化界面批量更新；发布后补存储加固（网格交换与克隆、540 种类上限、重建追踪）、Jade 武器箱 provider 与石斧级采集要求
- **2.1.0**：检视与预览大版本——预览策略链统一（`ItemPreviewStrategies`）、实体预览泛化（八平台）、预览/检视音频两个开放接口、Epic Fight / 拔刀剑 / TACZ 检视扩展、终端机 UI 优化批次、`/csbox nbt look` 三类目标、Box JSON 解析内核下沉 common、20+ 模组联动数据包
- **平台扩张（2.0.4 首发）**：`fabric_1_21_1`（Loom + TaCZ: Refabricated 检视/3D 枪械渲染，JEI/REI/EMI/Jade/WTHIT/Cloth/Mod Menu 全接入）与 `forge_1_18_2`（无 GuiGraphics、GUI 全 PoseStack 重写，TACZ 数据级联动）入树，八平台 CI 全量编译 + 冒烟测试
- **Superb Warfare 联动（2.0.4）**：零依赖命名空间门控，`v1_21_1` / `forge_1_20_1` / `fabric_1_21_1` 对 SBW 枪械改用 FIXED 透视渲染真实 3D 模型，配套 `compat-packs/superb-warfare-pack/`
- **可配置档位 + 玩法字段（2.0.4）**：顶层 `grades` 数组自定义档位（id/name/color/weight/stock，缺省 = 默认 5 档），`keys` 多钥匙 / `wear` 磨损 / `bonus` 单开奖励 / `announce_above` 播报 / 时间窗 / `open_cost` / `pity.first_open` 首开保底 / `negotiation` 谈判参数 / `/csbox upgrade` 箱子升档 / `sound` 自定义音效；五平台 GameTest 套件接入 CI 门禁（`gametest.yml`）
- **2.0.4**：八端首发（`fabric_1_21_1` / `forge_1_18_2`）、Superb Warfare 3D 预览联动、可配置档位与玩法字段一批、五平台 GameTest CI 门禁、1.18.2/1.20.1 时代资源映射修复（共享配方/成就/小屋结构恢复生效）、军火商经济防套利（铁收购锚定 key0 / key1 双输入报价 / 表价对齐）
- **2.0.3**：跨平台一致性收口（批量开箱分片容量与单包物品护栏统一）、`/csbox editor` 内嵌 `config/csbox` 一键导入（`#pack=`）、box-editor 工作区分享 / EV 面板 / 应用到游戏、Cloth Config lambda 专用服务器崩溃修复（issue #2）+ `checkDistSafety` 门禁
- **2.0.2**：终端 `restock_minutes` 移除、批量开箱按剩余额度裁剪、同步包容量护栏、保底进度 UI 可见化、配置未知字段警告 + `format_version`、tooltip 缓存与行数上限
- **2.0.1**：开箱概率进 tooltip、武库商小屋群系接入、`/csbox info` 来源模组统计、compat-packs 官方联动示例、物品注册表与配置解耦（联机修复）、档内物品权重 / count 区间 / `#tag` / 战利品表 / 随机附魔、终端价格表、每箱 icon、库存/折扣、开箱约束（每人上限/冷却/权限）、`/csbox validate` 干跑、schema 校验、boxgen/check-ids 工具脚本、开箱保底（pity）、帮助与教程入口
- **2.0.0**：批量开箱恢复 + UI 打磨（无二次确认、可滚动「显示全部」网格）、终端机谈判会话（随机磨损 + 无耐久物品磨损点数惩罚）、武库商小屋世界生成结构、JEI 开箱概率分类、`blurRadius` 背景模糊
- **1.0.6**：容器化布局、per-item 视觉基线、三档设计 token、动态 box item、教程系统、开箱排行榜、TACZ 检视视口、v26_2 平台扩展
- **mcshared 跨时代源码根**：跨平台逐字节一致、只依赖稳定 MC API 的类下沉 `common/src/main/mcshared/` 直编去重
- **AnimRenderOps 渲染门面**：6 屏 + 3 助手渲染调用全部收口到每平台唯一的 `utils/AnimRenderOps.java`（当前基准 `v1_21_1` 25 个公开 op，按 `public static` 方法计含重载），零原始 draw 调用残留，`v1_21_1` / `v26_1_2` / `v26_2` / `fabric_26_1_2` 签名一致性由 `scripts/check-animops-drift.sh` 守护
- **forge_26_2 追平 2.0.0 线**：以 `forge_26_1_2` 为基准迁移，5 平台 `clean compileJava` 全通过，门禁 7/7 PASS
- **forge_1_20_1 回移**：MC 1.20.1 正式发布线（SRG 重映射、SimpleChannel 网络、NBT 存储、JEI/REI 接入）

</details>

**已禁用范围**（显式延期）：Cloth Config 强依赖回归（保留可选 GUI）、玩家间交易（loot bind-on-open）。

---

<div align="center">

**CS2-Box** · MIT License · 多加载器覆盖 MC 1.20.1 – 26.2

简体中文 · [English](./README.en.md) · [在线配置编辑器](https://wikkd.github.io/CS2-Box/)

</div>
