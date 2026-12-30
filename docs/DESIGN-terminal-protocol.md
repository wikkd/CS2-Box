# 设计：终端机谈判 → 通用 NPC 交互协议

> 状态：**阶段 1 已落地（2026-12-30，九平台同步）**。军火商职业村民可直接发起
> 终端式 5 轮谈判：普通右键村民打开 `TerminalScreen` 并拦截原版交易界面，潜行右键
> 保留原版交易。阶段 2（发起方接口化 / `INegotiationProvider`）与阶段 3（Citizens
> 等生态桥）仍为后续方向，本文档第 5 节记录本期定案。

## 1. 现状（已核实源码）

- `TerminalSessionManager`（九平台薄 facade）委托 common `mcshared` 的
  `TerminalSessionManagerCore`：静态 `ConcurrentHashMap`，键 `玩家UUID:session_uid`。
- `TerminalSession` = common `NegotiationModel`（平台无关状态机）+ 5 轮
  `TerminalRoundData` + 10 槽位物品。
- 生命周期：`PacketTerminalOpen` 取锁 → `Reject/Buy/Close` 服务端强制推进 →
  `isFinished()`（CLOSED/FAILED）释放锁；物品模式三终态销毁终端机物品。
- 落盘 `TerminalStateStore`（`world/csgobox/terminal_state.bin`，**VERSION=3 不变**）。
- 军火商职业村民仍保留原版固定交易表（潜行右键可进入），与谈判并行存在。

## 2. 已落地：阶段 1（村民军火商谈判化）

### 2.1 会话 uid 约定

- `TerminalSessionCore.VILLAGER_UID_PREFIX = "villager:"`；`villagerUid(UUID)` 生成
  `villager:<实体UUID>`，`isVillagerUid(String)` 判别。
- 村民会话与物品会话**共用同一会话表与落盘格式**：键仍是 `playerUuid:uid`，
  因此同一玩家对同一村民的谈判可跨退出/重登恢复，两个玩家找同一村民互不阻塞；
  前缀含冒号但 `TerminalStateStore` 逐字段读写 playerUuid / uid，不拆键，安全。
- `create`/`fromSnapshot` 签名与 `VERSION=3` 快照完全兼容；旧存档中的物品会话
  行为不变，旧档不会产生村民记录（仅新开村民谈判时写入）。

### 2.2 核心服务（`TerminalSessionManagerCore`）

- `getOrCreateVillager(ServerPlayer, String villagerUuid, String boxId)`：校验
  `boxDefinitionOf(boxId)` 后按物品会话同款逻辑创建/复用会话；不写物品 owner 盖章。
- `activeOwnerName` 对 `villager:` uid 直接返回 `null`（村民谈判无物品、按玩家隔离）。
- `destroyTerminal` 对村民会话**只清 `OPEN_UID`、`dirty=true`，在线时发
  `csgobox.terminal.sys.timeout`**，不扫描/清零背包，不写 `DESTROYED_UIDS`。
- 新增 `openUidOf(playerUuid)` / `isVillagerUid(uid)` 供各平台包解析「当前打开屏
  绑定的会话」。

### 2.3 平台 facade 与村民解析（九平台）

- `TerminalSessionManager.getOrCreateVillager(ServerPlayer, int entityId)`：校验实体
  存在、存活、非 removed、与玩家距离平方 ≤ 16²，再经
  `ModVillagers.terminalBoxFor(villager)` 解析该村民当前售卖的箱子 id。
- `ModVillagers` 公开 `isArmsDealer(Villager)` 与 `terminalBoxFor(Villager)`：
  legacy 四平台用 `VillagerBoxSell.resolve(seed, true, config(), PriceTableRegistry.get())`，
  26.x 五平台用 `ArmsDealerPriceProvider.config()`，返回该村民的 `ResourceLocation`/`Identifier`
  箱子 id（非军火商或解析失败返回 null）。
- `TerminalSessionManager.openUidOf` / `isVillagerUid` 透传核心。

### 2.4 协议变更（`PacketTerminalOpen`）

- 记录扩展为 `(ItemStack terminalStack, long requestId, int villagerEntityId)`；
  保留兼容构造 `(terminalStack, requestId)`（`villagerEntityId=0`，物品模式）。
- 线格式：`optional ItemStack + long requestId + varInt villagerEntityId`。
- 服务端分支：
  - `villagerEntityId > 0`：走 `getOrCreateVillager`；成功则 `bindOpen` +
    `PacketTerminalState.fromSession`，失败回 `PacketTerminalState.unreachable(null, null, requestId)`。
    村民模式不读主手物品、不校验 `ItemTerminal`。
  - 否则维持原物品模式全流程（主手 `ItemTerminal`、destroyed uid、owner 锁、空定义回 `empty`）。
- `PacketTerminalReject` 与 `PacketTerminalBuy`（26.x 为 `service/TerminalBuyService`）：
  - 统一按 `openUidOf(playerUuid)` 解析当前绑定会话；物品模式仍校验主手 `ItemTerminal`、
    sentBox 与 held uid，村民模式跳过主手物品校验，Buy 的源箱取 `session.boxId()`。
  - 失败（`FAILED`）与成功购买：物品模式销毁/清零终端机与触发成就，**村民模式不碰物品**；
    两分支都会 `removeByUid` + `clearOpenIf`。`TerminalBuyAttemptEvent`、
    `TerminalStockManager`、`TierStockManager`、`BOX_ID` 等供货判定统一用解析出的 `heldBox`。
- `PacketTerminalClose` 不区分模式：按 uid 查会话并校验 `isOpenBinding`。

### 2.5 客户端界面（九平台 `TerminalScreen`）

- 新增 `TerminalScreen(int villagerEntityId, Component villagerName)`；内部持有
  `villagerMode = villagerEntityId > 0`。
- `sendOpen()` 统一发送带 `villagerEntityId` 的 `PacketTerminalOpen`；`init()` rearm
  复用同一入口。
- `onTerminalState` 村民模式跳过 `terminalStack` boxId 与 state.boxId 的匹配校验
  （仍校验 `requestId` 匹配），其余恢复流程与物品模式一致。
- Buy 发送的 `terminalStack` 在村民模式为 `ItemStack.EMPTY`（服务端忽略）。
- `BoxScreenOpener.openVillagerTerminal(Villager)`：播 `ModSounds.TERMINAL_OPEN_UI`，
  下一 tick `mc.execute(() -> mc.setScreen(new TerminalScreen(entityId, name)))`。

### 2.6 交互入口（九平台，服务端权威）

- 统一规则：**非潜行 + 目标为军火商职业村民 → 打开谈判界面并拦截原版交易；
  潜行右键放行原版交易界面**。是否军火商由服务端权威校验（`getOrCreateVillager`
  在收到 Open 包时重新校验实体、距离与可售箱子）。
- NeoForge（`v1_21_1` / `v26_1_2` / `v26_2`）与 Forge（`forge_1_18_2` / `forge_1_20_1`）：
  `ModEvents` 监听 `PlayerInteractEvent.EntityInteractSpecific`，命中时客户端开屏，
  并 `setCanceled(true)` + `setCancellationResult(InteractionResult.SUCCESS)`。
- Forge 26（`forge_26_1_2` / `forge_26_2`）：同款 `EntityInteractSpecific`，监听方法
  返回 `boolean`（eventbus 7 的 `CancellableEventBus` Predicate 约定），返回 `true`
  即取消，同时设置 `setCancellationResult(InteractionResult.SUCCESS)`。
- Fabric（`fabric_1_21_1` / `fabric_26_1_2`）：客户端半在
  `CsgoBoxClient.registerClientEvents()` 的 `UseEntityCallback`（命中时开屏并返回
  `FAIL` 阻止发包）；服务端半在 `ModEvents.registerListeners()` 的
  `UseEntityCallback`（非潜行军火商返回 `FAIL` 取消原版交互，其余 `PASS`）。

### 2.7 不变量

- **只有合法会话能销毁对应物品**：村民会话永不清零/销毁任何物品；物品模式维持
  原主手校验、owner 锁与 destroyed-uid 语义。
- 村民会话超时只释放会话与 open 绑定，不产生 `DESTROYED_UIDS` 残留。
- 开屏与购买/拒绝均以服务端 `OPEN_UID` 绑定为准，伪造 entityId / uid / 轮次被拒绝。

## 3. 阶段 2：会话服务解耦（后续方向，未落地）

- `INegotiationProvider`（发起方适配器）：`sessionKey()` / `buildOffers()` /
  `onResolve()` / `onDestroy()`。
- `NegotiationSession`：`open → offer → resolve → destroy` 生命周期。
- `NegotiationService`：取代静态 Manager 的静态 `ConcurrentHashMap`（包一层接口）。
- 落盘新增 `initiatorType` 判别字段（VERSION=3 已有字段级兼容，可直接扩展）。
- `PacketTerminal* → PacketNegotiation*`：common 层保留旧类作 deprecated 包装，
  兼容旧 packet ID。
- 本期已通过 `isVillagerUid` 分派完成阶段 2 的核心语义（发起方差异集中在
  开屏入口 / boxId 解析 / 销毁策略三处），接口化收益主要是第三方扩展面。

## 4. 阶段 3：生态桥接（可选，未排期）

- Citizens2：`NPCRegistry` + 右键拦截 → 调 `NegotiationService.open`。
- Custom NPCs / 其它对话模组：事件桥（KubeJS 三事件模式复用）。

## 5. 本期 RFC 评审问题定案

1. **阶段 1 是否先做**：先做阶段 1（本次落地），以最小改动验证村民谈判体验与九平台
   同步成本，再评估接口化。
2. **协议命名**：保留 `PacketTerminal*` 名称，不引入 `PacketNegotiation*`；通过
   `villagerEntityId` / `villager:` uid 前缀扩展语义，避免无谓兼容负担。
3. **会话键**：保留 `player:uid`；村民 uid 使用稳定前缀 `villager:<实体UUID>`，
   物品 uid 维持原随机盖章，两者空间不相交。
4. **落盘格式**：保持 `VERSION=3` + 字段兼容，不升版本；村民会话随同现有快照读写。

## 6. 风险与边界

- 与「终端机与普通箱严格分离」不变量：村民场景无物品销毁（已由 `!villagerMode`
  守卫与核心 `destroyTerminal` 分支保护），风险最低。
- 九平台同步成本线性翻倍：本次已按基准 `v26_1_2` + 镜像/移植脚本 + 手工适配完成，
  后续任何 packet 字段变更仍需九平台对齐。
- 村民交易与谈判并存：潜行右键保留原版固定交易表，普通右键走谈判 UI；若需二选一
  可通过配置项开关（本期未加）。
