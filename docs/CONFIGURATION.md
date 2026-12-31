<!-- generated-by: gsd-doc-writer -->
# CS2-Box 配置指南

> CS2-Box 通过 NeoForge 原生 `ModConfigSpec` 持久化 TOML 配置 + `config/csbox/*.json` 文件配置箱子数据。**Cloth Config 可选**：装 Cloth Config（`cloth_config`，客户端）后，模组列表的「Configure」按钮会打开由 `CsboxClothConfigScreen` 生成的 GUI，读写同一份 `ModConfigSpec`/`ForgeConfigSpec` 绑定——**存储仍是 TOML**，无 Cloth 时行为不变（保持纯 TOML 编辑）。

## 1. 配置文件位置

| 环境 | 路径 |
|---|---|
| 客户端 | `config/csgobox.toml` |
| 服务端 | `config/csgobox.toml` |

模组注册一个通用配置文件(`csgobox.toml`),客户端与服务端共用同一份。

## 2. 配置项总览

`CsboxConfig.java` 在九个平台 loader 中定义一致(7 个字段,2 个 TOML 分组)。
自 2.0.0 起仅保留服务端/服主向配置项——音效音量、动画时长/速度、物品名显示、背景样式与模糊半径、调试日志等玩家向/开发向选项已从配置中移除并硬编码为固定默认值(不允许配置)。

### 2.0 GUI 编辑（可选，Cloth Config）

- 客户端安装 **Cloth Config** 后（NeoForge 1.21.1 需 `[15.0,)`、26.1.2/26.2 需 `[26.1,)`/`[26.2,)`，Forge 1.20.1 需 `[11.0,)`），模组列表（Mods）里本模组会出现 **Configure** 按钮，点击进入 `CsboxClothConfigScreen` 生成的配置屏。
- 屏内分 `[general]` / `[advanced]` 两个分组，与下方 TOML 项一一对应；每个控件可编辑、可「恢复默认」。
- 保存时写回同一 `ModConfigSpec`/`ForgeConfigSpec` 并落盘 `config/csgobox.toml`——**存储不变**，与直接编辑 TOML 完全等价。
- 未安装 Cloth Config 时无 Configure 按钮，纯 TOML 编辑流程不变。

### 2.1 `[general]` 通用设置

| 配置项 | 类型 | 默认值 | 范围 | 说明 |
|---|---|---|---|---|
| `globalDropRatePercent` | 整数 | `100` | `0` = 关闭,无上限 | 全局掉落概率百分比 |

### 2.2 `[advanced]` 高级设置

| 配置项 | 类型 | 默认值 | 说明 |
|---|---|---|---|
| `loadDefaultBoxes` | 布尔 | `true` | 启动时自动从 `config/csbox/*.json` 加载箱子定义 |
| `enableAchievements` | 布尔 | `true` | 启用成就系统;关闭时仍累积统计(保留进度) |
| `enableHotReload` | 布尔 | `true` | 监听 `config/csbox/*.json` 文件变化并自动热重载(300ms 防抖) |
| `bulkOpenCount` | 整数 | `0` | 单次批量开箱上限(0 = 无上限),服务端权威截断 |
| `jsonErrorAudience` | 枚举 | `OP_ONLY` | JSON 加载错误提示受众:`OP_ONLY`(仅 OP)/ `EVERYONE`(所有玩家) |
| `damageItemByWear` | 布尔 | `true` | 抽出的物品若有耐久,按磨损值百分比损耗耐久(不会碎裂) |

## 3. 宝箱数据配置(JSON schema)

可通过 `config/csbox/` 目录下的 JSON 文件定义自定义宝箱。**文件名(不含 `.json`)即为箱子 ID**。

### 3.1 顶级字段

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `name` | 字符串 | 是 | 宝箱在界面显示的名称 |
| `type` | 字符串 | 否 | 箱子类型:**`csbox`**(默认,普通宝箱)/ `terminal`(终端机)。v2.0.0 起为唯一判定字段,决定物品注册为 `ItemCsgoBox` 还是 `ItemTerminal` |
| `key` | 字符串 | 仅普通箱 | 所需钥匙物品 ID;`minecraft:air` 免钥匙。**终端机禁止使用 `key` 字段**(严格分离,出现即报 schema 错误) |
| `drop` | 浮点数 | 否 | 默认实体掉落概率(0.0 到 1.0)。**当 `entity` 为纯实体 ID 列表时,本值是每个实体的掉落概率;若 `entity` 用 ID/概率交替数组,本值作为未显式指定概率实体的兜底** |
| `random` | 浮点数组[5] | 否 | 5 个等级权重(grade1 到 grade5 顺序)。**v2.0.1 起全部为 0/负 = 该箱不可开启**（服务端拒开且不消耗钥匙/箱子，`/csbox validate` 会提示） |
| `entity` | 数组 | 否 | 掉落该宝箱的实体 ID 列表(或 ID/概率 交替数组)。玩家自建 `terminal.json` 时可给终端机配置危险生物掉落 |
| `fishing_rate` | 浮点数 | 否 | v2.1.1: 收竿时额外获得该箱子的概率(0.0 到 1.0; 0 或省略 = 不启用)。每箱独立掷骰, 受全服掉率倍率影响; KubeJS 可用 `BoxFishedEvent` 否决或改率 |
| `chest_rate` | 浮点数 | 否 | v2.1.1: 首次开启未开启过的原版随机容器(地牢/村庄箱子、木桶、发射器等)时额外获得该箱子的概率(0.0 到 1.0; 0 或省略 = 不启用)。箱子以掉落物落在容器处; 容器真被打开(填充并清空战利品表)后不再触发, 即防刷闸; 潜行右键不触发; 受全服掉率倍率影响; KubeJS 可用 `BoxChestEvent` 否决或改率 |
| `grade1` ~ `grade5` | 数组 | 否 | 各等级物品清单(industry / consumer / mil_spec / restricted / classified) |
| `enabled` | 布尔 | 否 | v2.0.1：`false` 整箱跳过（不注册、不报错，作者主动停用）。默认 `true` |
| `requires` | 字符串数组 | 否 | v2.0.1：所需模组 id 列表。任一未加载时整箱跳过并报「缺少依赖」错误（联动包防半残箱子） |
| `scope` | 对象 | 否 | v2.1.1：生效范围——`{"only": ["skyblock-1"]}` 白名单 / `{"except": ["test-server"]}` 黑名单；不写 = 所有存档与服务器生效。与当前存档/服务器的标识逐字比较（区分大小写），两者只能写一个、列表不能为空，写错整箱拒载（不会放宽成全部生效）。详见 [3.9](#39-生效范围与存档服务器标识v211) |
| `icon` | 字符串/整数 | 否 | v2.0.1：每箱图标。整数 = CustomModelData（配资源包）；`ns:path` 字符串 = item-model id（26.x 直接渲染；1.21.1 / 1.20.1 记警告跳过） |
| `discount` | 浮点数 | 否 | v2.0.1：终端售价折扣（0..1，如 `0.2` = 8 折）。仅终端机有意义 |
| `stock` | 整数 | 否 | v2.0.1：终端**全局**库存上限（-1 = 无限，默认）。售罄后终端显示空态并拒绝购买。内存态，重启恢复满库存 |
| `max_per_player` | 整数 | 否 | v2.0.1：每人开箱上限（-1 = 无限，默认）。内存态，重启清零；单次/批量均生效，验证通过后才消耗钥匙 |
| `cooldown_seconds` | 整数 | 否 | v2.0.1：每箱开箱冷却（0 = 无，默认） |
| `permission` | 字符串 | 否 | v2.0.1：权限节点。默认放行；整合包通过 `CsgoBox.PERMISSION_GATE` 钩子接入权限后端（如 LuckPerms） |
| `pity` | 对象 | 否 | v2.0.1：保底策略 `{"grade": "classified", "every": 20}`——连续 `every-1` 次未开出目标档（或更高）后，下一次强制从目标档及以上按权重抽取。内存态按「玩家×箱子」计数，重启清零；单开/批量均生效，只有实际发放才推进计数。`grade` 必须是档位 id 之一（legacy 五档 id 或自定义 `grades` 的 id，见 3.7）、`every ≥ 2`，否则静默不生效（校验器会提示）。开箱预览屏会显示「保底：还差 N 次」（v2.0.2 起）。**v2.0.4 新增 `"first_open": true`**：该玩家对本箱的**首次开箱**也强制目标档及以上（内存态，重启清零；单开与批量路径均已覆盖） |
| `format_version` | 整数 | 否 | v2.0.2：配置格式版本标记，可选（缺省视为旧版）；新文件建议写 `2`。运行时校验类型（正整数） |
| `grades` 等玩法字段 | 见 3.7 | 否 | **v2.0.4 一批可选玩法字段与自定义档位**：`sound` / `hide_odds` / `allow_bulk` / `keys` / `wear` / `wear_model`（v2.2.1 CS2 两步磨损模型） / `bonus` / `announce_above` / `available_from` / `available_until` / `open_cost` / `negotiation` / `upgrade` / `grades`（自定义档位，整体替代 `random`+`grade1..5`）——全部不写 = 旧行为，详见 [3.7](#37-玩法字段与自定义档位v204) |

> **文件名校验（v2.0.1）**：文件名（不含 `.json`）即箱子 id，只允许小写字母、数字、
> `_`、`.`、`/`、`-`。非法文件名（空格、大写、中文、`#` 等）直接拒绝加载并提示合法示例。

> **JSON Schema（v2.0.1）**：`docs/box-schema/box.schema.json` 提供完整字段定义
> （含全部新字段），VS Code / IDEA 配置后即可离线补全与校验。运行时仍以 Java 校验器为准。
> **未知字段警告（v2.0.2 起）**：运行时校验器会点名顶层与物品级的未知键（拼写错误、
> 已废弃字段），仅提示不阻断加载——出现该警告时优先检查键名拼写。

> **箱子类型判定（v2.0.0 起）**：`type` 字段是**唯一**判定机制——`"type": "terminal"` 注册为终端机物品（`ItemTerminal`，打开终端谈判屏），`"type": "csbox"` 或省略为普通宝箱。终端机与普通箱**字段严格分离**：终端机不持有 `key` 字段（旧版（v2.0.0 之前）配置里的 `key: "minecraft:air"` 已在升级时自动迁移删除），普通箱的 `key: "minecraft:air"` 仅表示免钥匙、绝不会把宝箱变成终端机。`terminal.json` 缺少 `type` 会被拒绝加载并给出明确报错（防止静默退化成免费开箱）。

> **多终端支持**：终端机与普通宝箱一样，**一个 JSON 文件注册一个物品**——任意文件（如 `terminal2.json`、`armory_shop.json`）只要声明 `"type": "terminal"`，就会注册为对应 id 的终端机（`csgobox:terminal2` 等），拥有自己独立的谈判掉落池，互不干扰。`csgobox:terminal` 本身是**静态注册**的（与 `csgobox:csgo_box` 同机制）：即使 `terminal.json` 不存在，物品也始终存在（打开显示空谈判屏），`terminal.json` 存在时为其提供默认奖池。额外终端机通过 `/give` 或创作模式标签获取；军火商村民交易固定出售 `csgobox:terminal`。完整示例见 `docs/examples/`（`weapon_dealer.json` / `enchant_vendor.json` / `supply_outpost.json`）。

### 3.2 物品对象

```json
{
  "id": "minecraft:diamond",
  "count": 1,
  "components": {
    "minecraft:custom_name": "\"闪亮钻石\""
  }
}
```

- `id`:物品命名空间 ID（与 `tag`/`loot_table` 三选一，只能出现一个）
- `count`:数量(默认 1)；v2.0.1 支持 `[min,max]` 区间（开箱/购买时随机，预览显示下限）
- `weight`(可选, v2.0.1):档内权重(默认 1,越大越常见;`0` 临时禁用该条目,不用删配置)
- `tag`(可选, v2.0.1):**以 `#` 开头**的物品标签引用,如 `"#minecraft:swords"`——加载时展开为当前成员物品,自动跟随整合包增减。不带 `#` 的 `tag` 仍是旧版 NBT 字符串(向后兼容)
- `loot_table`(可选, v2.0.1):战利品表引用,如 `"minecraft:chests/simple_dungeon"`——开箱时服务端掷该表(预览显示桶占位)。可联动任意模组战利品表
- `enchant`(可选, v2.0.1):随机附魔快捷——`true`(任意可附魔随机)或 `{"id": "minecraft:sharpness", "level": [3,5]}`(指定附魔与等级/区间)
- `price` **已移除(v2.0.1 起)**:终端价格不再写在箱子 JSON 里,统一由 `config/csbox/_prices.json` 管理(见 [3.3 价格表](#33-价格表v210-起))。残留的 `price` 字段会作为 schema 错误上报(`/csbox info error`),**但在下次 `/csbox reload`(或热重载/重启)时会自动迁移进价格表并清零该字段**(见「旧版自动迁移」),迁移前该物品没有价格（终端机不售卖、拆解为 0，直到补价）。购买时实际成交价 = 价格表中的价(范围价 = 当次报价随机采样价)+ 磨损惩罚(仅对无耐久条物品,按磨损百分比加价:`ceil(基础价 × 20% × 磨损值)`,满磨损 +20%,向上取整),再叠加箱子 `discount` 折扣
- `components`(可选):Minecraft 1.21+ data components
- 旧版 `tag` 字符串字段**仍可加载**(向后兼容)

> **v2.0.1 完整示例**：见 `compat-packs/apotheosis-pack/gem_crate.json`（`requires`、
> `weight`、`count` 区间、`enchant` 的用法示范）。生成工具 `scripts/boxgen.py`。

### 3.3 价格表(v2.0.1 起)

所有终端机的物品成交价(武库点数)统一放在 **`config/csbox/_prices.json`**。`_`
前缀保证它不会被当成箱子加载(与教程文档同机制)。格式为**物品 id → 固定非负整数
或 `[min, max]` 随机范围**(与 `count` 区间同风格)的扁平对象:

```json
{
  "minecraft:diamond_sword": 1500,
  "minecraft:arrow": [200, 400],
  "tacz:modern_kinetic_gun#tacz:deagle_golden": 30000
}
```

- **范围价随机(v2.0.1)**:值写成 `[min, max]`(闭区间,两元素均为非负整数且
  `min ≤ max`)时,该物品**每次终端机报价从区间内均匀随机取整**——同一件物品不同
  轮次价格会浮动,随机采样在服务端进行(会话创建时与磨损/花纹同一随机源),客户端
  显示与扣账都使用这份采样后的价。范围同样参与箱子 `discount` 折扣(先采样再打折)。
  固定价就是 `[v, v]`,直接写单个整数即可;不想用范围就不写数组,零迁移成本。

- **多档价与限域价(v2.1.1)**：在固定价/范围价之外,值还可以写成
  `{"price": ..., "scope": {...}}` 对象,或由「价格与这种对象」组成的**档位列表**：

  ```json
  {
    "minecraft:diamond_sword": 1500,
    "minecraft:gold_ingot": [60, { "price": 120, "scope": { "only": ["skyblock-1"] } }],
    "minecraft:emerald": { "price": 5, "scope": { "only": ["skyblock-1"] } }
  }
  ```

  取价规则：先取**第一个 `scope` 命中当前存档/服务器**的档；没有命中再取**不带 `scope` 的默认档**；
  都没有 = 该物品未定价(沿用上面的未定价报错)。上例金锭在 `skyblock-1` 取 120、在其它存档/服务器取
  60；绿宝石只在 `skyblock-1` 有价。`scope` 的形状与匹配规则同箱子(见 [3.9](#39-生效范围与存档服务器标识v211))。
  - 两个数字的数组仍是范围价；**含至少一个对象**的数组才是档位列表；
  - 同一键最多一档不带 `scope`(默认价),多写整键作废并在 `/csbox info error` 报错；
  - 对象里只能有 `price`(整数或 `[min, max]`)与 `scope` 两个键；
  - 只含整数与范围的旧价格表无需改动,行为不变。

- **未定价即报错(v2.0.1,无默认价回退)**:箱子物品加载时按物品 id(或 `id#变体`)
  在价格表查价,命中即用;未命中 = **没有价格**——终端机不会报价该物品、拆解台
  回收为 0,且装载器对 id 物品**直接报错拒绝加载该箱子**(必须先在 `_prices.json`
  补价)。`loot_table` 条目没有固定物品 id,是唯一例外:不参与终端机报价(开箱掉落
  正常),加载时只记 warning。
- **变体键**:同一物品 id 但靠 NBT 区分不同价格的物品(TACZ 枪械/弹药),用
  `id#变体` 子键。加载器从物品条目的旧版 `tag` 字符串读取 `GunId` / `AmmoId`
  拼键,例如 `"tacz:modern_kinetic_gun#tacz:ak47"`。查价优先变体键,没有则回退
  纯 id 价(想给整类枪统一价就只写纯 id)。
- **纯全局、无箱子级覆盖**:同一个物品 id(或变体)在所有终端机同价。同 id 带不同
  附魔/组件(如 `minecraft:enchanted_book` 多档附魔书)无法按价格区分,只能取表内
  单值——这是"统一管理"的取舍。
- **完整性**:价格表是作者自维护文件,模组**不会自动生成空表**;唯一的自动写入是
  「旧版自动迁移」把历史 `price` 转进来(见下)。`/csbox validate` 会一并校验
  `_prices.json`(非法键/负值/小数/非数字/范围长度≠2/`min>max` 都报错,报错条目
  被跳过,其余条目照常生效);`/csbox info error` 也能看到价格表诊断。改动后
  `/csbox reload` 或热重载即时生效。
- **旧版自动迁移(v2.0.1 适配)**:每次 `loadAll` / `/csbox reload`(含热重载)前,
  `LegacyPriceMigration` 自动扫描箱子 JSON 里残留的 `price`,把**有效且能定位物品
  id** 的条目转入 `_prices.json`(键 = `id` 或 `id#变体`);同一键多处价格不同时
  **按平均值(四舍五入)迁移**,然后从箱子 JSON 里删除该字段(幂等,下一次不再改写)。
  已经写在 `_prices.json` 里的价格优先,不会被旧配置覆盖。`#tag` 物品标签 /
  `loot_table` 条目与非法价格(负数/小数/非数字)无法自动迁移,保留原位继续报错,
  需手动处理;`_prices.json` 本身损坏时整个迁移停止(不写任何文件),避免丢价格。
- **拆解台计价对齐(v2.0.1)**：武库拆解台对**盖章物品**先按价格表计价——该物品 id
  (或 `id#变体`，TACZ 枪/弹)在 `_prices.json` 有价时，拆解回收 = 表价 × **90%**
  (向上取整，如表价 4500 → 4050、表价 10 → 9)；**范围价每次拆解时先随机采样
  一次再 ×90%**（与购买价同规则、服务端独立采样）。表外(未定价)物品**不可拆解**(产出 0,
  物品留在输入槽)——没有等级价回退。拆解资格不变(仍只收开箱盖章带 `csgobox:grade` 的物品)；`ArmoryRecycleEvent` 仍可
  否决或改价。价格表由 `PriceTableRegistry` 在每次 load/reload 时发布给拆解台。
- IDE 补全与离线校验:`docs/box-schema/prices.schema.json`。

### 3.4 村民动态定价（`_villager_prices.json`）

军火商职业村民的交易价格锚定 **`config/csbox/_prices.json`**（见 3.3），并由
**`config/csbox/_villager_prices.json`** 统一调参。首次启动各平台自动生成默认文件
（`BoxDefaults.writeVillagerPricesIfMissing`，在 `commonSetup` 触发）。

**字段与默认值**

| 字段 | 默认 | 含义 |
|---|---|---|
| `enabled` | `true` | 总开关；`false` 时全部交易回退静态值（见下） |
| `buy_rate` | `0.06` | 矿物→点数收购倍率（表价 × buy_rate；铁另受 key0 平价上限，见定价规则） |
| `sell_markup` | `1.0` | key1 / key2 出售加成（合成成本 × sell_markup） |
| `fluctuation` | `0.10` | 每次刷新重采样幅度（±10%） |
| `key0_price` | `9` | key0 货币锚（9 点 = 1 key0） |
| `key0_fluctuation` | `0.05` | key0 单独波动（±5%） |
| `box_sell_ratio` | `1.0` | 箱子售价 = 内容表价期望值 × 该倍率（1.0 = 零期望利润，防开箱套利；0 = 关闭村民卖箱） |
| `terminal_key_ratio` | `2.0` | terminal 售价 = key0 × 2.0 |
| `pool_enabled` | `true` | 随机矿物收购池开关（见「随机收购池」）；`false` 恢复固定收购列表 |
| `fallbacks` | iron 50 / gold 50 / diamond 200 / emerald 55 / coal 15 / copper_ingot 25 | 价格表缺矿物条目时的兜底表价 |

**定价规则**（每次村民交易刷新在 `±fluctuation` 内重采样，表价是区间时先采样区间再乘）

- 收购：1 铁 / 绿宝石 / 金 / 钻 / 煤 / 铜 → `表价 × buy_rate × (1 ± fluctuation)` 点。绿宝石基价优先取表中
  `minecraft:emerald` 的直接定价，其次 `minecraft:emerald_block ÷ 9`，最后用 `fallbacks`。
  **铁另受 key0 平价上限**：`min(表价 × buy_rate × 波动, floor(key0_price / 3))`。3 铁可直接合成
  1 把 key0，而 key0 售价是固定锚点（默认 9 点）——不设上限的话，把铁的表价抬高（如 500）会让
  「卖铁换点 → 买 key0」远超直接合成（1 铁兑 30 点，3 铁兑 10 把 key0，村民变成印钞机）。
  上限生效时 3 铁恰好兑换 1 把 key0 的点数（零利润）；默认表价 50 下原始值就是 3 点，上限
  不生效、默认数值不变。金 / 钻 / 煤 / 铜不受此上限（没有直通经济的合成路线）：key1 / key2
  售价与收购价随同一价格表浮动，不存在固定锚点可套利；煤 / 铜的兜底基价刻意压在铁以下
  （默认 15 / 25 → 收购 1 / 2 点），不会反向盖过铁。
- key0：`key0_price × (1 ± key0_fluctuation)` 点。
- key1 / key2：按合成成本锚定 `3 × 矿物表价 × sell_markup × (1 ± fluctuation)`；两者都因
  点数堆叠上限 64 拆成「≤64 点 + 整金/整钻」两段（找零矿物数为 0 时按 1 计，保证双输入
  报价不消失；key1 找零金锭，key2 找零钻石）。**注意**：该锚价按表价全额计算，默认表下
  显著高于静态回退价（key1 约 3 倍、key2 约 2.5 倍）——开启动态定价后钥匙按合成成本出售，
  关闭则回退旧静态价，切换开关会改变钥匙性价比，属预期行为；找零向上取整，实际支付可能
  略高于锚价。
- box / terminal：箱子售价见下方「随机箱 / 终端机售卖池」（EV 定价，不走 key0）；终端机仍为
  `key0 × terminal_key_ratio × (1 ± fluctuation)`。
- 防套利（结构性）：铁收购价被钉在 `key0_price / 3` 上限（见上），任何价格表下「矿 → 点 →
  key0」都不会超过用 3 铁直接合成 key0；金 / 钻 / 绿宝石对应的钥匙售价随同一价格表浮动，
  收购与出售同源，不存在固定锚点套利。

**随机收购池（`pool_enabled`，默认开）**

- 收购交易不再是每级固定两条：每个军火商村民按「UUID + 等级」做种子，从该级的矿物池
  确定性抽取若干收购位——L1 抽 2 of {煤, 铜, 铁, 绿宝石, 金}；L2 抽 1 of {铁, 绿宝石, 金}
  附带 8 点 → 箱子；L3 抽 1 of {金, 钻} 附带 9 点 → key0；L4 不变（key1 + 终端机，无收购位）；
  L5 抽 1 of {铁, 绿宝石, 金, 钻} 附带 key2 报价。**出售类交易（箱子 / key0 / key1 / 终端机 /
  key2）不进池**，每个村民必定提供——随机只发生在「收什么矿物」上。
- 选择对同一村民稳定（同一等级下重开世界 / 重进服务器不变），升级到下一级时重掷；
  与原版「报价只在生成 / 升级时构建」的语义一致。不同村民、不同等级的组合互不相同。
- 机制上依赖原版的抽取规则：每级升级时原版把该级报价数组洗牌后最多填 2 个报价位，
  **null 报价不占位**——未抽中的矿物在旧平台返回 null 报价、在 26.x 经
  `merchant_predicate` 判 false 被丢弃，报价位由抽中的矿物 + 出售交易填满，每级
  报价数与池化前一致（2 / 2 / 2 / 2 / 2）。
- `pool_enabled=false`：门控直接把「池化前的固定矿物」报为活跃（L1 铁+绿宝石、L2 金、
  L3 钻、L4 / L5 无），九平台精确还原 2.0.x 的固定收购列表，无需改代码路径。
- 既有村民不受影响：报价只在其升级 / 重载时按新池重建。

**随机箱 / 终端机售卖池（读 `config/csbox/`，新箱自动上架）**

- 村民卖的不是通用固定物品，而是从**服务端实时加载的箱子注册表**里选：L2 卖箱子
  （`type: "csbox"` 定义池），L4 卖终端机（`type: "terminal"` 定义池）——新加的箱子 / 终端机
  配置自动进入对应池，无需任何额外配置。每个村民按「UUID 哈希」**确定性选定一台**：
  种子不含等级，**已解锁开卖的箱子在升级 / 重载 / 重进服务器后不变**；新箱加入只会让
  哈希竞争胜出的个别村民换卖新箱。
- 池成员资格：`enabled` 且 `requires` 满足；价格可忠实计算的箱子才上架——内容里有
  `loot_table` 条目或随机附魔（`item_spec` 的 `l` / `e` 标记）的箱子**不进池**（无法按表价
  定期望）。没有任何可卖箱子时该交易**直接不出现**（顺带修掉 2.0.0 起「8 点卖空箱」的
  漏洞——通用 `csgo_box` 无组件时绑定的是空箱）。
- **箱子定价**：内容表价期望值 = Σ 档位概率 × 物品权重 × 数量区间中值 × 表价区间中值
  （与 tooltip / JEI / 编辑器 EV 面板同一套 odds 来源），再乘 `box_sell_ratio`（默认 1.0 =
  零期望利润，买箱开箱不可能套利村民）。全部用中值、不采样，保证同一村民多次求值
  结果一致。
- **支付**：价格 ≤ 64 点单输入；超出部分按 key1 / key2 惯例找零金锭（金基价取表价中值），
  找零超过一组金锭的箱子不进池。26.x 的 datapack 无法表达「可选第二输入」，因此 JSON
  挂两笔变体交易（`box_sell` 单输入 / `box_sell_change` 带金锭找零），各自用 0 计数自我
  淘汰——每村民仍只见一笔箱子交易。
- **终端机定价**：维持 `key0 × terminal_key_ratio`（终端机是商店门面而非价值储存——其内容
  本就按表价零利润出售），随机只决定卖哪台。
- 既有村民同样不受影响：售卖报价在其升级 / 重载时按当时注册表重建。

**收购交易的定位（与拆解台 / 直接合成的层级）**

同一件矿物有三条出口，回报差是刻意设计的层级：**拆解台**回收开箱获得的**盖章**矿物
（带 `csgobox:grade`），按表价 **90%** 计（见 3.3）——模组经济内物品的主变现渠道，但只收
盖章物品；**村民收购**收**未盖章的散矿**（挖矿所得），按表价 **6%** 兜底——定位是零散变现
与快速小额兑换，不是矿物的定价变现渠道；**直接合成**永远最优（3 铁 = 1 key0、3 金 = 1 key1、
3 钻 = 1 key2），铁的收购上限正是按这条合成平价钉住的。想让某种矿物「值钱」，应把它写入
`_prices.json`、让玩家从箱子里开出盖章件后走拆解台回收，而不是调高 `buy_rate`（那只会打开
印钞口——上限外的矿物每多收 1 点都是净增发）。

**平台实现差异**

- **1.20.1 / 1.21.1**：`VillagerTrades` 代码注册，每次交易刷新调用 common
  `VillagerPricing.quote` 现场报价。
- **26.x（v26_1_2 / v26_2 / forge_26_1_2 / forge_26_2）**：交易仍由 datapack
  `trade_set` + `villager_trade` JSON 定义（`common/src/main/resources/data/csgobox/villager_trade/arms_dealer/**`），
  价格字段引用自定义 loot `NumberProvider` `csgobox:arms_dealer_price`（注册于
  `loot_number_provider_type`，平台类 `ArmsDealerPriceProvider`）：
  - 收购端（矿→点）：`gives.count` 固定，用 `minecraft:set_count` loot function 动态改写点数；
    每级的 `trade_set` 列出该级完整矿物池，收购交易另挂
    `merchant_predicate: {condition: "csgobox:pool_member", mineral: "minecraft:…"}`
    （自定义 loot condition，注册于 `loot_condition_type`，平台类 `ArmsDealerPoolCondition`）
    实现「随机收购池」的门控（见上）；
  - 出售端（点→key / box / terminal）：`wants.count` / `additional_wants.count` 直接引用 provider；
    箱子 / 终端机交易另挂 `csgobox:villager_box` loot function（注册于 `loot_function_type`，
    平台类 `ArmsDealerBoxFunction`）改写交易物品为该村民的注册表选定箱，成本侧用
    `csgobox:arms_dealer_box_price` provider（平台类 `ArmsDealerBoxPriceProvider`，
    `part`: `cheap_points` / `change_points` / `change_gold`）按 EV 定价并做双变体自我淘汰；
  - 每个 JSON 条目携带 `quote_field`（`iron` / `emerald` / `gold` / `diamond` / `coal` /
    `copper` / `key0` / `key1_points` / `key1_gold` / `key2_points` / `key2_diamonds` /
    `terminal`）与 `fallback`（= 原静态值）。

**行为**

- 波动频率：村民生成 / 升级 / 数据包重载时重采样（与旧平台 `updateTrades` 时机一致）；
  `restock` 只重置次数不重定价（原版机制）。波动幅度受整数舍入限制：基数小的交易在默认
  参数下实际不波动（铁 / 金恒 3 点、key0 恒 9 点），可见波动出现在钻（11~13）、
  终端（16~20）等基数较大的交易上；箱子售价为 EV 定价，不随 `fluctuation` 波动（见上）。
- `enabled=false` 或配置缺失：26.x 回退 JSON 内 `fallback`（3 / 3 / 3 / 12 / 1 / 2 / 9 /
  24+1 金 / 18 / 45+1 钻），1.20.1 / 1.21.1 回退等价静态值——平台间数值对齐，且收购端
  静态值与动态默认一致（切换开关不跳价；仅 key1 / key2 因锚价口径不同会在开关间变化）。
  箱子 / 终端机售卖不受此开关影响：它们由注册表与 `box_sell_ratio` 驱动，无配置即不出现。
- 配置为懒加载缓存：改动 `_villager_prices.json` 后**重启生效**（26.x 与旧平台一致，未做热重载）。

### 3.5 默认文件生成

首次启动时 `BoxJsonLoader.loadAll()` 会保证 `config/csbox/` 目录存在，并：

- **不生成任何箱子默认配置（含终端机）**：2.0.0 起终端机也出厂即**空箱**——`terminal.json` 不再自动生成，终端机与默认箱行为一致（打开为空谈判屏，不绑定奖池）。旧版（无 `type` 且带遗留 `key`）的 `terminal.json` 会自动迁移；空文件视为合法未配置状态；损坏文件**保留原位**（让 `/csbox info error` 持续报告）并另存 `terminal.json.corrupt-<时间戳>` 备份副本（v2.0.1 行为，此前是移出加载路径）。
- **教程不再本地生成**：教程文档只提供在线版——`/csbox help` 的"在线教程"链接与模组详情页"Website（地球）"按钮（`displayURL`）均指向 Gitee 在线教程目录（`gitee.com/hou-xiangling/CS2-Box/docs/tutorials/`）；本地 `config/csbox/` 只放箱子 JSON 与 `_prices.json`（历史版本落盘的 `_tutorial_v*.md` 不再清理，可手动删除）。

**普通箱子同样没有内置默认配置**：`weapon_supply_box.json` 等普通箱文件需要由玩家/服主自行创建（或从教程文档中复制示例），创建后才会出现在创造物品栏。

### 3.6 五个等级命名

| 等级 ID | 显示名 |
|---|---|
| `consumer` | 消费级(灰) |
| `industrial` | 工业级(浅蓝) |
| `mil_spec` | 军规级(蓝) |
| `restricted` | 受限级(紫) |
| `classified` | 保密级(粉/红) |

> **自定义档位（v2.0.4）**：上表是**缺省**五档的 id 与显示名。配置顶层 `grades` 数组后档位整体自定义（id / 名称 / 颜色 / 权重 / 限量，最多 64 档），`pity.grade` 与 `announce_above` 引用自定义档位 id——详见 [3.7](#37-玩法字段与自定义档位v204)。

### 3.7 玩法字段与自定义档位(v2.0.4)

> 本节字段**全部可选**：不写 = 旧行为。字段定义以 `docs/box-schema/box.schema.json` 为权威（IDE 补全同源）；运行时以 Java 校验器为准。

**自定义档位 `grades`**（顶层字段，低→高排列）：

```json
{
  "grades": [
    { "id": "scrap",   "name": "废料", "color": "#888888", "weight": 100,
      "items": [ { "id": "minecraft:iron_nugget", "count": [2, 5] } ] },
    { "id": "standard", "name": "制式", "weight": 20,
      "items": [ { "id": "minecraft:iron_ingot" } ] },
    { "id": "premium",  "name": "旗舰", "color": "#FF5555", "weight": 1, "stock": 5,
      "items": [ { "id": "minecraft:netherite_ingot", "count": [1, 2] } ] }
  ]
}
```

- 出现 `grades` 时**整体替代** `random` + `grade1..5`（这两组键被忽略，校验器会点名残留）；缺省 `grades` = 默认 5 档，legacy 行为完全不变
- 1..64 档。每档 `id`（必填、唯一，`pity.grade` 与 `announce_above` 引用它）+ 可选 `name`（默认 = id）/ `color`（`#RRGGBB`，默认白色）/ `weight`（默认 1；**显式 0 = 该档永不出现**，占位显示 0%）/ `stock`（该档限量，内存态，重启回满）
- 等级按位置推导（排最后的为最高档），协议零改动——tooltip 概率行、开箱动画档位色与 JEI/REI/EMI 概率分类自动跟随自定义档位
- `weight` 显式 0 语义修复（v2.0.4）：旧版会把显式 0 静默回填默认权重（`[100,0,0,0,0]` 实际按 `[100,125,25,6,4]` 滚动），现在写 0 就真的不出

**玩法字段**（普通箱除注明外均生效）：

| 字段 | 类型 | 说明 |
|---|---|---|
| `sound` | 字符串 | 自定义开箱音效事件 id（如 `minecraft:block.note_block.pling`），替代默认开箱音；未知 id 播放时回退默认音 |
| `hide_odds` | 布尔 | `true` 隐藏全部概率行（tooltip / JEI / REI / EMI）——盲盒模式 |
| `allow_bulk` | 布尔 | `false` 禁用本箱批量开箱（Shift+右键） |
| `keys` | 字符串数组 | **附加**可接受钥匙 id（与 `key` 并列 any-of，列表内任一匹配即可开；最多 8 个） |
| `wear` | 数组[2] | `[min, max]` 磨损区间（0..1，默认 [0,1]）——掉落耐久物品按区间扣损 |
| `wear_model` | 字符串 | **v2.2.1**：磨损掷取模型。`"cs2"` = 两步 CS2 模型（按 CSFloat 2020 实测的原始档位权重 3/24/33/24/16 抽档 + 档位空隙，档内均匀后线性压缩进 `wear` 区间——全区间箱子的档位概率与 CS2 一致，而非均匀模型的 7/8/23/7/55）；`"uniform"` / `"legacy"` / 不写（默认）= 单次均匀掷取（旧行为）。未知值警告并回退 uniform |
| `bonus` | 对象 | `{ "chance": 0.1, "mode": "double" }`：单开按几率触发奖励——`double` = 奖品双倍发放，`box` = 额外发放一个同 id 箱子 |
| `announce_above` | 字符串 | 档位 id 或 1-based 等级号；开出达到该档的物品时**全服播报** |
| `available_from` / `available_until` | 字符串 | ISO-8601 时间窗（如 `"2026-12-24T00:00:00Z"`）；窗外拒绝开箱——活动箱 / 限时上架 |
| `open_cost` | 整数 | 每次开箱额外消耗的武库点数（创造模式豁免） |
| `negotiation` | 对象 | **仅终端机**：`rounds`（1..5，默认 5）/ `timeout_minutes`（默认 180）/ `price_bias`（报价偏置 -0.9..9.0：0 = 表价，-0.5 = 半价，1 = 双倍）。服务端权威，零网络改动 |
| `upgrade` | 对象 | `{ "target": "csgobox:premium_box", "consume": 3 }`：启用 `/csbox upgrade`——手持本箱消耗 `consume` 个升档为 `target` 箱（`target` 必须是已加载定义；**全员可用，无需 OP**） |

`pity` 与自定义档位组合示例：`"pity": { "grade": "premium", "every": 20, "first_open": true }`——`grade` 引用 `grades` 中的 id，`first_open` 让该玩家的首次开箱同样保底。

### 3.8 检视描述文字（`config/csbox/text/*.json`，v2.2 新增）

检视/浏览页模型下方的左对齐描述文字块（CS2 检视页描述段落形态）。该文件夹为可选命名空间：
缺失 = 不显示任何自定义行（物品自带 lore 仍按白行显示）。`_` 开头的文件跳过。

```json
{
  "priority": 0,
  "styles": {
    "blue":   { "color": "#8CA3B8" },
    "orange": { "color": "#DB8845", "bold": true }
  },
  "blocks": [
    {
      "when": { "items": ["tacz:modern_kinetic_gun"], "boxes": ["hands_terminal"], "grades": [4] },
      "base": "blue",
      "lines": [
        "该物品具有 StatTrak™ 技术，在其所有者装备时能跟踪若干统计数据。",
        { "style": "orange", "text": "StatTrak™ 已认证杀敌数：474" },
        { "text": "非常好用，但价格昂贵，德国制造的 MP7 微型冲锋枪非常适合高强度的近距离作战。" }
      ]
    }
  ]
}
```

字段说明：

- `priority`（可选，默认 0）：级联顺序，同分按文件名字典序；**样式类与命中块都按「低优先级在前、
  高优先级在后」处理**——后者覆盖同名样式类，命中行按序拼接在后。
- `styles`（可选）：样式类定义。属性 = `color`（`"#RRGGBB"` 或 `"#AARRGGBB"`，**类必填**）、
  `bold` / `italic`（布尔）、`scale`（行内字号倍率，0.5–2.0，检视页基准 0.8）。
  内置 `white` / `blue` / `orange` 三类可直接引用且可覆写。
- `blocks[].when`（可选）：结构化匹配器，三维全部可选（缺省 = 任意）。
  `items` 支持注册 id（`"tacz:modern_kinetic_gun"`）与原版标签（`"#c:ingots"`）；
  `boxes` 为箱 id（与文件名同名，如 `"hands_terminal"`）；`grades` 为档位序号（0 起，与箱配置一致）。
  **不写 `boxes` 的块在无来源箱上下文的右键检视同样命中。**
- `blocks[].base`（可选）：本块各行的缺省样式类名。
- `blocks[].lines[]`：行列表。裸字符串 = 白行；对象形态 `{ "text": ..., "style": "类名",
  "color"/"bold"/"italic"/"scale": 内联覆写 }`（内联属性压在类之上）。

行为与限制：

- 命中的块按级联顺序**拼接**显示，物品原版 lore 行作为白色风味行并入块尾；
- 行超宽按样式字号自动折行；总行数超出文字带高度时滚轮滚动（右缘显示滚动条）；
- 上限护栏：单文件 ≤200 块、单块 ≤64 行、单行 ≤512 字符（超限截断或整文件拒绝，见日志）；
- 未知字段警告忽略；形状错误**整文件拒绝**并记入 `/csbox info error`；
- 服务端权威：文字块随配置同步下发（专用服客户端无需配置文件夹），`/csbox reload` 与热重载即时生效。

### 3.9 生效范围与存档/服务器标识(v2.1.1)

箱子和价格可以只在**特定存档或服务器**生效,判断依据是「标识」。旧配置不含这些字段,无需改动,行为与之前完全一致。

**标识键**——当前存档/服务器同时持有以下几项:

| 来源 | 说明 |
|---|---|
| `config/csbox/_server.json` 的 `id` | 显式指定,如 `{"id": "skyblock-1"}`（样例 `docs/examples/_server.json`）；文件不存在时没有这一项 |
| 世界文件夹名 | 单人 = `saves/` 下该存档的文件夹名；专服 = `server.properties` 的 `level-name`（默认 `world`） |
| 存档显示名 | 仅单人存档：存档列表里显示的名字 |

`/csbox scope`（权限等级 2）列出当前全部标识,照抄进配置即可。没有 `_server.json` 时,进服保存配置(见下)使用世界文件夹名作为标记。

**生效规则**

- `scope` 不写(或为 `null`)= 所有存档与服务器生效；
- `"only"`：命中列表中**任意一个**标识即生效；`"except"`：命中任意一个即**不**生效；
- 两者只能写一个；列表 1 到 64 项,每项是非空字符串且不超过 128 字符(比较前去掉首尾空白,区分大小写)；
- 写坏的 `scope`(同时写、都不写、空列表、不是对象等)**整箱拒载**并报错——损坏的限制不会放宽成「全部生效」；
- 价格条目的 `scope` 形状相同；写坏的条目按键跳过,价格表其余条目照常生效；
- 不在生效范围的箱子**静默跳过**：不注册、不报错,也不产生「未定价 / 缺模组」噪音；`/csbox validate <箱子>` 会提示本存档/服务器不在其生效范围；
- 修改 `_server.json`、箱子的 `scope` 或价格档位后 `/csbox reload`(或热重载)即时生效；切换存档/服务器会按新标识重新判定。

**进服自动保存配置(专用服务器)**

玩家进入专用服务器时,服务器把**当前生效的箱子配置文件**和 `_prices.json` 原文发给加入的玩家,客户端把它们保存进自己的 `config/csbox/`,并统一打上该服务器的范围:

- 保存下来的箱子文件一律写成 `"scope": {"only": ["<服务器标识>"]}`,服务器原文件带不带范围都一样；
- 价格表只补本地**没有**的键,每一档都改写成 `{"price": ..., "scope": {"only": ["<服务器标识>"]}}`；
- 因此这些文件在玩家自己的存档和其它服务器上**不生效**,只有标识相同的存档/服务器才会用到；
- 玩家自己写的同名箱子文件、已有的价格键**永不覆盖**；能刷新的只有以前保存过、且玩家没有改过范围的副本(登记在 `config/csbox/_pulled.json`)；
- 确实写入了文件或价格时,聊天栏提示一次；没有变化(再次进入同一服务器)不提示、不写盘；
- 单人存档与局域网主机不发送(本机文件就是服务器文件),局域网客人不会自动保存；
- 服务器没有配置 `_server.json` 时标记是世界文件夹名(多为 `world`)——玩家本机若有同名文件夹的存档会用到这些副本,**建议服务器配置 id**；
- 两个服务器有同名箱子文件时,玩家本地只保留先进去的那个服务器的版本；
- 该行为没有开关；玩家不想保留时,直接删除对应的箱子文件、价格键和 `_pulled.json` 里的登记即可。

## 4. 配置重载行为

**TOML 配置(`config/csgobox.toml`)重载**:

- 游戏中 `/reload` 命令可触发 `ModConfigEvent.Reloading`,日志记录
- 重启游戏也可应用新值

**箱子 JSON(`config/csbox/*.json`)重载**:

- `/csbox reload` 立即重新加载
- `enableHotReload`（默认开启）开启时，`config/csbox/*.json` 文件变化会自动热重载（300ms 防抖）

**检视文字(`config/csbox/text/*.json`)重载**:

- 与箱子 JSON 同步：`/csbox reload` 与热重载都会重扫 `text/` 文件夹并广播到所有在线客户端- **价格表随箱重载**：`/csbox reload` 与热重载会同时重读 `config/csbox/_prices.json`。
  加载缓存按「箱子文件内容 + 价格表内容」双重 hash 判定，价格表一改，所有箱子定义
  即时按新价重算（箱子文件本身未改也会失效重载）。
- 现有 JSON 文件**不会被覆盖**(只读)
- **`/csbox validate [box]`（v2.0.1）**：干跑校验——解析指定箱子（或全部）**不注册、不进缓存**，
  只报告「能否加载」与诊断；作者可循环「改→验→改」而不影响线上状态。校验结果不污染
  `/csbox info error` 列表。
- **加载诊断（v2.0.1 增强）**：`/csbox info error` 现在还会报告「空档位」（某档 0 个有效物品，
  warning 级）、「缺模组 id」（unknown item id 提示是模组未装还是拼写错）、「非法文件名」。
- **损坏文件**：语法损坏的 JSON 与损坏的 `terminal.json` 都**保留原位**并记录错误
  （/csbox reload 后仍持续报告，直到作者修复或删除）；`terminal.json` 另存
  `terminal.json.corrupt-<时间戳>` 备份副本。

## 5. 运行时一致性

- **`CONFIG` 是 `public static final`**,永不为 null。**删除所有 `CONFIG != null` 守卫检查**——这是 v1.0.5 修复的关键 bug
- 调用方通过 `CsgoBox.CONFIG.<fieldName>()` 访问(扁平化访问,不是 `CONFIG.section.fieldName`)
- Java 端通过 `CsboxConfig` 构造器中的 `builder.define*().get()` 内联求值,不再有 `init()` 延迟填充(那也是 v1.0.5 修复点)
- **Cloth Config 仅为可选 GUI**：配置屏通过公开的 `set*` 写回 `ModConfigSpec`/`ForgeConfigSpec` 的 `ConfigValue`（再 `CONFIG_SPEC.save()`），不迁移存储、不引入第二份配置

## 6. 配置开关与运行时一致性

- `enableAchievements=false` 关闭成就弹窗与 toast,但 `Stats.CUSTOM` 仍累积,重新开启后即恢复触发
- `loadDefaultBoxes=false` 可阻止自动加载 `config/csbox/*.json`,适合纯数据包驱动的服务端

修改这些开关并 `/reload` 即可生效;JSON 改动执行 `/csbox reload`（或热重载）即可生效。

## 7. 箱子与物品注册表（联机注意，v2.0.1）

**箱子是数据，不是物品 id。** 2.0.1 起物品注册表是**编译期常量**，不再随 `config/csbox/` 变化：

- 随模组发布的 5 个默认箱子 id（`ammo_crate` / `attachment_crate` / `gun_crate` /
  `normal_crate` / `tacz_terminal`）固定注册；其余箱子（包括你自建的文件名）统一使用通用物品
  `csgobox:csgo_box`，`"type": "terminal"` 的箱子使用 `csgobox:terminal`。
- 箱子身份存在物品的 `csgobox:box_id` 标签（1.21+ 为数据组件）里；箱子定义来自服务端同步的
  `BoxRegistry`（玩家登录时 `PacketSyncBoxDefinitions` 全量下发）。界面类型（普通箱 / 终端机）
  也按定义分派，与"物品叫什么"无关。
- **获得箱子**：`/csbox give <玩家> <箱子id> [数量]`（权限等级 2，创造模式物品栏也可直接取用）。
  旧写法 `/give @p csgobox:<自建名字>` 对自建箱子不再有效；5 个默认 id 仍可直接 `/give`。
- **联机**：客户端与服务端的 `config/csbox/` **不再需要保持一致**（多客户端以服务端下发为准）。
  这正是 2.0.1 修复的事故：以前每个箱子各占一个物品 id，两侧配置不同（或 `requires` 门控的
  可选模组只装在一侧）就会让物品注册表分叉，连接被以「Failed to synchronize registry data
  from server / 模组版本不匹配」拒绝——而两侧版本号显示完全相同，极易误判。联机只需保证
  **模组版本一致**。
- **进服自动保存（v2.1.1）**：专服在玩家加入时下发当前生效的箱子配置与价格表，客户端保存一份
  带该服范围的副本（不覆盖玩家自己的文件），见 [3.9](#39-生效范围与存档服务器标识v211)。
- **升级提示**：用户自建箱子的旧物品 id 在升级后失效，世界中已有的旧物品需用 `/csbox give`
  重新发放；随模组发布的默认箱子物品不受影响（无 `box_id` 标签时以物品注册 id 兜底为箱子 id）。
