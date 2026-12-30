# RFC：稀有度映射协议（跨模组品级）

> 状态：**已落地（协议 + 映射表 + 九平台接线）**。核心事实来自深度研究（2026-09）：
> - Apotheosis 26.1 已组件化：`AffixHelper.setRarity` + `apotheosis:rarity` 组件，
>   稀有度由数据驱动动态注册表 `RarityRegistry` 管理（common/uncommon/rare/epic/mythic）。
> - 原版 1.20.5+ 有 `minecraft:rarity` 组件（决定名字颜色）；1.20.1 只有 Item 级枚举。
> - **无现成「A 品级→B 品级」协议**，需自建。
>
> 落地范围：语义载体、`config/csbox/rarity_map.json` 解析/校验/热重载、旧档迁移、
> 九平台等级盖章出口、原版 `minecraft:rarity` 目标翻译、JUnit 测试。Apotheosis 弱依赖
> 留作后续兼容桥（见 §5 决策）。

## 1. 问题

CS2-Box 有 5 档稀有度（consumer → classified，权重驱动）。玩家开出的物品目前只带
`csgobox:grade`（1..5 整数，供拆解计价）。其它模组（Apotheosis 词缀、Iron's Spells 卷轴、
原版 1.20.5+ rarity）各有自己的品级体系，互不认识。目标：**开出的物品带上一个
「语义级稀有度」，可被目标模组读取 / 消费**。

## 2. 已落地协议

### 2.1 语义载体

- 1.20.5+ 七平台组件 `csgobox:rarity`（String：`consumer/industrial/mil_spec/restricted/classified`），
  与现有 `GRADE` 组件并列（冗余写，便于外部只读）；`ItemCsgoBox.setGrade` 是唯一等级盖章出口，
  同时写 `GRADE` + `RARITY` + 可选原版 `DataComponents.RARITY`。
- 1.20.1 / 1.18.2 回退写 ItemStack tag `csgobox:rarity`（NBT key 与组件 id 同名，复用现有
  `GRADE` tag 先例）；`TAG_RARITY` 常量对外可见。
- 旧档迁移：`ItemCsgoBox.ensureRarity(stack)` 幂等补写（有 `GRADE` 无 `RARITY` 时按等级补），
  在回收机输入槽 tick 与升级配方读取处调用；`getSemanticRarity(stack)` 缺组件时也按等级推导但不写盘。
- `RarityProtocol.semanticForGrade(1..5)` 固定映射五档；自定义档位经
  `semanticForLevel(level, tierCount)` 均匀铺到五语义级（最稀有档永远是 `classified`）。

### 2.2 映射表（数据驱动）

`config/csbox/rarity_map.json`（每次 `BoxJsonCore.loadAll` / `reloadPreserving` 自动重读，
`/csbox reload` 与文件监听即生效）：

```json
{
  "defaults": { "color": { "consumer": "0xAAAAAA", "classified": "0xFFAA00" } },
  "targets": {
    "apotheosis": { "classified": "apotheosis:mythic", "restricted": "apotheosis:epic", "mil_spec": "apotheosis:rare" },
    "vanilla":    { "classified": "epic", "restricted": "rare", "mil_spec": "uncommon" }
  }
}
```

- **默认文件**：首次缺失时写入 `{\n  "targets": {}\n}\n`；默认无映射只写语义，不做跨模组翻译。
- **容错**：结构错误（非对象、target 名不合 `[a-z0-9_.-]+`、值非字符串/非法 id、颜色格式错）
  整文件拒绝并保留上一次已发布的映射（错误进 `/csbox validate` 诊断）；未知根键/默认键/
  未知语义键只产生 warning 并忽略，前向兼容。
- **不编造**：缺目标模组或目标等级未显式配置 → `resolve(...)` 返回 `null`，原版组件不写。
- `defaults.color` 仅保留为表现层元数据，不覆盖现有 `nameColor` 注入（语义 vs 表现分离）。
- 目标值格式：`ns:path` 或枚举名 `[a-z0-9_.-/:]+`；颜色 `0xRRGGBB` / `#RRGGBB`。
- `rarity_map.json` 不计入箱子配置扫描（`forEachBoxJson` 跳过），不会被当成箱子解析。

### 2.3 写入方与目标翻译

- 服务端开箱生成点（`BoxOpenExecutor`/`OpenService`）、终端购买（`PacketTerminalBuy`/
  `TerminalBuyService`）、升级配方（`TradeUpRecipe`）统一走 `ItemCsgoBox.setGrade`。
- 内置目标 `vanilla`：`setGrade`/`ensureRarity` 读取 `RarityMapRegistry.resolveForGrade("vanilla", grade)`，
  命中时写原版 `DataComponents.RARITY`（`Rarity.valueOf` 大小写不敏感；非法值静默忽略，
  语义组件仍生效）。1.20.1/1.18.2 无原版组件，仅写语义 tag（原版只有 Item 级枚举，不能按栈改）。
- 客户端只读；`RarityMapRegistry` 默认 `EMPTY`，平台盖章辅助在未加载配置时仍写语义组件。
- 外部模组读取：`ItemCsgoBox.getSemanticRarity(stack)`（含旧档推导）或直接读组件/tag
  `csgobox:rarity`；common `RarityMapRegistry.resolve(target, semanticKey)` 供平台侧映射查询。
  命名为 `getSemanticRarity` 而非 `getRarity`：1.18.2/1.20.1 原版 `Item.getRarity(ItemStack)`
  是返回 `Rarity` 的静态方法，九平台统一避开该签名以免静态隐藏冲突。

### 2.4 语义 vs 表现

- `csgobox:rarity` 是**语义层**；名字颜色是**表现层**（现有 `nameColor` 注入 style）。
- 协议只写语义，颜色不双源——避免两套颜色打架。

## 3. 九平台同步

| 平台 | 语义载体 | 原版 `DataComponents.RARITY` | 盖章出口 | 旧档迁移 |
|---|---|---|---|---|
| `v1_21_1` / `fabric_1_21_1` | `csgobox:rarity` 组件 | ✅ | `ItemCsgoBox.setGrade` | ✅ 回收机 tick + 升级配方 |
| `forge_1_20_1` / `forge_1_18_2` | NBT tag `csgobox:rarity` | —（无组件） | `ItemCsgoBox.setGrade` | ✅ 回收机 tick + 升级配方 |
| `v26_1_2` / `v26_2` / `forge_26_1_2` / `forge_26_2` / `fabric_26_1_2` | `csgobox:rarity` 组件 | ✅ | `ItemCsgoBox.setGrade` | ✅ 回收机 tick + 升级配方 |

- 组件注册：NeoForge/Forge 经各自 `BOX_DATA_COMPONENTS` / `BusGroup`；Fabric 经
  `registerDataComponent` 并在 `registerDataComponents()` 中 eager `.get()`。
- `BoxJsonCore.loadRarityMap` 挂在 common 加载/重载链，九平台零额外接线；诊断经
  `recordLoadError`/`recordLoadWarning` 进现有校验报告。
- 测试：`common/src/test/java/com/reclizer/csgobox/rarity/RarityProtocolTest.java`
  （等级映射、自定义档位、未知语义、映射解析、结构错误、未知键警告、默认写入/坏文件、Registry 发布）。

## 4. 风险

- Apotheosis rarity 是动态注册表，reload 后 `DynamicHolder` 可能 unbound → 弱依赖需容错。
- 双写横跨九平台，测试矩阵大（`GRADE`/`CUSTOM_DATA` 先例可复用）。
- 1.20.1/1.18.2 原版无 `DataComponents`，`minecraft:rarity` 不可按栈写，目标翻译只能留给
  外部模组/兼容包读取语义 tag。
- 目标模组更新导致映射 id 失效时，`vanilla` 目标静默忽略；其它目标由读取方自行兜底。

## 5. 评审问题决策（2026-12-29 定案）

1. **语义载体**：选组件/tag `csgobox:rarity` 独立语义层，不直接写目标模组组件（避免强耦合与
   动态注册表 unbound 风险）；目标翻译只做已实现且可安全写入的 `vanilla`，其余经映射表数据驱动。
2. **映射表位置**：放 `config/csbox/rarity_map.json`（服务端权威、可热重载；datapack 方案本期不做）。
3. **Apotheosis 弱依赖**：本期不直接接 `AffixHelper.setRarity`；先交付语义组件 + 映射表 +
   原版目标，`targets.apotheosis` 列可预配置，后续兼容桥（compileOnly + isLoaded + 反射兜底）
   另行实现。
4. **compat-packs**：兼容包箱子无需显式声明映射；语义级由箱子档位决定，目标映射全局查表
   （避免每箱重复配置）。
5. **旧档迁移**：幂等补写而非强制重写全部存档；仅在实际读取/回收/升级路径按需补。
