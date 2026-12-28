# CS2-Box 事件系统 & KubeJS 兼容

## 概述

CS2-Box 通过各平台事件总线（NeoForge `NeoForge.EVENT_BUS`、Forge `MinecraftForge.EVENT_BUS` / 26.x 新 `EventBus` 接口、Fabric 模组内 `CsgoBus`）暴露开箱 / 终端 / 回收 / 掉落源 / 升级合成事件，无需任何额外依赖。
当服务器安装了 KubeJS 时，整合包作者可以直接在 JavaScript 脚本中监听这些事件。

> **KubeJS 不是 CS2-Box 的前置模组。** 无论是否安装 KubeJS，CS2-Box 均正常运行。

**事件一览**：

| 事件 | 时机 | 可取消 | 作用 |
|------|------|--------|------|
| `BoxOpeningEvent` | RNG 之前、消耗之前 | ✅ | 拒绝/放行开箱（权限、任务、活动门槛） |
| `BoxOpenedEvent` | 开箱成功、物品已发放 | ❌ | 广播、统计、追加奖励 |
| `TerminalBuyAttemptEvent` | 终端机购买前（扣库存/扣点数前） | ✅ | 限购、黑名单、购买门槛（v2.0.1） |
| `BoxEntityDropEvent` | 实体掉落箱子前（掷骰前） | ✅ | 掉落黑名单、活动概率调整（v2.0.1） |
| `TerminalBuyEvent` | 终端机成交后 | ❌ | 首次获得登记、武库点数经济记录 |
| `ArmoryRecycleEvent` | 回收站消耗物品前 | ✅ | 物品黑名单（刷点屏蔽） |
| `GradeRolledEvent` | 单档掷骰落定（单开 + 批量逐件） | ❌ | 统计、保底进度播报、稀有度预警（v2.1.1） |
| `BoxFishedEvent` | 钓鱼收竿、逐箱掷骰前（`fishing_rate` 箱） | ✅ | 钓鱼掉落黑名单、活动概率（v2.1.1） |
| `BoxChestEvent` | 右键未开容器、逐箱掷骰前（`chest_rate` 箱） | ✅ | 宝箱掉落黑名单、活动概率（v2.1.1） |
| `PityTriggerEvent` | 保底到期强制掷骰（离散触发点） | ❌ | 保底播报、活动统计（v2.1.1） |
| `DropRateEvent` | 每次实体死亡掉落评估开头（每箱迭代前） | ❌（`setRate(0)` 即全局关闭） | 周末双倍、全服掉率倍率（v2.1.1） |
| `TradeUpAttemptEvent` | Trade Up 合成即将匹配（服务端） | ✅ | 升级合成权限/活动门（v2.1.1） |

---

## BoxOpeningEvent（开箱前，可取消）

每次玩家请求开箱、且通过内置守卫（主手是箱子、存活、冷却已过、非终端机）之后、**服务端 RNG 与任何消耗之前**触发。取消后开箱干净中止：无回滚、不消耗钥匙/箱子、不设置冷却。

| 属性 | 类型 | 说明 |
|------|------|------|
| `getEntity()` | `Player` | 开箱的玩家（继承自 `PlayerEvent`） |
| `getBoxId()` | `ResourceLocation` / `Identifier` | 箱子定义 ID，如 `csgobox:weapon_case` |
| `isBulk()` | `boolean` | 是否为批量开箱请求 |

> **v2.0.1 配置约束在事件之前**：`max_per_player` / `cooldown_seconds` / `permission`
> 由 `BoxConstraintTracker` 与 `CsgoBox.PERMISSION_GATE` 在 `BoxOpeningEvent` 之前检查——
> 被约束拒绝的开箱**不会**触发本事件（也不会消耗钥匙）。KubeJS 脚本仍可用本事件实现
> 更灵活的门槛（任务、活动、VIP 等）；`permission` 字段默认放行，可在 `CsgoBox.PERMISSION_GATE`
> 中接入权限后端。
| `getCount()` | `int` | 本次开箱数量：单开 = 1；批量 = 服务端授权的批次大小 |
| `isCanceled()` / `setCanceled(boolean)` | — | 取消则拒绝本次开箱（KubeJS 脚本用 `event.cancel()`） |

> **边界契约**：事件在 RNG 之前、消耗之前触发，但不会为已被内置守卫拒绝的请求触发（例如冷却中、物品不是箱子）。它只能**允许或拒绝**开箱，不能改变开箱结果；如需把开箱重定向到另一个箱子定义，请使用包装箱（wrapper box）方案。

### KubeJS 示例：按权限/任务门槛拒绝开箱

```js
// kubejs/server_scripts/csbox_gate.js
const BOX_EVENT = 'com.reclizer.csgobox.<版本>.event.BoxOpeningEvent'

NeoForgeEvents.onEvent(BOX_EVENT, event => {
    // 活动箱子：只有拥有标签 csbox_vip 的玩家能开
    if (event.getBoxId().toString() == 'csgobox:vip_case') {
        let player = event.getEntity()
        if (!player.persistentData.trusted) {
            player.tell('你没有权限开启这个箱子')
            event.cancel()
        }
    }
    // 每日限量：通过玩家 NBT 计数
    if (event.isBulk()) return
    let p = event.getEntity()
    let today = new Date().toISOString().slice(0, 10)
    if (p.persistentData.csboxDay != today) {
        p.persistentData.csboxDay = today
        p.persistentData.csboxCount = 0
    }
    if (p.persistentData.csboxCount >= 20) {
        p.tell('今日开箱次数已用完')
        event.cancel()
    } else {
        p.persistentData.csboxCount++
    }
})
```

> 批量开箱是**批次级**事件：一次批量请求触发一次 `BoxOpeningEvent`（`isBulk()=true`），取消即拒绝整批。批量内的每一次开箱成功仍各自触发 `BoxOpenedEvent`。

---

## BoxOpenedEvent（开箱后，通知）

每次玩家成功开箱并获得物品后触发（钥匙和箱子已被消耗，物品已发放）。

| 属性 | 类型 | 说明 |
|------|------|------|
| `getEntity()` | `Player` | 开箱的玩家（继承自 `PlayerEvent`） |
| `getBoxId()` | `ResourceLocation` / `Identifier` | 箱子定义 ID，如 `csgobox:weapon_case` |
| `getResultItem()` | `ItemStack` | 玩家获得的物品 |
| `getGrade()` | `int` | 稀有度等级 1–5（见下表） |
| `isBulk()` | `boolean` | 是否为批量开箱的一部分 |

### 稀有度等级

| 等级 | 名称 | 颜色 |
|------|------|------|
| 1 | Consumer（消费级） | 灰色 |
| 2 | Industrial（工业级） | 浅蓝 |
| 3 | Mil-Spec（军规级） | 蓝色 |
| 4 | Restricted（受限级） | 紫色 |
| 5 | Classified（保密级） | 粉/红 |

### 事件类全限定名

不同平台模块的事件类包名不同；所有事件类（`BoxOpeningEvent` / `BoxOpenedEvent` / `TerminalBuyEvent` / `TerminalBuyAttemptEvent` / `ArmoryRecycleEvent` / `BoxEntityDropEvent` / `GradeRolledEvent` / `PityTriggerEvent` / `DropRateEvent` / `BoxFishedEvent` / `BoxChestEvent` / `TradeUpAttemptEvent`）在平台自身包下同名：

| 平台模块 | 事件类包 | 监听方式 |
|---------|----------|----------|
| `v1_21_1` | `com.reclizer.csgobox.v1_21_1.event.*` | `NeoForge.EVENT_BUS`（KubeJS `NeoForgeEvents.onEvent`） |
| `v26_1_2` | `com.reclizer.csgobox.v26_1_2.event.*` | `NeoForge.EVENT_BUS`（KubeJS `NeoForgeEvents.onEvent`） |
| `v26_2` | `com.reclizer.csgobox.v26_2.event.*` | `NeoForge.EVENT_BUS`（KubeJS `NeoForgeEvents.onEvent`） |
| `forge_26_1_2` | `com.reclizer.csgobox.forge_26_1_2.event.*` | Forge 26.x `EventBus`（KubeJS `ForgeEvents.onEvent`） |
| `forge_26_2` | `com.reclizer.csgobox.forge_26_2.event.*` | Forge 26.x `EventBus`（KubeJS `ForgeEvents.onEvent`） |
| `forge_1_20_1` | `com.reclizer.csgobox.forge_1_20_1.event.*` | `MinecraftForge.EVENT_BUS`（KubeJS `ForgeEvents.onEvent`） |
| `forge_1_18_2` | `com.reclizer.csgobox.forge_1_18_2.event.*` | `MinecraftForge.EVENT_BUS`（KubeJS `ForgeEvents.onEvent`） |
| `fabric_1_21_1` | `com.reclizer.csgobox.fabric_1_21_1.event.*` | 模组内 `CsgoBus`（Java / mixin 注册；未桥接 Fabric API 事件） |
| `fabric_26_1_2` | `com.reclizer.csgobox.fabric_26_1_2.event.*` | 模组内 `CsgoBus`（Java / mixin 注册；未桥接 Fabric API 事件） |

> KubeJS 示例以 NeoForge / Forge 平台为准（`NeoForgeEvents.onEvent` / `ForgeEvents.onEvent`）。已归档（EOL）平台（1.21.0 / 1.21.3 / 1.21.4 / 1.21.5 / 1.21.8 / 1.21.10 / 1.21.11，最后状态见 tag `eol-legacy-21x-1.0.6`）的事件类名规则相同：`com.reclizer.csgobox.v1_21_X.event.BoxOpenedEvent`。

---

## KubeJS 脚本用法（BoxOpenedEvent）

在 `kubejs/server_scripts/` 下创建 `.js` 文件：

```js
// kubejs/server_scripts/csbox_events.js

NeoForgeEvents.onEvent('com.reclizer.csgobox.<版本>.event.BoxOpenedEvent', event => {
    let player = event.getEntity()
    let boxId = event.getBoxId()       // ResourceLocation
    let item = event.getResultItem()    // ItemStack
    let grade = event.getGrade()        // int 1-5
    let bulk = event.isBulk()           // boolean

    // 示例 1：全服广播稀有掉落（等级 >= 4）
    if (grade >= 4 && !bulk) {
        event.getServer().runCommandSilent(
            `tellraw @a {"text":"${player.getName().getString()} 开出了 ${item.getHoverName().getString()}！","color":"gold"}`
        )
    }

    // 示例 2：批量开箱时给额外经验
    if (bulk) {
        player.giveExperiencePoints(5)
    }

    // 示例 3：按箱子 ID 触发自定义逻辑
    if (boxId.toString() == 'csgobox:dragon_box') {
        player.potionEffects.add('minecraft:regeneration', 200, 0)
    }
})
```

> **注意**：请将事件类名中的版本号替换为你实际使用的 MC 版本对应的包名（见上表）。

---

## TerminalBuyEvent（终端机成交后，通知）

终端机谈判成交后触发：武库点数已扣除、物品已发放、终端机物品已消耗。终端机购买**不会**触发 `BoxOpenedEvent`（是独立管线），需要同时覆盖开箱与终端两条路径的监听器应同时订阅两个事件。

| 属性 | 类型 | 说明 |
|------|------|------|
| `getEntity()` | `Player` | 购买玩家（继承自 `PlayerEvent`） |
| `getGrade()` | `int` | 成交物品等级 1–5 |
| `getPrice()` | `int` | 实际扣除的武库点数数（含磨损惩罚，服务端权威） |
| `getWearVal()` | `float` | 该报价的磨损值（已应用到物品） |
| `getItem()` | `ItemStack` | 成交物品（数量恒为 1） |
| `getRound()` | `int` | 成交发生的谈判轮次 1–5 |

```js
// kubejs/server_scripts/terminal_track.js
NeoForgeEvents.onEvent('com.reclizer.csgobox.<版本>.event.TerminalBuyEvent', event => {
    let item = event.getItem()
    // 首次获得登记：把物品 id 写入全局进度
    let id = item.getId().toString()
    if (!global.csboxFirstSeen) global.csboxFirstSeen = []
    if (!global.csboxFirstSeen.includes(id)) {
        global.csboxFirstSeen.push(id)
        event.getServer().runCommandSilent(`title ${event.getEntity().getName().getString()} title {"text":"新收藏！","color":"gold"}`)
    }
})
```

---

## ArmoryRecycleEvent（回收站消耗前，可取消）

武库拆解台（回收站）即将消耗输入物品并产出武库点数之前触发。取消后**输入物品保留在机器内**、不产出任何点数（进度重置，玩家可自行取回）。适用于刷点屏蔽与物品黑名单。

| 属性 | 类型 | 说明 |
|------|------|------|
| `getBlockEntity()` | `ArmoryRecyclerBlockEntity` | 拆解台机器 |
| `getInputItem()` | `ItemStack` | 即将被消耗的物品（**副本**，修改无效） |
| `getGrade()` | `int` | 输入物品等级 1–5 |
| `getYield()` | `int` | 本将产出的武库点数数（v2.0.1 起 = 价格表价 × 90% 向上取整；未定价物品不可拆解，产出 0） |
| `isCanceled()` / `setCanceled(boolean)` | — | 取消则跳过本次回收（KubeJS 脚本用 `event.cancel()`） |

```js
// kubejs/server_scripts/recycle_blacklist.js
NeoForgeEvents.onEvent('com.reclizer.csgobox.<版本>.event.ArmoryRecycleEvent', event => {
    let id = event.getInputItem().getId().toString()
    // 被刷点路径污染的物品：禁止回收成武库点数
    if (global.csboxRecycleBlacklist?.includes(id)) {
        event.cancel()
    }
})
```

---

## TerminalBuyAttemptEvent（终端机购买前，可取消，v2.0.1）

终端机谈判成交**之前**触发：会话/轮次/价格校验通过、但**还未扣库存、未扣武库点数、未发放物品**。
取消后交易干净中止——不消耗任何东西，终端机保留在手上、谈判会话保持打开。

| 属性 | 类型 | 说明 |
|------|------|------|
| `getEntity()` | `Player` | 购买玩家（继承 `PlayerEvent`） |
| `getBoxId()` | `ResourceLocation` / `Identifier` | 终端机定义 ID |
| `getGrade()` | `int` | 成交物品等级 1–5 |
| `getPrice()` | `int` | **只读**：即将扣除的武库点数（该价已展示给客户端，改价会造成显示与扣款不一致） |
| `getWearVal()` | `float` | 该报价磨损值 |
| `getItem()` | `ItemStack` | 即将成交的物品（副本） |
| `getOfferRound()` | `int` | 谈判轮次 1–5 |

```js
// kubejs/server_scripts/terminal_gate.js
NeoForgeEvents.onEvent('com.reclizer.csgobox.<版本>.event.TerminalBuyAttemptEvent', event => {
    let player = event.getEntity()
    let id = event.getItem().getId().toString()
    // 黑名单：从终端机买来的物品不允许回购/转卖（配合 ArmoryRecycleEvent 黑名单）
    if (global.cnrBlacklist?.includes(id)) {
        player.tell('该物品禁止在此终端机购买')
        event.cancel()
    }
    // 每日限购：按玩家 NBT 计数
    let today = new Date().toISOString().slice(0, 10)
    if (player.persistentData.cnrDay != today) {
        player.persistentData.cnrDay = today
        player.persistentData.cnrBuys = 0
    }
    if (player.persistentData.cnrBuys >= 10) {
        player.tell('今日终端限额已用完')
        event.cancel()
    }
})
```

## BoxEntityDropEvent（实体掉落箱子前，可取消，v2.0.1）

配置了 `entity` 的箱子在对应实体死亡、即将掷骰掉落时触发——每个匹配的箱子定义各触发一次，
在 RNG 掷骰与物品生成**之前**。可取消（禁止掉落）或 `setDropRate` 调整有效概率
（钳制 0–1，0 等同取消）。

| 属性 | 类型 | 说明 |
|------|------|------|
| `getEntityType()` | `ResourceLocation` / `Identifier` | 死亡实体类型（配置键，如 `minecraft:zombie`） |
| `getMob()` | `LivingEntity` | 死亡的实体本身 |
| `getDefinition()` | `BoxDefinition` | 即将掉落的箱子定义（只读） |
| `getDropRate()` | `float` | 有效掉落概率（原配置 × 抢夺 × 全局掉率，钳制 0–1） |
| `setDropRate(float)` | — | 覆盖有效概率（钳制 0–1；0 不掷骰） |

```js
// kubejs/server_scripts/drop_events.js
NeoForgeEvents.onEvent('com.reclizer.csgobox.<版本>.event.BoxEntityDropEvent', event => {
    let type = event.getEntityType().toString()
    let box = event.getDefinition().id().toString()
    // 周末活动：所有实体掉落概率翻倍（上限 100%）
    let day = new Date().getDay()
    if (day === 0 || day === 6) {
        event.setDropRate(Math.min(1, event.getDropRate() * 2))
    }
    // 特定箱子不从苦力怕掉落（配置了也要拦）
    if (type === 'minecraft:creeper' && box === 'csgobox:wither_case') {
        event.cancel()
    }
})
```

> 与 `BoxOpeningEvent` 一样，自定义掉落箱子的**取消与调概率是唯一安全干预点**；
> 掷骰后、物品生成前没有可取消事件（保持「服务端权威 + 客户端动画一致」契约）。

## GradeRolledEvent（掷骰落定，通知，v2.1.1）

每次开箱的服务端档位掷骰落定后触发——单开一次、批量逐件各一次。在保底/降档仲裁**之后**、
物品发放**之前**。只读：档位已决定物品池；要在开箱前拦截请用 `BoxOpeningEvent`。

| 属性 | 类型 | 说明 |
|------|------|------|
| `getEntity()` | `Player` | 开箱玩家 |
| `getBoxId()` | `ResourceLocation` / `Identifier` | 箱子 id |
| `getGrade()` | `int` | 落定档位（1..档位总数；自定义档位含在内） |
| `isBulk()` | `boolean` | 是否批量开箱中的一件 |

```js
// 稀有度预警：开出 4 档及以上全服播报（可与 announce_above 叠加做自定义文案）
NeoForgeEvents.onEvent('com.reclizer.csgobox.<版本>.event.GradeRolledEvent', event => {
    if (event.getGrade() >= 4 && !event.isBulk()) {
        event.getEntity().server.tell(
            `[csgobox] ${event.getEntity().name.string} rolled grade ${event.getGrade()}!`)
    }
})
```

## PityTriggerEvent（保底到期，通知，v2.1.1）

保底（`pity` / `pity.first_open`）**到期并强制掷骰**时触发——两个离散时刻：单开保底
命中、批量开箱的 first_open 强制。批量中途按连击算术推进的强制不触发（那不是离散
时刻）。只读：保底是开箱契约的一部分，取消会破坏保证；要拦截整次开箱请用
`BoxOpeningEvent`。

| 属性 | 类型 | 说明 |
|------|------|------|
| `getEntity()` | `Player` | 开箱玩家 |
| `getBoxId()` | `ResourceLocation` / `Identifier` | 触发保底的箱子 id |
| `getTargetGrade()` | `int` | 保底策略目标档位 |
| `isFirstOpen()` | `boolean` | 是否 first_open（首开保底）而非连击保底 |

```js
// 保底播报
NeoForgeEvents.onEvent('com.reclizer.csgobox.<版本>.event.PityTriggerEvent', event => {
    if (event.isFirstOpen()) return
    event.getEntity().server.tell(
        `[csgobox] pity fired for ${event.getEntity().name.string} (target grade ${event.getTargetGrade()})`)
})
```

## DropRateEvent（全局掉率倍率，v2.1.1）

每次实体死亡掉落评估的开头触发一次（逐箱迭代之前）。初始值 = 配置的全局掉率
（`globalDropRatePercent / 100`）；监听器可覆盖——周末双倍 `setRate(2.0)`。该值
乘进每个匹配箱子的有效概率（逐箱仍钳制 0–1；逐箱的 `BoxEntityDropEvent` 另有
自己的覆盖槽）。不可取消：`setRate(0)` 即本次评估全部关闭，效果等同。

| 属性 | 类型 | 说明 |
|------|------|------|
| `getRate()` | `float` | 当前全局倍率（≥ 0） |
| `setRate(float)` | — | 覆盖全局倍率（负值钳 0） |

```js
// 周末双倍掉率
NeoForgeEvents.onEvent('com.reclizer.csgobox.<版本>.event.DropRateEvent', event => {
    let day = new Date().getDay()
    if (day === 0 || day === 6) {
        event.setRate(event.getRate() * 2)
    }
})
```

## BoxFishedEvent（钓鱼收竿、掷骰前，可取消，v2.1.1）

箱子 JSON 配置了 `fishing_rate` 的箱子，在玩家收竿、即将掷钓鱼战利品时逐箱触发——
在 RNG 掷骰与箱子加入渔获**之前**。可取消（`setCanceled(true)`）或用
`setDropRate` 调整有效概率（钳制 0–1，0 等同取消）。掷骰复用实体掉落线的
CSPRNG 静态随机源；全局 `DropRateEvent` 倍率同样作用于 `fishing_rate`，
逐箱在此处覆盖。

| 属性 | 类型 | 说明 |
|------|------|------|
| `getEntity()` | `Player` | 收竿玩家 |
| `getHook()` | `FishingHook` | 收起的鱼钩（只读；其位置即落点） |
| `getDefinition()` | `BoxDefinition` | 即将掷骰的箱子定义（只读） |
| `getDropRate()` | `float` | 有效概率（`fishing_rate` × 全局倍率，钳制 0–1） |
| `setDropRate(float)` | — | 覆盖有效概率（钳制 0–1；0 不掷骰） |

```js
// 活动：只在雨天允许钓鱼出箱
NeoForgeEvents.onEvent('com.reclizer.csgobox.<版本>.event.BoxFishedEvent', event => {
    let level = event.getHook().level()
    if (!level.isRaining()) {
        event.setDropRate(0)
    }
})
```

## BoxChestEvent（首次开启容器、掷骰前，可取消，v2.1.1）

箱子 JSON 配置了 `chest_rate` 的箱子，在玩家右键点击一个**尚未开启过**的原版随机容器
（地牢/村庄箱子、木桶、发射器等）、原版填充战利品**之前**逐箱触发。可取消
（`setCanceled(true)`）或用 `setDropRate` 调整有效概率（钳制 0–1，0 等同取消）。
真打开会填充并清空容器的战利品表，即天然的防刷闸（潜行右键不触发）；掷骰复用
实体掉落线的 CSPRNG 静态随机源；全局 `DropRateEvent` 倍率同样作用于 `chest_rate`，
逐箱在此处覆盖。中奖箱子以掉落物形式生成在容器方块处。

| 属性 | 类型 | 说明 |
|------|------|------|
| `getEntity()` | `Player` | 开容器的玩家 |
| `getPos()` | `BlockPos` | 容器方块位置（只读；箱子生成处） |
| `getDefinition()` | `BoxDefinition` | 即将掷骰的箱子定义（只读） |
| `getDropRate()` | `float` | 有效概率（`chest_rate` × 全局倍率，钳制 0–1） |
| `setDropRate(float)` | — | 覆盖有效概率（钳制 0–1；0 不掷骰） |

```js
// 活动：只在夜晚开启的宝箱出箱
NeoForgeEvents.onEvent('com.reclizer.csgobox.<版本>.event.BoxChestEvent', event => {
    let level = event.getEntity().level()
    if (level.isDay()) {
        event.setDropRate(0)
    }
})
```

## TradeUpAttemptEvent（Trade Up 合成匹配前，可取消，v2.1.1）

Trade Up 升级合成（`_tradeups.json` 驱动的 N 换 1 合成，RP-01）在服务端即将匹配时
触发——任何掷骰之前。可取消（例如把升级合成挂在权限或活动门后）。原版合成配方拿不到
玩家上下文，本事件只携带盖章身份；玩家维度的事件可配合原版 `ItemCraftedEvent`。

| 属性 | 类型 | 说明 |
|------|------|------|
| `getBoxId()` | `String` | 输入物品来源箱子的 id（字符串形态） |
| `getSourceGrade()` | `int` | 全部输入的共同档位 |
| `getTargetGrade()` | `int` | 本次合成将掷取的目标档位 |
| `getInputCount()` | `int` | 配置的输入数量（5 或 9） |

```js
// 活动门：只在周末允许 Trade Up
NeoForgeEvents.onEvent('com.reclizer.csgobox.<版本>.event.TradeUpAttemptEvent', event => {
    let day = new Date().getDay()
    if (day !== 0 && day !== 6) {
        event.cancel()
    }
})
```

## 其他 KubeJS 用法（v2.0.1 补充）

### 回收产出翻倍（ArmoryRecycleEvent.setYield）

`ArmoryRecycleEvent` 早在 v2.0.1 就支持 `setYield(int)` 直接改产出点数——活动双倍回收：

```js
NeoForgeEvents.onEvent('com.reclizer.csgobox.<版本>.event.ArmoryRecycleEvent', event => {
    // 周末双倍武库点数
    event.setYield(event.getYield() * 2)
})
```

### 权限节点接入（CsgoBox.PERMISSION_GATE）

`CsgoBox.PERMISSION_GATE` 是 `public static BiPredicate<ServerPlayer, String>`（默认恒真）。
KubeJS 可在服务端加载时替换它，让箱子 JSON 的 `permission` 字段接入任意后端：

```js
// kubejs/server_scripts/permission_gate.js
ServerEvents.onServerLoad(event => {
    const CsgoBox = Java.loadClass('com.reclizer.csgobox.<版本>.CsgoBox')
    const gate = Java.loadClass('java.util.function.BiPredicate')

    // 简单示例：csgobox.vip 节点 → 玩家 NBT 里是否有 vip 标签
    CsgoBox.PERMISSION_GATE = new gate({
        test: function (player, node) {
            if (node === 'csgobox.vip') {
                return player.persistentData.vip === true
            }
            return true // 其他节点默认放行
        }
    })
})
```

> 该门控在 `BoxOpeningEvent` **之前**生效（v2.0.1 起）：`permission` 不满足的开箱请求
> 不会触发开箱事件、不消耗钥匙。

### 只读访问补充

- 保底连败计数（只读）：`Java.loadClass('com.reclizer.csgobox.logic.PityTracker').missStreak(playerUuid, boxId)`（`PityTracker` 在 common 模块，任何平台包名一致）。
- 终端库存：`Java.loadClass('com.reclizer.csgobox.<版本>.terminal.TerminalStockManager')` 的 `available(boxId, stock)` / `remaining(...)`（依各平台方法签名）。
- 价格表：`Java.loadClass('com.reclizer.csgobox.<版本>.box.PriceTableRegistry')`（只读查价，勿调用注册方法）。

## 只读访问（查询箱子定义与配置）

脚本可直接用 `Java.loadClass` 读取服务端注册表与配置（只读，勿调用 `register` / `remove` / `clear` 修改）：

```js
// kubejs/server_scripts/csbox_readonly.js
const BoxRegistry = Java.loadClass('com.reclizer.csgobox.<版本>.box.BoxRegistry')
const CsgoBox    = Java.loadClass('com.reclizer.csgobox.<版本>.CsgoBox')

// 1) 列出所有箱子定义（BoxDefinition 是 record，字段名即 getter 名）
let all = BoxRegistry.getAll()
for (let def of all) {
    // def.id() / def.name() / def.key() / def.grades() / def.dropEntities() ...
    console.log(`箱子 ${def.id()}：${def.grades().size()} 级`)
}

// 2) 查单个箱子
let def = BoxRegistry.get(Identifier.parse('csgobox:weapon_case'))
if (def) {
    let weights = def.getWeightArray()   // 每级权重
    console.log(`权重: ${weights.join('/')}`)
}

// 3) 读配置快照（CsgoBox.CONFIG 是 public static final）
let cfg = CsgoBox.CONFIG
console.log(`全局掉率 ${cfg.globalDropRatePercent()}% · 批量上限 ${cfg.bulkOpenCount()}`)

// 4) 开箱 JSON 加载错误（/csbox error 的数据源）
const BoxJsonLoader = Java.loadClass('com.reclizer.csgobox.<版本>.box.BoxJsonLoader')
if (BoxJsonLoader.hasLoadErrors()) {
    for (let err of BoxJsonLoader.getLastLoadErrors()) {
        console.log(`箱子配置错误: ${err}`)
    }
}
```

> 配置值在服务端为权威；客户端脚本读到的是客户端侧配置。不要从脚本调用 `BoxRegistry.register/remove/clear`——箱子定义由 `config/csbox/*.json` 与热重载管理。

---

## Java 模组监听

其他 Java 模组可以直接通过事件总线监听（下方为 NeoForge 示例；Forge 四平台订阅各自事件的 `BUS`，Fabric 两平台用 `CsgoBus.register(BoxOpenedEvent.class, listener)`，mixin 场景同理）：

```java
@EventBusSubscriber(modid = "your_mod_id")
public class CsboxEventHandler {

    @SubscribeEvent
    public static void onBoxOpened(BoxOpenedEvent event) {
        Player player = event.getEntity();
        int grade = event.getGrade();

        if (grade >= 5) {
            // 保密级掉落：全服广播
            player.getServer().getPlayerList().broadcastSystemMessage(
                Component.literal(player.getName().getString() + " 开出了传说物品！")
                    .withStyle(ChatFormatting.GOLD),
                false
            );
        }
    }

    @SubscribeEvent
    public static void onBoxOpening(BoxOpeningEvent event) {
        // 取消开箱（例如玩家处于某任务状态）
        if (playerIsLocked(event.getEntity())) {
            event.setCanceled(true);
        }
    }
}
```

添加对 CS2-Box 的编译依赖（`build.gradle`）：

```groovy
dependencies {
    compileOnly files('libs/csgobox-1.21.1-2.1.1.jar') // 对应版本
}
```

---

## 设计说明

- **为何是 post-event（事后通知）？**
  开箱动画依赖服务端发送的完整结果序列。如果在 RNG 计算后、发包前修改结果，
  会导致客户端动画与实际物品不一致。因此事件在物品发放后触发，保证一致性。

- **可取消的钩子放在哪里？**
  唯一可取消的入口是 RNG **之前**的 `BoxOpeningEvent`（和回收站的 `ArmoryRecycleEvent`，
  其消耗点是安全的取消边界）。RNG 后 / 发包前是禁区——取消或修改结果都需要回滚，
  增加复杂度和潜在的复制漏洞。如需"禁止某箱子开启"，优先用 `BoxOpeningEvent` 取消，
  或通过修改 `config/csbox/*.json` 移除该箱子定义。

- **批量开箱性能**
  批量开启 N 个箱子会触发 1 次 `BoxOpeningEvent`（批次级）+ N 次 `BoxOpenedEvent`。
  对于极大 N（如 100+），`BoxOpenedEvent` 监听器应避免在事件处理中执行昂贵操作
  （如数据库写入）。可通过 `isBulk()` 判断并跳过。

- **终端机是独立管线**
  终端购买（`TerminalBuyEvent`）与武库拆解（`ArmoryRecycleEvent`）都使用武库点数
  经济，但不经过开箱管线；做经济统计时请订阅三个事件各自记账，避免重复。

---

## 自定义钥匙（KubeJS 物品）

CS2-Box 的钥匙匹配是**纯 ID 匹配**（`BuiltInRegistries.ITEM.getKey()`），
不要求物品是 `ItemCsgoKey` 的实例。因此 KubeJS 注册的物品可直接用作钥匙：

```js
// kubejs/startup_scripts/items.js
StartupEvents.registry('item', event => {
    event.create('dragon_key')
        .displayName('龙钥匙')
        .texture('kubejs:item/dragon_key')
        .maxStackSize(64)
})
```

```json
// config/csbox/dragon_box.json
{
    "name": "龙箱",
    "key": "kubejs:dragon_key",
    "drop": 0.08,
    "weights": [500, 200, 50, 10, 3],
    "grade5": ["minecraft:dragon_egg"],
    "grade4": ["minecraft:elytra"]
}
```

无需任何代码修改即可生效。
