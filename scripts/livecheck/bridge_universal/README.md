# CS2 Box LiveBridge（Universal / 反射版）

面向 **9 个 MC 平台** 的 LiveCheck 测试观察/控制模组：一个不引用任何 Minecraft / loader / csgobox 类型的共享 Java core + 9 个极薄的 loader bootstrap + 各平台 metadata。HTTP 接口与 `scripts/livecheck/bridge/` 的 1.21.1 专用版对齐，LiveCheck 现有场景可直接复用（`GET /health`、`GET /state`、`POST /action`）。

> 本目录是独立新增，未改动 `scripts/livecheck/bridge/`、csgobox 源码或任何 `run*` 目录。

## 1. 交付物

| 平台模块 | loader | Java | metadata | 入口 bootstrap 类 | jar (sha256 前 16 位) |
|---|---|---|---|---|---|
| `v1_21_1` | NeoForge 1.21.1 | 21 | `META-INF/neoforge.mods.toml` | `...bootstrap.v1_21_1.BridgeBootstrap` | 91f85e51b888b3d5 (57 360 B) |
| `v26_1_2` | NeoForge 26.1.2 | 25 | `META-INF/neoforge.mods.toml` | `...bootstrap.v26_1_2.BridgeBootstrap` | 44d9d987d6f37d43 (57 366 B) |
| `v26_2` | NeoForge 26.2 | 25 | `META-INF/neoforge.mods.toml` | `...bootstrap.v26_2.BridgeBootstrap` | 374c9ccb0e227a93 (57 355 B) |
| `forge_26_1_2` | Forge 26.1.2 | 25 | `META-INF/mods.toml` | `...bootstrap.forge_26_1_2.BridgeBootstrap` | 19ce82d03067a575 (57 380 B) |
| `forge_26_2` | Forge 26.2 | 25 | `META-INF/mods.toml` | `...bootstrap.forge_26_2.BridgeBootstrap` | 35513051ebd470b0 (57 370 B) |
| `forge_1_20_1` | Forge 1.20.1 | 17 | `META-INF/mods.toml` | `...bootstrap.forge_1_20_1.BridgeBootstrap` | bf6b562457ca8768 (57 331 B) |
| `forge_1_18_2` | Forge 1.18.2 | 17 | `META-INF/mods.toml` | `...bootstrap.forge_1_18_2.BridgeBootstrap` | e6f81edbb5070665 (57 333 B) |
| `fabric_1_21_1` | Fabric 1.21.1 | 21 | `fabric.mod.json` | `...bootstrap.fabric_1_21_1.BridgeBootstrap` | 2cac39954c3e1488 (57 316 B) |
| `fabric_26_1_2` | Fabric 26.1.2 | 25 | `fabric.mod.json` | `...bootstrap.fabric_26_1_2.BridgeBootstrap` | 1be807a0a309d5a8 (57 322 B) |

（`...` = `com.csbox.livebridge.universal`；完整 sha256 / 条目列表见 `build/livecheck/bridge_universal/manifest.json` 的 `modules[]`。）

**产物**（全部在 `build/livecheck/bridge_universal/`）：

```
<module>/csbox-livebridge-universal-0.1.0.jar   9 个独立可用 jar（modId = csbox_livebridge）
manifest.json                                 每个 jar 的 module/loader/bootstrap/metadata/JDK/条目/sha256/javap 校验
selftest.json                                  伪 Minecraft 反射自测（289 断言）
_core/classes/                                共享 core 编译输出（JDK17 --release 17）
_selftest/                                    自测编译与临时游戏目录
```

**源码**（`scripts/livecheck/bridge_universal/`）：

```
build.py                                     纯 Python 构建（javac + zipfile，无 Gradle）
README.md
src/core/com/csbox/livebridge/universal/core/
  BridgeCore.java     端口 / daemon HttpServer 生命周期、isClientSide()、当前 Screen 读写（含 26.2 的 gui.screen()）、csgobox 模块类解析
  BridgeHttp.java     /state /health /action、client-thread 派发（Minecraft#submit(Supplier) → 回退 execute(Runnable)+CompletableFuture）、超时
  StateCollector.java /state 全量快照（窗口/玩家/背包/各 Screen/csgobox 注册表/配置目录/mods）
  ActionExecutor.java /action 分发（屏幕输入新旧 API、命令/聊天、use_item/use_block、select_slot、open_bulk/open_screen、stop）
  Reflect.java        反射 + JSON 工具（重载匹配、构造器匹配、缺失字段容错、字段 dump）
  ItemSummary.java    ItemStack → {id,count,damage,maxDamage,name,boxId,components,customData,...}
src/bootstrap/<module>/com/csbox/livebridge/universal/bootstrap/<module>/BridgeBootstrap.java
src/resources/<module>/  META-INF/neoforge.mods.toml | META-INF/mods.toml | fabric.mod.json
selftest/run_selftest.py + selftest/src/...  伪 net.minecraft.* / 伪 csgobox + 289 断言自测
```

## 2. 架构要点

- **共享 core 零 MC 引用**：`src/core` 只 import JDK + Gson，编译时 classpath **仅 Gson jar**（JDK17 `--release 17`），因此同一份 core class 直接嵌入 9 个 jar；构建时的「只给 Gson 能编过」本身即「core 无 MC/loader 依赖」的证明。
- **loader bootstrap 极薄**：每个平台一个 `@Mod` / `ClientModInitializer` 类，只做 `if (!BridgeCore.isClientSide()) return; BridgeCore.start(module, loader);` 然后由 core 起 127.0.0.1 HTTP 服务。服务端（dedicated）不会起监听；Fabric 还额外用 `environment: "client"` + client entrypoint 双重保证。
  - NeoForge 1.21.1 / 26.1.2 / 26.2：`@Mod("csbox_livebridge")` + `(IEventBus)` 构造器（与各平台 csgobox 入口同形）
  - Forge 26.1.2 / 26.2：`@Mod` + `(FMLJavaModLoadingContext)` 构造器
  - Forge 1.20.1 / 1.18.2：`@Mod` + 无参构造器
  - Fabric 1.21.1 / 26.1.2：`implements ClientModInitializer`，`fabric.mod.json` 的 `entrypoints.client`
  - `isClientSide()` 本身也走反射：NeoForge 26.x `FMLEnvironment.getDist()` / 旧版 `FMLEnvironment.dist` 字段 / Fabric `FabricLoader.getInstance().getEnvironmentType()`（不 import 任何 loader 类，这就是 26.x 的 `dist` 字段改成 `getDist()` 也能编译通过的原因）。
- **反射而非编译绑定**：所有 MC / csgobox 访问都按名字查类、字段、方法；缺字段/缺方法给 `null`（或空数组），不会让 /state /action 整体失败。
  - csgobox 模块段不写死在 core：bootstrap 传入本 jar 的 module（`v1_21_1` / `v26_1_2` / `forge_26_1_2` / `fabric_26_1_2` / ...），core 先试该 module，再扫描 9 个已知段；
  - csgobox 公共类（`com.reclizer.csgobox.box.PriceTableRegistry` / `box.text.TextBlocksRegistry`）跨平台同名。

### 跨版本差异的适配点（全部反射）

| 差异 | 处理（源码位置） |
|---|---|
| 26.x 输入事件 record `MouseButtonEvent(double,double,MouseButtonInfo)` / `MouseButtonInfo(int,int)` / `KeyEvent(int,int,int)`，`mouseClicked(MouseButtonEvent,boolean)`、`mouseReleased(MouseButtonEvent)`、`keyPressed(KeyEvent)` | `ActionExecutor`：先按 26.x 精确签名找方法并反射 new 事件，找不到才走旧版 `mouseClicked(double,double,int)` / `keyPressed(int,int,int)`；`mouse_down/up/click` 自动二选一（`newMouseEvent`） |
| `mouseScrolled`：1.21.1+/26.x 4 参数；1.18.2/1.20.1 3 参数 | 先找 4 参数方法，否则 3 参数传 dy |
| 26.2 无 `mc.screen` 字段、无 `setScreen`，改 `mc.gui.screen()` / `mc.setScreenAndShow(Screen)` | `BridgeCore.currentScreen()`：先读 `screen` 字段，MISSING 再读 `gui` 字段并调 `screen()`；`setScreen()` 先 `setScreen` 再 `setScreenAndShow` |
| 26.x `Inventory` 无 public `items`/`selected`；`armor`/`offhand` 字段消失 | `StateCollector.invItems()`：先 field `items`，失败/非列表再 `getNonEquipmentItems()`；selected 先 field `selected` 再 `getSelectedSlot()`；armor/offhand 字段不存在时给 `[]`（见限制） |
| `ResourceKey.location()` → 26.x `Identifier identifier()` | 先调 `location()`，MISSING 再调 `identifier()` |
| `Window.getGuiScale()` 返回 double（旧）或 int（26.x）；26.x 无 `getWindow()` 改 `handle()` | Window 只调 `getGuiScale/getGuiScaledWidth/Height/getWidth/getHeight/getScreenWidth/Height/getX/getY`（9 平台都在，javap 已核）；`window_x/y` 用 `getX/getY`，`window_width/height` 用 `getScreenWidth/Height`（不再直接调 GLFW；26.x 的 handle() 不参与） |
| `MultiPlayerGameMode.useItem/useItemOn` 参数个数：1.18.2 为 3/4 参数（带 `ClientLevel`），其余 2/3 参数 | 先找 2 参数 `useItem`，再 3 参数；`useItemOn` 先 3 参数再 4 参数 |
| 1.18.2 无 `ClientPacketListener.sendCommand/sendChat`，只有 `send(Packet)`；`ServerboundChatPacket(String)` 仅 1.18.2 有 | `doCommand/doChat`：先 `sendCommand/sendChat(String)`；没有则反射 `new ServerboundChatPacket(String)`（command 带前导 `/`）+ `send(Packet)`；其它版本不会走到此分支 |
| `ServerboundSetCarriedItemPacket(int)` 全版本一致 | 反射构造后 `send(Packet)`；selected 写入先 `setField("selected")` 并回读校验，失败/Bug 则 `setSelectedSlot(int)` |
| 1.18.2/1.20.1 物品 box id 在 NBT `csgobox:box_id`，无 DataComponents | `ItemSummary`：有 `getComponents()` 走 1.21+ 组件遍历；否则 `getTag()` → `getString("csgobox:box_id")` 放进 `components["csgobox:box_id"]`（livecheck 的 `box_id_of()` 在旧平台也能用） |

## 3. HTTP API（与 1.21.1 bridge 对齐）

- 端口：`-Dcsbox.livebridge.port` → env `CSBOX_LIVEBRIDGE_PORT` → 默认 41521；`0` 表示临时端口（自测用）。只绑 `127.0.0.1`；HttpServer daemon 线程，不会阻止 JVM 退出；仅客户端启动。
- `GET /health`（不派发客户端线程）：`ok, mod, version, port, module, loader, start_error?, mc_available, mc_running, screen_open, screen_class, lastError`。
- `GET /state`（客户端线程 `submit(Supplier)`，失败回退 `execute(Runnable)+CompletableFuture`，默认 30s，`?timeoutMs=` 可调）：
  - 顶层：`ok, timestamp_ms, port, mod_version, module, loader, fps, mc_running, guiScale, guiWidth, guiHeight, fbWidth, fbHeight, window_screen_width/height, window_x/y/width/height, screen_open, screen_class, screen_simple_class, screen_type, screen_title, screen_width, screen_height, screen_snapshot, inWorld, dimension, gameTime, dayTime, player, hotbar[9], inventory[36], armor, offhandItems, inventorySummary{counts,totalItems,occupiedSlots,items}, csgobox, mods, mod_count, mods_error?, lastError, last_action`。
  - `player`：`name, uuid, x, y, z, yaw, pitch, gamemode, creative, spectator, selectedSlot, health, maxHealth, foodLevel, experienceLevel, onGround, mainHand, offhand`。
  - 物品摘要：`{empty, id, count, damage, maxDamage, name, boxId, components, customData?, grade?, slot?}`；hotbar 另有 `hotbarSlot`；`boxId` 为 `ItemCsgoBox.getBoxId(ItemStack)` 的 toString（非箱/空槽为 null）；`components` 含 `csgobox:box_id`（旧平台从 NBT 映射），1.21+ 同时遍历 DataComponentMap。
  - `screen_snapshot` 按类型：`CsboxScreen`（syncRequestId/expectedBoxId/openClicked/boxEmpty/hint/hintTicks/page/boxKeyCount/pityRemaining/itemsList[...grade]/gradeList/itemCount，另有 renderableCount/pageCount/inspectMenu/rightClickedItem/... 兼容字段）；`TerminalScreen`（stateReceived/terminalUid/closeSynced/requestId/nowMs/offerEntryCount/pendingBuyWear/model{...}/status/round/cap/pending 顶层别名/actionBar{...}/chatRegion/offerRegion/bottomRow/confirmDialog{open,waiting,state,confirmX..H,cancelX..H,price,basePrice,wearVal,itemStack?}）；`WeaponCrateScreen`（query/page/menu{clientTotalStored,clientPageCount,clientStacks[],clientCounts[],clientStackCount,clientStacksNonEmpty}）；`CsboxBulkOverviewScreen`（boxCount/keyCount/openableCount/...）；`CsboxBulkResultScreen`（allItems/allGrades/itemCount/cursor/showAllItems + grid*）；`TerminalBootScreen`（itemsList/itemCount/boxEmpty/...）；`CsboxProgressScreen`（type + 可选字段）；未知屏 `{type,class,menu_class?,containerId?}`。
  - `csgobox`：`boxes[{id,name,type,keyItem?,terminal?,enabled?,gradeCount?}], boxCount, priceCount, priceHash, quoteCaps[], priceEntries{}, priceEntryCount, textBlocks[{when:{items,boxes,grades}, lines:[{text,style?}]}], textBlockCount, configDir, csboxConfigDir, csboxConfigDirExists, configFiles[]（相对 config/csbox、正斜杠、排序）, configFileCount, configFileDetails[], error, errors[]`。`configDir` 来自 `mc.gameDirectory/config`（缺失时回退 FMLPaths.CONFIGDIR / Fabric getConfigDir）。
  - `mods`：反射 NeoForge/Forge `ModList.get().getMods().getModId()` 或 Fabric `FabricLoader.getAllMods().getMetadata().getId()`；失败 `[]` + `mods_error`。
- `POST /action`：`{action,...}` → `{ok:true, action, result:{...}, at_ms}` 或 `{ok:false, action, error, at_ms}`。支持 `command, chat, click, mouse_down, mouse_up, mouse_move, scroll, key, close, use_item, use_block, select_slot, open_bulk, open_screen, stop`，语义/字段同 1.21.1 bridge README。
  - 每个屏幕/交互类动作的 `result` 都带 `screen_after`（全限定类名）+ **`screen_after_simple`（简类名）**；`/action` 响应封套也把这两个字段提升到顶层。
  - `open_bulk` 默认类 = 本 jar 的 `com.reclizer.csgobox.<module>.gui.CsboxBulkOverviewScreen`；`open_screen` 传入不含 `.` 的名字时自动补同一前缀。
  - 26.x 修饰键：`click/mouse_down/mouse_up` 支持可选 `modifiers`（默认 0），传给 `MouseButtonInfo(button, modifiers)`。
  - `stop`：响应发出 300ms 后停 HTTP 服务（与 1.21.1 版相同）。

## 4. 构建与验证

```bash
python scripts/livecheck/bridge_universal/build.py               # 全 9 平台 + javap 校验 + 自测
python scripts/livecheck/bridge_universal/build.py --module v26_1_2   # 单模块（可与另一个 --module 连用）
python scripts/livecheck/bridge_universal/build.py --no-javap --no-selftest   # 只编译/打包
python scripts/livecheck/bridge_universal/selftest/run_selftest.py            # 只跑伪 MC 自测
```

- **classpath 来源**：严格用 `build/livecheck/cp-<module>.txt` 中 `LC_CP_BEGIN` 与 `LC_CP_END` 之间的一行（分号分隔），不扫 `~/.gradle`、不启动 Gradle。
- **JDK**：`forge_1_18_2/forge_1_20_1` → JDK17 `--release 17`；`v1_21_1/fabric_1_21_1` → JDK21 `--release 21`；其余 26.x → JDK25 `--release 25`（**不带 `--enable-preview`**，因只用常规 loader 类；已编译通过）。core 统一 JDK17 `--release 17`（Gson-only classpath）。可用 `--jdk17/--jdk21/--jdk25` 或 env `CSBOX_JDK17/21/25` 覆盖默认路径。
- **每个 jar 的 zip 校验**（`build.py:validate_jar`）：`testzip()`、必需条目（MANIFEST、6 个 core class、metadata、bootstrap class）、MANIFEST 里的 `LiveBridge-Module/Loader/Bootstrap`、metadata 的 modId/entry/loaderVersion（见下）、bootstrap class 常量（`@Mod` / `ClientModInitializer` 等）、core 的 modId。
  - **loaderVersion 断言**：NeoForge 1.21.1 = `[4,)`；NeoForge 26.x = `[11,)`（javafml loader 版本，**不是** MC/NeoForge 26.1/26.2；`neoforge` 依赖的 `versionRange` 仍为 `[26.1,)` / `[26.2,)`）；Forge 26.1.2 = `[64,)`、26.2 = `[65,)`、1.20.1 = `[47,)`、1.18.2 = `[40,)`；Fabric 校验 `id`、`environment: client`、`entrypoints.client` 指向 bootstrap。
- **javap API 存在性校验**（`build.py:javap_api_checks`，每模块 18–19 项，全部通过）：对真实 runtime jar 的 `javap -p` 核对 `Minecraft(getInstance/getWindow/isRunning/stop/字段…)`、`BlockableEventLoop.submit(Supplier)/execute(Runnable)`、`GuiEventListener` 输入方法、`Screen.getTitle/onClose`、`Inventory.getNonEquipmentItems/getSelectedSlot`、`ResourceKey.location/identifier`、`ClientPacketListener.sendChat/sendCommand/send`、`MultiPlayerGameMode.useItem/useItemOn/getPlayerMode`、`ServerboundSetCarriedItemPacket(int)`、`BlockHitResult(Vec3,Direction,BlockPos,boolean)`、`Window` 各 getter；26.x 额外核对 `MouseButtonEvent/MouseButtonInfo/KeyEvent` 构造器，旧平台核对它们**不存在**、`GuiEventListener.mouseScrolled` 为 3 参；26.2 核对 `Minecraft` 有 `gui;` + `setScreenAndShow` 且**没有** `screen;`/`setScreen`。csgobox 的 `ItemCsgoBox.getBoxId`/`BoxRegistry.getAll`/`PriceTableRegistry.get/quoteCaps`/`TextBlocksRegistry.get` 也做 javap；当前若该模块 classpath 里的 csgobox 编译输出缺失则记 `skipped`（不误报失败；例如本轮 v26_2 的 build 输出尚未生成，其它 8 模块 csgobox 检查均 ok）。
- **伪 Minecraft 反射自测**（`selftest/`，289 断言全过，报告 `selftest.json`）：用同名伪类（`net.minecraft.client.Minecraft`、`MouseButtonEvent/KeyEvent`、`Direction/BlockPos/Vec3/BlockHitResult/InteractionHand`、`ServerboundChatPacket/ServerboundSetCarriedItemPacket` + 伪 csgobox 注册表/屏幕）运行**真实** `BridgeCore` HTTP 服务 + `StateCollector` + `ActionExecutor`：
  - CsboxScreen / TerminalScreen / 旧式 inventory 快照字段断言（含 `expectedBoxId` Optional、`itemsList.grade`、`boxId`、components `csgobox:box_id`、`armor/offhand`、`selected`、inventorySummary counts）；
  - 26.x 事件路径的 click/key/4 参 scroll/mouse_down/up/move，旧式 int/double 屏的 click/key/3 参 scroll；`close`；
  - `use_item`/`use_block` 现代 2/3 参路径 + 1.18.2 3/4 参路径，BlockHitResult 命中点/方向校验；`select_slot`（`getSelectedSlot/setSelectedSlot` 回退 + 包发送）；`command`/`chat` 的 modern 与 legacy（`ServerboundChatPacket(String)`）两条路径；`open_bulk`/`open_screen`（含无参构造）；`stop`；错误/未知 action/非法 face 的 `ok:false` 路径；
  - **26.2 Screen 路径**：仅 `gui.screen()` + `setScreenAndShow(Screen)` 的伪 MC 对象 → `BridgeCore.currentScreen()/setScreen()` 正确；以及 1.21.1 的 `screen` 字段 + `setScreen` 路径。
- **注意**：`build.py` 不是幂等字节级构建（zip 内含 mtime）；重复构建 sha256 可能变化。`manifest.json` 的 sha256 以最后一次构建为准。

### 最近一次构建

- core：6 个源文件，JDK17 `--release 17`，仅 Gson classpath（Gson 2.10.1 from `cp-v1_21_1`），0 error；核心源码哈希在 `manifest.json.core.sources`。
- 9/9 jar 编译 + zip 校验通过；9/9 模块 javap API 校验 0 problems；`selftest.json`：`ok=true, passed=289, failed=0`。
- 首轮实际加载反馈：NeoForge 26.x 的 `neoforge.mods.toml` `loaderVersion` 曾写成 `[26.1,)`（误把 NeoForge 版本当 javafml loader 版本）→ 已改为 `[11,)` 并重编 `v26_1_2`/`v26_2`；`build.py` 之后加了 loaderVersion 断言，同时把 v1_21_1 的 `loaderVersion` 从 `[21.1,)` 改为正确的 `[4,)`（依赖 `versionRange` 不变）。

## 5. 已知限制 / 未实证的反射点

**未在真实客户端验证**（本轮明确不启动真实客户端/Gradle；以下由 lead 的 dev runClient 实测）：

- 9 个 jar 在 dev runClient 的**加载**、`@Mod`/`client entrypoint` 调用、`isClientSide()` 判定、HTTP 监听与真实 MC 的 `submit(Supplier)` 派发尚未实测（仅编译 + javap + 伪类自测）。
- 真实 MC 中私有字段的可访问性（`setAccessible`）：`Inventory.selected`（26.x 有 `getSelectedSlot` 回退）、`player.experienceLevel`（若不可读就为 null）、csgobox 屏幕私有字段（1.21.1 参考 bridge 已证明 csgobox 侧可读，但 26.x/old 平台未逐一实测）。如果某些平台的私字段访问被模块系统拒绝，`errors` 会记录，但字段值为 null。
- 屏幕里的 `inspectMenu`/`acceptedKeys`/`chatRegion`/`offerRegion`/`bottomRow`/`gridConsolidated` 等是「对齐参考版的加分字段」，字段缺失时给 null/空，不保证 9 平台逐项非空。LiveCheck 场景实际依赖的字段（snapshot 的 itemCount/status/pending/actionBar/confirmDialog/menu/boxCount 等）已覆盖。
- `gameTime`/`dayTime`：**26.x 为 null**——26.x 的 `Level` 已无 `getGameTime()/getDayTime()`（改为 `getOverworldClockTime()/getDefaultClockTime()/clockManager()` 的时钟体系），本轮未映射；1.18.2–1.21.1 正常。
- `armor` / `offhandItems`：**26.x 为 `[]`**，`inventorySummary` 在 26.x 只统计 36 个非装备槽（1.18.2–1.21.1 为 36+4+1 并含 `armor`/`offhand` 区域）。LiveCheck 关注 36 格/热栏，不受影响。
- 不同平台缺失的参考字段：`hintTicks` 在 forge_26.x / forge 1.20.1 / 1.18.2 为 null（源码无此字段）；`pendingBuyWear` 在 26.x 与 forge 1.20.1/1.18.2 为 null；`itemCount` 不读字段而是由列表长度计算（参考版同）；`CsboxProgressScreen` 只保证 type + 部分可选字段。
- `window_x/y/width/height` 来自 `Window#getX/getY/getScreenWidth/getScreenHeight`（非直接 GLFW `glfwGetWindowPos/Size`；26.x `Window.handle()` 未用）。数值在逻辑上应与原 GLFW 读数一致，但没在真机对比。
- `open_screen` 的简名补全、`open_bulk` 默认类使用**本 jar 声明的 module**；如果同一个 `run*` 目录装了不匹配的 bridge jar + csgobox jar，`BoxRegistry` 会扫描兜底，但简名 open 可能找不到类。
- Fabric `fabric.mod.json` 的 `depends.minecraft` 用 `~1.21.1` / `~26.1.2`（与 csgobox 同）；Forge 26.x 的 `loaderVersion` 用 Forge 版本段 `[64,)`/`[65,)`（与 csgobox 元数据一致）。
- 旧平台（1.18.2/1.20.1）`components` 只映射 `csgobox:box_id`，`customData` 是整个 CompoundTag 的字符串（非 SNBT 规范序列化）；其它 NBT 组件键不会展开。
- 1.18.2 `ServerboundChatPacket(String)` 路径仅在 modern `sendCommand/sendChat` 不存在时触发；若 1.20.1+ 的 future 版本去掉 `sendChat` 且 `ServerboundChatPacket` 只有带签名构造器，此 fallback 会报错（当前 9 平台均不需要）。
- `click/key` 直接调 Screen 的公开输入方法（不走 `MouseHandler`/`KeyboardHandler`）；与原 1.21.1 版相同。26.x 下 `screen.mouseMoved` 的 hover 效果依赖 screen 自己实现 `mouseMoved`（GuiEventListener 默认实现仍在）。
- `stop` 之后 HTTP server 300ms 关闭；若想再查询只能重启客户端。

## 6. 给 lead 的最小使用方式

1. 把对应平台的 jar 复制到该平台 dev run 的 `mods/`（文件名任意，如 `csbox-livebridge-universal-0.1.0.jar`）；同一时刻只放一个平台 jar（都声明 modId `csbox_livebridge`）。
2. 启动 dev runClient（可加 `-Dcsbox.livebridge.port=xxxx` 或 env `CSBOX_LIVEBRIDGE_PORT`）。
3. `curl http://127.0.0.1:41521/health` → 看 `module/loader/mc_available/mc_running`；`GET /state`；`POST /action`。现有 `scripts/livecheck` 的 client_session 直接可用。
4. 若加载失败看日志 `[csbox_livebridge] ...`；HTTP 启动失败会在 `/health` 的 `start_error` 里（若服务都没起，看 stderr）。

### 快速验证命令（本机、无需真客户端）

```bash
python scripts/livecheck/bridge_universal/build.py
python - <<'PY'
import json, zipfile, hashlib
m = json.load(open('build/livecheck/bridge_universal/manifest.json', encoding='utf-8'))
print(len(m['modules']), m['selftest']['ok'], m['selftest']['passed'])
for x in m['modules']:
    z = zipfile.ZipFile(x['jar']); assert z.testzip() is None
    print(x['module'], x['loader'], x['bootstrap'], x['jar_size'])
PY
```