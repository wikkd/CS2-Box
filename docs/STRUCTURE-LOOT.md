# 结构战利品表注入约定（RP-04 · 形态 C）

> 2026-12-09 交付（2.1.1 周期）。本文档是**零代码数据包约定**：服主用自家数据包即可把 CS2-Box
> 的箱子注入原版结构战利品表。决策背景见 `ROADMAP.md` RP-04 决议记录——模组本体不直接向原版
> 战利品表注入物品（形态 B 冻结，待维护者拍板随机纪律冲突），注入时机与概率由原版战利品表 RNG
> 决定，本文档只交付约定与模板。

## 1. 前置：箱子是数据，不是物品 id

- 每个箱子 = 服务端 `config/csbox/<词干>.json` 一份配置；注册键（箱子 id）= `csgobox:<词干>`。
  服务端登录时把箱子注册表推送给客户端——**服务端没注册同名箱子，物品开不了箱**，注入前先把
  箱子 JSON 放进 `config/csbox/` 并 `/csbox reload`（或重启）。
- 物品只有两种通用件 + 五个默认固定件：
  - `csgobox:csgo_box` —— 通用箱子物品（可堆叠），身份存 `csgobox:box_id`；
  - `csgobox:terminal` —— 终端机物品（不可堆叠，打开进入谈判会话），身份同样存 `csgobox:box_id`；
  - 默认固定件：`csgobox:ammo_crate`、`csgobox:attachment_crate`、`csgobox:gun_crate`、
    `csgobox:normal_crate`、`csgobox:tacz_terminal`（最后一个为终端机）。
- 物品上没有 `csgobox:box_id` 时，模组回退用物品**注册键**当箱子 id——所以五个默认固定件
  注入时无需任何印章；通用件注入必须打标（模板见 §4）。
- **禁止用数据包按箱子新建物品**：物品注册表是编译期冻结的（v2.0.1 联机事故：客户端/服务端
  注册表不一致即拒绝连接）。唯一正确的注入形态 = 通用/固定物品 + `box_id` 印章。

## 2. 注入机制：数据包覆盖原版表文件

原版没有「向已有表追加条目」的 loot modifier，跨时代通用做法是**文件级覆盖**：把同 id 的战利品
表文件放进自家数据包的 `data/minecraft/...` 下，即替换 jar 内原版表（数据包优先级高于原版 jar）。

- 位置：`<世界>/datapacks/<包名>/`（仅对该世界生效）或服务端级数据包（所有世界）。
- 生效：`/reload` 或重进世界/重启即可（战利品表随数据包重载）。
- **覆盖 = 整个文件替换**：先抄取该 MC 版本的原表（从客户端 jar 解出
  `data/minecraft/loot_table[s]/chests/` 下对应文件，或从 wiki 获取），再在目标 pool 里插入新
  条目。不要从头重写，否则原版掉落全被抹掉。
- 原版表随游戏版本更新会变：升级 MC 后**重新抄原表再合并**，否则覆盖文件会把新版掉落打回旧版。
- 覆盖文件必须放在 `minecraft` 命名空间下（`data/minecraft/...`）；换命名空间等于新建表 id，
  原版结构不会引用它。

## 3. 时代矩阵（本地原版 jar 实证）

| 时代 | 表目录（数据包根下） | 条目身份印章写法 |
|---|---|---|
| 1.18.2 / 1.20.1（Forge） | `loot_tables`（复数） | `"nbt"` SNBT 字符串字段 |
| 1.21.1（NeoForge / Fabric） | `loot_table`（单数，1.21 起改名） | `minecraft:set_components` 函数 |
| 26.1.2 / 26.2（全 loader） | `loot_table`（单数） | `minecraft:set_components` 函数 |

实证来源：1.21.1 = vanilla client.jar、26.1.2 = fabric-loom client.jar、26.2 = neoForm raw.jar——
三代 jar 全部使用 `loot_table` 单数目录、loot 表内无 `nbt` 字段、`set_components` 为原版自用函数。
1.18.2 / 1.20.1 沿用 1.14 起的稳定格式（`loot_tables` 复数 + `nbt` SNBT 字符串）。

## 4. 模板

以下模板都是**条目片段**，插入原表某个 `pool` 的 `entries` 数组；`weight` 为相对权重，按需调整。

### 模板 A：默认箱注入（全时代通用，无需印章）

```json
{ "type": "minecraft:item", "name": "csgobox:normal_crate", "weight": 8 }
```

`normal_crate` 换成五个默认固定件之一即可。`tacz_terminal` 是终端机（不可堆叠 + 谈判会话），
注入战利品表前请想清楚投放后果。

### 模板 B：自定义箱——1.18.2 / 1.20.1（NBT 时代）

```json
{
  "type": "minecraft:item",
  "name": "csgobox:csgo_box",
  "weight": 5,
  "nbt": "{\"csgobox:box_id\":\"csgobox:my_crate\"}"
}
```

- `box_id` 的值是**完整 id** `csgobox:<词干>`（`my_crate.json` → `csgobox:my_crate`），不是裸词干；
- SNBT 里含冒号的键必须加引号；作为 JSON 字符串内嵌时引号需转义。

### 模板 C：自定义箱——1.21.1 / 26.x（组件时代）

```json
{
  "type": "minecraft:item",
  "name": "csgobox:csgo_box",
  "weight": 5,
  "functions": [
    {
      "function": "minecraft:set_components",
      "components": {
        "csgobox:box_id": "csgobox:my_crate"
      }
    }
  ]
}
```

`set_components` 在 1.21.1 / 26.x 的原版 jar 里自用实证（如 `equipment/trial_chamber` 的盔甲纹样）。
组件值是 ResourceLocation 字符串 = 完整 `csgobox:<词干>`。

### 终端机注入（自定义终端）

`name` 换 `csgobox:terminal`，印章写法同模板 B/C（`box_id` = `csgobox:<词干>`）。终端机不可堆叠、
打开即进入谈判会话（含 3 小时倒计时与超时销毁），建议只投进低权重 pool。

### 数量调整

默认掉落 1 个。要掉多个，用该时代原版表里 `set_count` 函数的现成写法（1.21+/26.x 形如
`{"function":"minecraft:set_count","count":{"type":"minecraft:uniform","min":1.0,"max":2.0},"add":true}`；
1.20.1 时代以原表为准）——不要凭记忆猜格式，抄原表最稳。

## 5. 常选结构表 id（1.21.1 jar 实证，chests 共 56 张）

- 主结构：`simple_dungeon`、`abandoned_mineshaft`、`desert_pyramid`、`jungle_temple`、
  `jungle_temple_dispenser`、`pillager_outpost`、`nether_bridge`、`end_city_treasure`、
  `ancient_city`、`ancient_city_ice_box`、`woodland_mansion`、`igloo_chest`、
  `underwater_ruin_small`、`underwater_ruin_big`、`shipwreck_map`、`shipwreck_supply`、
  `shipwreck_treasure`、`ruined_portal`、`buried_treasure`
- 下界堡垒：`bastion_treasure`、`bastion_other`、`bastion_bridge`、`bastion_hoglin_stable`
- 要塞：`stronghold_corridor`、`stronghold_crossing`、`stronghold_library`
- 村庄建筑：`village_armorer`、`village_butcher`、`village_cartographer`、`village_desert_house`、
  `village_fisher`、`village_fletcher`、`village_mason`、`village_plains_house`、
  `village_savanna_house`、`village_shepherd`、`village_snowy_house`、`village_taiga_house`、
  `village_tannery`、`village_temple`、`village_toolsmith`、`village_weaponsmith`
- 试炼 chamber 奖励：`reward`、`reward_common`、`reward_rare`、`reward_unique`、
  `reward_ominous`、`reward_ominous_common`、`reward_ominous_rare`、`reward_ominous_unique`
  （及 `entrance` / `intersection` 等系列表）
- 不建议注入：`spawn_bonus_chest`（新世界奖励箱，不是结构战利品）

权威全清单 = 目标版本 jar 内 `data/minecraft/loot_table/chests/`（1.20.1 及更早为 `loot_tables/`）
目录；表 id 跨版本有增删，注入前以 jar 实勘为准。

## 6. 验证与排错

1. 服务端放好 `config/csbox/my_crate.json`，`/csbox reload` 确认注册成功；
2. 覆盖一张目标表（建议先拿 `simple_dungeon` 这种小表试），权重给大一点；
3. `/reload` 后进游戏开对应结构的箱子；
4. 对照验证：`/csbox give <玩家> csgobox:my_crate` 发一个，两者物品形态/名称应一致；
5. 常见坑：
   - `box_id` 写了裸词干（`my_crate`）→ 非法 id，开不了箱；必须写完整 `csgobox:my_crate`；
   - 1.21+ 用了 `loot_tables` 复数目录 → 静默不生效（1.21 起改名 `loot_table`）；
   - 组件时代继续用 `nbt` 字段 → 被忽略（1.20.5 起 NBT 让位组件），改用 `set_components`；
   - 覆盖文件放进了自定义命名空间 → 成了新表，结构不会引用；
   - 箱子 JSON 没放 / 没重载 → 物品掉出来了但打开报错；
   - MC 版本升级后忘记重新合并 → 覆盖文件把新版原版表打回旧版掉落。

## 7. 随机纪律说明（形态 B 冻结背景）

本注入路径的掷骰 = **原版战利品表 RNG**（结构/世界种子派生），与模组自身随机纪律不同：实体掉落、
钓鱼（`fishing_rate`）、容器首开（`chest_rate`）与开箱抽取全部走 CSPRNG 种子派生，且 serverSeed
永不出服（见 `docs/archive/2026-09-13-随机抽奖算法审查与修复报告.md`）。形态 C 是服主自选的数据包
约定——注入项是否接受原版 RNG，由服主自行决定，模组不干预掷骰；若未来模组侧直接向战利品表注入
（形态 B，`BoxLootTableEvent` 事件名已预留），须先就上述纪律冲突另行拍板（`ROADMAP.md` RP-04
决议记录）。

## 8. 平台覆盖

纯数据包约定、零模组代码参与 → 九平台一致（NeoForge / Forge / Fabric × 1.18.2–26.2），差异仅
§3 时代矩阵。箱子注册表按登录包服务端同步，客户端无需 `config/csbox/` 数据（模组版本一致即可）。