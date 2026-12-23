# CS2 Box LiveBridge — livecheck 测试观察模组

独立、仅客户端的 NeoForge 1.21.1 测试用模组（**不修改 csgobox 源码、不依赖 Gradle**），供 livecheck 黑盒测试在真实客户端里观察 UI/背包状态并驱动真实输入。

- 模组 id：`csbox_livebridge`（0.1.0），入口类 `com.csbox.livebridge.LiveBridge`（`@Mod("csbox_livebridge")`，构造器 `(IEventBus)`）
- 产物：`build/livecheck/bridge/csbox-livebridge-0.1.0.jar`
- 源码：`scripts/livecheck/bridge/src/main/java/com/csbox/livebridge/*.java`、`src/main/resources/META-INF/neoforge.mods.toml`
- 构建脚本：`scripts/livecheck/bridge/build.py`；构建证据：`build/livecheck/bridge/build-info.json`
- 监听：`http://127.0.0.1:41521`（仅本机回环）；`-Dcsbox.livebridge.port=NNNN` 或环境变量 `CSBOX_LIVEBRIDGE_PORT` 可改；`port=0` 时由系统分配（实际端口见启动日志 `[csbox_livebridge] LiveBridge HTTP API listening on ...` 与 `/health` 的 `port`）
- 仅物理客户端启动：`FMLEnvironment.dist != Dist.CLIENT` 时构造器直接返回；dedicated server 上不会开端口

## 1. 构建

```powershell
python scripts\livecheck\bridge\build.py
```

依赖：Python 3（仅标准库）与 JDK 21 的 `javac`（默认 `C:\Users\FrostStarInquire\.jdks\ms-21.0.9`，可用 `--jdk` 或 `CSBOX_JDK` 覆盖）；Minecraft 目录默认 `D:\minceraft\.minecraft`（`--mc-root` / `CSBOX_MC_ROOT`）。可选参数：`--libraries`、`--csgobox-jar`、`--out`、`--build-dir`。

classpath 顺序（先显式、后全部库 jar）：

1. `<libraries>/net/minecraft/client/1.21.1-20240808.144430/client-1.21.1-20240808.144430-srg.jar`
2. `<libraries>/net/neoforged/neoforge/21.1.268/neoforge-21.1.268-universal.jar`
3. `<libraries>/com/google/code/gson/gson/2.10.1/gson-2.10.1.jar`
4. `<libraries>/net/neoforged/fancymodloader/loader/4.0.45/loader-4.0.45.jar`
5. `<libraries>/net/neoforged/mergetool/2.0.0/mergetool-2.0.0-api.jar`
6. 已安装的 `<mc-root>/versions/1.21.1-NeoForge/mods/csgobox-1.21.1-2.1.0.jar`（仅作 classpath 证据；源码对 csgobox 全部反射，零编译期依赖）
7. `<libraries>/**/*.jar` 其余全部 jar（排除其他版本的 client/neoforge/gson/loader/mergetool 与 sources/javadoc jar，避免同名类先命中旧版本）

编译：`javac -J-Duser.language=en -J-Duser.country=US @build/livecheck/bridge/_javac.args`，参数为 `--release 21 -proc:none -encoding UTF-8 -Xlint:all,-processing,-serial,-classfile,-options,-path`。随后用 Python `zipfile` 打包（`META-INF/MANIFEST.MF` 在首位 + 资源 + class），并自动校验：`META-INF/neoforge.mods.toml` 存在且声明 `modId="csbox_livebridge"` / `modLoader="javafml"`；`com/csbox/livebridge/LiveBridge.class` 存在且引用 `net/neoforged/fml/common/Mod` 与 mod id；`zipfile.testzip()` 无损坏；再用 `javap -p` 校验入口类。任何一项失败脚本非零退出。

### 构建踩坑记录

- **Windows 命令行长度**：全部库 jar 拼出的 classpath 约 60KB，直接作为参数会报「文件名或扩展名太长」。`build.py` 把参数写入 `@argfile` 交给 javac（路径用正斜杠+双引号）；`javap` 不支持 `@argfile`，调试时用精简 classpath（client srg + neoforge universal + gson 即可看 MC 签名）。
- **`libraries/` 混装多版本**：目录里同时有 1.20.1 / 1.21.1 client、Forge 26.x、NeoForge 21.1.250 与 21.1.268、多个 gson/authlib/guava。显式 jar 必须排在前面，并按路径排除其它版本，否则 javac 会解析到旧版类（例如旧 `com.mojang.authlib.GameProfile` 没有新版访问器）。
- **authlib 的 `GameProfile` 访问器跨版本不同**：编译期不要调 `GameProfile.getName()`（当前选中版本是 record 风格 `name()`，会报 cannot find symbol）。玩家名用 `Player.getScoreboardName()`（回退再反射 `name`）。
- **javac 自动跑注解处理器**：classpath 里带 Mixin/Sponge 注解处理器，会打印 Note 甚至报错；加 `-proc:none` 关闭。
- **`[path] bad path element ... forge/26.x/libraries/...` 警告**：这些不是 classpath 列表里的项，而是 Forge jar 的 `MANIFEST Class-Path` 引用了不存在的内嵌库；加 `-Xlint:-path` 静默。另有 `Cannot find annotation method 'value()' in type 'Contract'` 来自 MC 类上的 JetBrains 注解，加 `-Xlint:-classfile` 静默。两者均无害。
- **`@Mod` 入口**：NeoForge 21.1 用 `javafml` + `loaderVersion="[4,)"`（FML 4.0.45），构造器 `public LiveBridge(IEventBus)` 与已安装 csgobox 完全同款；`mods.toml` 的 `[[dependencies]]` 中 `csgobox` 设为 optional（缺失时桥仍可用，只是 csgobox 快照为空并带 error）。
- **csgobox 2.1.0 与 2.1.1 类/字段不一致**：已安装 2.1.0 没有 `com.reclizer.csgobox.box.text.TextBlocksRegistry`、`WeaponCrateScreen`；2.1.1 新增。桥对 csgobox **全部反射**（0 个 csgobox import），字段缺失记 `null` / 空数组，缺类进 `csgobox.errors`；旧版缺字段不会让 /state 失败。
- **HttpServer 线程与 JVM 退出**：`HttpServer` 的 dispatcher 线程是否 daemon 取决于创建它的线程。桥在短命 **daemon** 线程里 `create/start`，dispatcher 继承 daemon 标志；worker 线程也是 daemon；因此即使不调 `/action stop`、窗口被直接关闭，HTTP 线程也不会吊住 JVM 退出。`/action stop` 仍会在响应后 300ms 主动 `server.stop(0)`。

## 2. 安装与启动

1. 把 `build/livecheck/bridge/csbox-livebridge-0.1.0.jar` 复制到客户端实例 `mods` 目录（`D:\minceraft\.minecraft\versions\1.21.1-NeoForge\mods` 或运行器使用的实例目录）；**不要**放服务端。
2. 启动真实 NeoForge 1.21.1 客户端（需同时装有 csgobox、cloth-config 等常规 mods）。
3. 确认日志出现 `[csbox_livebridge] LiveBridge HTTP API listening on http://127.0.0.1:41521`，或 `GET http://127.0.0.1:41521/health` 返回 `ok:true`。
4. 端口被占用时启动日志会打印 `[csbox_livebridge] failed to start HTTP server ...`（不会崩游戏）；`/health` 此时不可达，可换端口重启。

## 3. HTTP 约定

- 所有响应均为 UTF-8 JSON（`Content-Type: application/json; charset=utf-8`），带 `Access-Control-Allow-Origin: *`。允许 `OPTIONS`（204）。
- `GET /state`：把快照任务 `Minecraft#submit(Supplier)` 提交到客户端线程并 `.get(timeout)` 等待；默认 30s，`GET /state?timeoutMs=5000` 可改（1000–120000）。
- `POST /action`：body 为 JSON 对象；`action` 必填；可选 `timeoutMs`（或 query `?timeoutMs=`）。同样在客户端线程执行。
- 状态码：
  - `200`：/state 成功；或 /action 已执行（**动作失败也是 200**，看 `ok:false` + `error`）。
  - `400`：body 不是合法 JSON 对象。
  - `404`：路径/方法不支持（返回 `{ok:false,error:"not found: ..."}`）。
  - `503`：`Minecraft.getInstance()` 尚不可用。
  - `500`：/state 收集异常或 /action 提交/执行框架异常（`ok:false,error`，并写入 /state 的 `lastError`）。
  - `504`：等待客户端线程超时（`ok:false,error:"... timed out after Nms ..."`）。
- `POST /action` 成功：`{"ok":true,"action":"<name>","result":{...},"at_ms":<epochMs>}`；失败：`{"ok":false,"action":"<name>","error":"<msg>","at_ms":<epochMs>}`。
- 坐标：`x/y` 是 **GUI 缩放后坐标**（screen 坐标系，= 帧缓冲像素 / `guiScale`），传给 `Screen.mouseMoved/mouseClicked/mouseReleased/mouseScrolled`；`button` 0=左键 1=右键 2=中键（默认 0）。`key` 的 `keyCode/scanCode/modifiers` 为 GLFW/原版键码（Esc=256，Enter=257，E=69 等），默认 scanCode=0、modifiers=0。
- `lastError`：最近一次 /action 失败或 /state 失败的消息；下一次成功的 /action 会清除它。csgobox 缺类/缺字段只写入 `csgobox.errors`，**不**设置 `lastError`。`last_action` 为最近一次 /action 的完整返回对象（初始 `null`）。

便捷示例（PowerShell）：

```powershell
$s = Invoke-RestMethod http://127.0.0.1:41521/state
$s.screen_class; $s.screen_snapshot
Invoke-RestMethod -Method Post -Uri http://127.0.0.1:41521/action -ContentType 'application/json' -Body '{"action":"command","command":"/csbox info"}'
```

Python：

```python
import json, time, urllib.request
BASE = "http://127.0.0.1:41521"
def get_state():
    with urllib.request.urlopen(BASE + "/state", timeout=40) as r:
        return json.load(r)
def act(**kw):
    req = urllib.request.Request(BASE + "/action", data=json.dumps(kw).encode(), headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=40) as r:
        return json.load(r)
# 长按终端接受：按下 -> 等 >700ms -> 松开
ab = get_state()["screen_snapshot"]["actionBar"]
x, y = ab["acceptX"] + ab["acceptW"] / 2, ab["acceptY"] + ab["acceptH"] / 2
act(action="mouse_move", x=x, y=y)
act(action="mouse_down", x=x, y=y, button=0)
time.sleep(0.9)
act(action="mouse_up", x=x, y=y, button=0)
print(get_state()["screen_snapshot"]["confirmDialog"])
```

## 4. `GET /state` 字段

始终返回对象，`ok:true`。没有屏幕/玩家时对应字段为 `null` 或空数组。

### 4.1 顶层

| 字段 | 说明 |
|---|---|
| `ok` / `timestamp_ms` / `port` / `mod_version` | 恒为 true、采集时刻、实际监听端口（未绑定则配置端口）、`"0.1.0"` |
| `bridge_start_error` | 仅 HTTP 启动失败时出现 |
| `fps` | `Minecraft#getFps()` |
| `mc_running` | `Minecraft#isRunning()`（`/action stop` 后变 false） |
| `guiScale` | `Window#getGuiScale()`（double，如 2.0 / 3.0 / 4.0） |
| `guiWidth` / `guiHeight` | `Window#getGuiScaledWidth/Height()`（GUI 逻辑尺寸） |
| `fbWidth` / `fbHeight` | `Window#getWidth/Height()`（帧缓冲像素） |
| `window_screen_width/height` | `Window#getScreenWidth/Height()`（屏幕坐标） |
| `window_x` / `window_y` / `window_width` / `window_height` | GLFW `glfwGetWindowPos/Size`（窗口在桌面上的位置与客户区大小，屏幕坐标）；反射调用失败为 `null` |
| `inWorld` | `mc.player != null && mc.level != null` |
| `dimension` | `mc.level.dimension().location()`，如 `"minecraft:overworld"`；无世界为 null |
| `gameTime` / `dayTime` | `mc.level.getGameTime()/getDayTime()`（tick） |
| `screen_open` | `mc.screen != null` |
| `screen_class` | 当前 Screen 的全限定类名；无则 null |
| `screen_simple_class` | Screen 简单类名 |
| `screen_type` | 桥识别出的类型：`CsboxScreen` / `TerminalScreen` / `WeaponCrateScreen` / `CsboxBulkOverviewScreen` / `CsboxBulkResultScreen` / `CsboxProgressScreen` / `TerminalBootScreen` / `ArmoryRecyclerScreen` / `CsLookItemScreen` / `FirstPersonInspectScreen` / 其它简单类名；无屏 null |
| `screen_title` | `screen.getTitle().getString()`；无屏 null |
| `screen_width` / `screen_height` | `Screen.width/height`（GUI 坐标） |
| `screen_snapshot` | 见 4.3；无屏 null |
| `player` | 见 4.2；无玩家 null |
| `hotbar` / `inventory` / `armor` / `offhandItems` | 9 / 36 / 4 / 1 个槽位摘要（不论空槽都列出） |
| `inventorySummary` | `{occupiedSlots,totalItems,counts:{id:总数},items:[非空槽摘要+area]}`；occupiedSlots/totalItems 覆盖 36+4+1 槽，`counts` 合并同类物品数量 |
| `csgobox` | 见 4.4 |
| `mods` / `mod_count` | `ModList.get().getMods()` 的 modId 列表与数量；查询失败时 `mods:[]`、`mod_count:0` 并带 `mods_error` |
| `lastError` / `last_action` | 见第 3 节 |

### 4.2 物品摘要与玩家

物品摘要（`hotbar[]`、`inventory[]`、`itemsList[]`、`clientStacks[]` 等共用，来自 `ItemSummary.of`）：

`{empty, id, count, damage, maxDamage, name, components:{<componentId>: <string≤400>}, customData?, grade?, slot?}`

- `id`：`BuiltInRegistries.ITEM.getKey`，空槽为 `"minecraft:air"`；`name`：`ItemStack#getHoverName().getString()`（已含自定义名/本地化）；`components`：遍历 `ItemStack#getComponents()`，key 为 `builtin/data_component_type` 注册名（如 `minecraft:custom_data`、`minecraft:max_damage`），值转字符串并截断 400 字符（`CustomData` 用 SNBT、`Component` 用 getString()）；若存在 `minecraft:custom_data` 另有 `customData`（SNBT，截断 1200）。
- 带槽位信息的数组额外有 `slot`（`hotbar` 项为 `0..8` + `hotbarSlot`；`inventory` 项为 `0..35`；`armor` 为 `armorSlot:0..3`（0=靴…3=头）；`offhandItems` 为 `offhandSlot:0`）。

`player`：`{name, uuid, x, y, z, yaw, pitch, gamemode, creative, spectator, selectedSlot, health, maxHealth, foodLevel, experienceLevel, onGround, mainHand, offhand}`；`gamemode` 为 `mc.gameMode.getPlayerMode().getName()`（`survival`/`creative`/`adventure`/`spectator`），`selectedSlot` 为 `Inventory.selected`（0..8）。

### 4.3 `screen_snapshot`（按 `screen_type`）

未知类型返回 `{type, class, menu_class?, containerId?}`。已知类型若个别字段因版本差异缺失则为 `null`，访问异常会追加到该对象的 `errors` 数组（不常见，便于排查）。

**CsboxScreen**（2.1.0 / 2.1.1 均适配）

`{type:"CsboxScreen", syncRequestId, expectedBoxId, hasExpectedBoxId, openClicked, boxEmpty, hint, hintTicks, page, boxKeyCount, pityRemaining, itemGroupSize, renderableCount, pageCount, cachedRenderableCount, cachedPageCount, itemCount, itemsList:[{slot,grade, ...物品摘要}], gradeList:[int...], inspectMenu:{open,isOpen,x,y,w,h}, rightClickedItem, rightClickedGrade, hoverCell, hoverSoundCell, acceptedKeys:[string...], itemMenu, itemKey, animFromPage, animToPage, animTicks, animDir, enterTicks, errors?}`

- `syncRequestId`：构造时随机 long；`expectedBoxId`：手中箱子的 box id（`Optional<ResourceLocation>` → 字符串/null）；`hint`：`Component#getString()` 或 null；`openClicked` 初始 true。
- `renderableCount/pageCount`：优先反射调用 Screen 自身同名私有方法（与渲染一致），失败则读 `cached*` 字段，再不行为 null。
- `itemsList`：把 `itemsList` 与 `gradeList` 按索引配对，每项含物品摘要 + `grade`（gradeList 缺位则无该键）+ `slot`（0-based 索引）；`inspectMenu.open` 来自右键检视菜单的 `open` 字段（另附 `isOpen()` 结果）；`itemMenu` 为打开的箱子物品、`itemKey` 为已放入槽位的钥匙（空则 null）。

**TerminalScreen**

`{type:"TerminalScreen", stateReceived, terminalUid, closeSynced, requestId, nowMs, offerEntryCount, pendingBuyWear, buyRequestId, buySentAtMs, openSentAtMs, rearmOnShow, terminalStack, model:{status, round, cap, pending|null, countdownDeadlineMs, roundStartMs, generation, roundCap, timeoutMs, historySize, lastOfferEntry}, status, round, cap, pending, actionBar:{...}, chatRegion:{...}, offerRegion:{...}, bottomRow:{...}, confirmDialog:{...}, errors?}`

- `status`：`IDLE/TYPING/PENDING/ACCEPT_BUSY/REJECT_BUSY/CLOSED/FAILED`（`NegotiationModel.status()`）；`round`/`cap` 来自 getter（`cap` 为报价上限，`-1`=无限）；`pending` 为 `{round,skinIdx,wearVal,style,no,pattern,finalRound}` 或 null。`model` 内一份，顶层 `status/round/cap/pending` 是同值别名。
- `actionBar`：`{acceptX,acceptY,acceptW,acceptH, rejectX,rejectY,rejectW,rejectH, capX,capY,capW,capH, infoX,infoY, pressPill:"NONE"|"ACCEPT"|"REJECT", capOpen, dropdownOpen?, pressStartMs, lastCounterText, counterFlipAtMs}`（按钮矩形每次 render 更新；刚打开屏幕尚未 render 时可能是 0，先等一帧再读）。
- `chatRegion`：`{scrollOffset, maxScroll, userScrolled}`。
- `offerRegion` / `bottomRow`：通用字段转储（如 `offerRegion.currentOffer/inspectX..H/itemCx/itemCy/wmRadius/dragging/dragLastX/dragLastY`、`bottomRow.lastCountdown/countdownFlipAtMs`；不同版本字段可能不同）。
- `confirmDialog`：`{state:"CLOSED"|"OPEN"|"WAITING", open:bool, waiting:bool, confirmX,confirmY,confirmW,confirmH, cancelX,cancelY,cancelW,cancelH, price, basePrice, wearVal, itemStack, ...}`（`open=isOpen()`，`waiting=isWaiting()`；按钮矩形为 render 时记录的值，打开后需等一帧）。

**WeaponCrateScreen**（仅 2.1.1+ 构建有该类；2.1.0 下不会出现该 screen_type）

`{type:"WeaponCrateScreen", query, page, suppressResponder, searchBoxValue, menu:{class, containerId, clientTotalStored, clientPageCount, viewQuery, viewPage, clientStacks:[{slot, ...物品摘要}], clientStackCount, clientStacksNonEmpty, clientCounts:[int×54]}, errors?}`

- `menu` 来自 `AbstractContainerScreen.menu`（字段反射，回退 `getMenu()`）；`clientStacks` 把 `ItemStack[54]` 转成物品摘要（不对应空槽也列出，空槽 `empty:true,id:"minecraft:air"`）；`clientCounts` 原始 `int[54]`。

**CsboxBulkOverviewScreen**

`{type:"CsboxBulkOverviewScreen", boxCount, keyCount, openableCount, lastRecountTick, keyId, acceptedKeyIds:[...], templateBox, cachedKeyName, cachedBoxName, errors?}`

`templateBox` 为构造时手持的箱子摘要；`boxCount/keyCount/openableCount` 来自 Screen 字段（开屏后首次 tick 前可能为 0，稍等再查）。注意 2.1.0 也有该屏（用 `open_bulk` 可打开）。

**CsboxBulkResultScreen**

`{type:"CsboxBulkResultScreen", allItems:[{slot,grade,...物品摘要}], allGrades:[int...], itemCount, visibleSize, cursor, showAllItems, showAllTick, gridScroll, gridCacheBuilt, gridConsolidated:[{...物品摘要, aggregatedCount, count}], gridGradeMap:[{...物品摘要, grade}], gridOrdered:[{...物品摘要, aggregatedCount}], errors?}`

- `allItems` 为全部开出物品（`allGrades` 按索引配对出 `grade`）；`visibleSize` 为 `visible` 队列当前长度（播放动画时的已显示条数）；`showAllItems` 为“显示全部”网格开关。

**CsboxProgressScreen**（附加快照）

`{type:"CsboxProgressScreen", expectedRequestId, startTime, openTime, lastTickSoundMs, totalTicks, startSwitch, startSwitchBool, rejected, rejectedTicks, waitingTicks, waitingBulkTicks, quietBulkTicks, skipRequested, serverWinningIndex, resultGrade, resultItem, bulkItems:[{slot,grade,...}], bulkItemCount, itemInput:[...], itemInputCount}`

**TerminalBootScreen**（附加快照）

`{type:"TerminalBootScreen", boxEmpty, boxName, page, enterTicks, itemsList:[{slot,grade,...}], gradeList, itemCount, terminalStack}`

**其余**（`ArmoryRecyclerScreen`、`CsLookItemScreen`、`FirstPersonInspectScreen` 等）：`{type, class, menu_class?, containerId?}`。

### 4.4 `csgobox`（反射读取；类不存在时为空 + error/errors）

```json
{
  "boxes": [{"id":"csgobox:...","name":"...","type":"...","keyItem":"...","terminal":false,"enabled":true,"gradeCount":5}],
  "boxCount": 1,
  "priceCount": 0,
  "priceHash": "...",
  "quoteCaps": [..],            // PriceTableRegistry.quoteCaps() 原始 int[]；-1 表示无限
  "priceEntries": {"item_id": {"min":..,"max":..,"unpriced":false,"display":".."}},
  "priceEntryCount": 0,
  "textBlocks": [{"when":{"items":[...],"boxes":[...],"grades":[...]},"lines":[{"text":"...","style":{"argb":...,"bold":false,"italic":false,"scale":1.0}}]}],
  "textBlockCount": 0,
  "configDir": "<FMLPaths.CONFIGDIR>",
  "csboxConfigDir": "<CONFIGDIR>/csbox",
  "csboxConfigDirExists": true,
  "configFiles": ["boxes/xxx.json", "_prices.json", "..."],   // 相对 csbox 目录、正斜杠、按路径排序
  "configFileCount": 3,
  "configFileDetails": [{"path":"...","size":123,"modifiedMs":1766...}],
  "error": null,                 // 有缺失/异常时为 "; " 拼接的字符串
  "errors": []                   // 每项一条，含缺失类名/异常
}
```

- `boxes`：`com.reclizer.csgobox.v1_21_1.box.BoxRegistry.getAll()` → 每个 `BoxDefinition` 的 `id()/name()/type()` + 额外 `keyItem()/isTerminal()/enabled()/grades().size()`（额外项读不到就省略）。客户端同步前为空数组。
- `priceCount/priceHash/priceEntries`：`com.reclizer.csgobox.box.PriceTableRegistry.get()` 的 `size()/hash()/entries()`；`quoteCaps` 来自 `PriceTableRegistry.quoteCaps()`。**注意**：按 csgobox 设计，远程客户端只从服务端同步 `quoteCaps`，本地 `PriceTable` 通常为 EMPTY（`priceCount=0`）；单机/LAN 主机端（同一 JVM 内有服务端逻辑）才可能有完整表。断言报价请优先用 `quoteCaps`。
- `textBlocks`：`com.reclizer.csgobox.box.text.TextBlocksRegistry.get().blocks()` 编译结果：`{when:{items,boxes,grades}, lines:[{text,style:{argb,bold,italic,scale}}]}`。**已安装的 2.1.0 没有该类** → `textBlocks:[]`，`errors` 含 `TextBlocksRegistry: class not found ...`；换用 2.1.1 构建的 csgobox jar 后自动生效。
- `configFiles`：`FMLPaths.CONFIGDIR.get()/csbox` 下全部普通文件（递归），相对路径；目录不存在 → `[]`、`csboxConfigDirExists:false`。这是**客户端实例**的配置目录（服务端夹具若只写到服务端目录，不会出现在这里）。
- 任一类/读取失败不会使 /state 失败：对应段为空，`error` 为拼接串，`errors` 逐条列出。

## 5. `POST /action`

请求体示例：`{"action":"click","x":123.5,"y":200.0,"button":0}`。所有动作都在客户端线程执行；不需要真实鼠标/键盘焦点。下表 `result` 为成功时的字段。

| action | 参数 | 行为 | result |
|---|---|---|---|
| `command` | `command`（可带或不带前导 `/`） | `player.connection.sendCommand(cmd)`（需要玩家+连接） | `{command,sent:true}` |
| `chat` | `text`（别名 `message`） | `player.connection.sendChat(text)` | `{text,sent:true}` |
| `click` | `x,y`（number，GUI 坐标），`button?`（默认 0） | `screen.mouseMoved(x,y)` → `screen.mouseClicked(x,y,b)` → `screen.mouseReleased(x,y,b)` | `{clicked,released,button,x,y,mouseMoved:true,screen_after}` |
| `mouse_down` | `x,y`，`button?` | 仅 `screen.mouseClicked(x,y,b)`（配合等待做长按） | `{clicked,button,x,y,screen_after}` |
| `mouse_up` | `x,y`，`button?` | 仅 `screen.mouseReleased(x,y,b)` | `{released,button,x,y,screen_after}` |
| `mouse_move` | `x,y` | `screen.mouseMoved(x,y)` | `{moved:true,x,y,screen_after}` |
| `scroll` | `x,y`，`deltaX?`/`deltaY?`（别名 `scrollX`/`scrollY`；至少一个） | `screen.mouseScrolled(x,y,dx,dy)`；`deltaY>0` 为向上滚（看更早/上一页，取决于 Screen） | `{handled,deltaX,deltaY,screen_after}` |
| `key` | `keyCode`，`scanCode?`=0，`modifiers?`=0 | `screen.keyPressed(...)` 然后 `screen.keyReleased(...)` | `{pressed,released,keyCode,scanCode,modifiers,screen_after}` |
| `close` | — | `screen.onClose()`（原版 Screen.onClose 会 `mc.setScreen(null)`；csgobox 覆写会先同步关闭状态） | `{closed:true,screen_after}` |
| `use_item` | — | `mc.gameMode.useItem(mc.player, MAIN_HAND)`（服务器会处理右键使用手中物品；需要玩家+gameMode） | `{interaction:"SUCCESS"/...,consumesAction,shouldSwing}` |
| `use_block` | `x,y,z`（整数方块坐标），`face`（`down/up/north/south/west/east` 或 0..5；0=down,1=up,2=north,3=south,4=west,5=east） | 构造 `BlockHitResult`（命中点=方块面中心：`x+0.5+stepX*0.5` 等，`inside=false`）→ `mc.gameMode.useItemOn(mc.player, MAIN_HAND, hit)` | `{interaction,consumesAction,shouldSwing,x,y,z,face,screen_after}` |
| `select_slot` | `slot`（0..8） | `player.getInventory().selected = slot`，并 `player.connection.send(new ServerboundSetCarriedItemPacket(slot))` | `{selectedSlot,selectedSlotAfter}` |
| `open_bulk` | `className?`（默认 `com.reclizer.csgobox.v1_21_1.gui.CsboxBulkOverviewScreen`） | 反射 `getDeclaredConstructor()` 实例化 → `mc.setScreen(screen)`（触发 removed/added/init） | `{opened:true,requested_class,previous_screen,screen_class,screen_title,screen_after}` |
| `open_screen` | `className`（全限定名；不含 `.` 时自动补 `com.reclizer.csgobox.v1_21_1.gui.` 前缀） | 同上；目标类必须有无参构造且是 `Screen`（如 `CsboxBulkOverviewScreen`、`CsboxScreen`；`CsboxBulkResultScreen` 需参数，不能用） | 同上 |
| `stop` | — | `mc.stop()`（置 running=false，游戏随即正常退出）；响应发出后 300ms 停止 HTTP 服务 | `{stopping:true,wasRunning,runningAfter}` |

说明与限制：

- `click`、`mouse_down`、`mouse_up`、`mouse_move`、`scroll`、`key`、`close` 都要求当前有屏幕（`screen_open:true`），否则 `ok:false,error:"no screen is open (screen is null)"`。`command/chat/use_item/use_block/select_slot` 要求玩家已进入世界且 `mc.getConnection()` 可用（否则报 not in a world / no server connection）。`open_bulk/open_screen/stop` 可在标题界面调用。
- `screen_after` 是动作执行后的 `mc.screen` 类名或 null，便于判断点击/ESC 是否切换了屏幕。
- `mouse_down` 不自动调用 `mouseMoved`；如需 hover 状态，先发 `mouse_move`（`click` 则已含 `mouseMoved`）。终端长按：`mouse_move`（可选）→ `mouse_down` → 等待 ≥700ms（可轮询 `/state` 看 `actionBar.pressPill` 与 `pressStartMs`）→ `mouse_up`；确认框出现后 `confirmDialog.open=true`，用 `confirmX+confirmW/2, confirmY+confirmH/2` 点击 = 成交，`cancelX..` = 取消。刚切屏/刚打开对话框时按钮矩形要等下一帧 render 才有值，先 `time.sleep(0.1~0.25)` 再读。
- `use_item`/`use_block` 只触发客户端 `MultiPlayerGameMode` 调用；服务端逻辑（开箱、放钥匙、方块交互）按正常网络流程执行，随后用 `/state` 轮询新屏幕/物品变化。
- `open_bulk` 在 2.1.0/2.1.1 都可用（`CsboxBulkOverviewScreen` 无参构造，构造时读取主手物品、玩家和 key；无玩家时 templateBox 为空但不会崩）。打开后要等一帧/一次 tick 再读 `boxCount/keyCount/openableCount`。
- `select_slot` 只改选中槽并通知服务端，不会模拟数字键按下；切槽后服务端 `ServerboundSetCarriedItemPacket` 正常生效。
- 一次只能有一个动作在客户端线程执行（天然串行）；/state 与 /action 都走同一队列。HTTP worker 线程池为 4，daemon。

## 6. 验证记录

`build.py` 每次构建自动执行并把结果写入 `build/livecheck/bridge/build-info.json`：

- javac `--release 21` 编译 6 个源文件通过（0 error）；classpath 526 项（显式 6 项 + libraries 全部 jar，排除冲突版本/目录）。
- 产物 zip 含 9 个条目：`META-INF/MANIFEST.MF`、`META-INF/neoforge.mods.toml`、6 个 class（`LiveBridge`、`BridgeHttp`、`StateCollector`、`ActionExecutor`、`Reflect`、`ItemSummary` + 内部类 `ActionExecutor$ActionFailure`，共 7 个 class 条目）。`testzip()` 通过。
- `mods.toml` 校验含 `modId="csbox_livebridge"`、`modLoader="javafml"`、`loaderVersion="[4,)"`。
- `javap -p` 显示 `public class com.csbox.livebridge.LiveBridge` 与 `public LiveBridge(net.neoforged.bus.api.IEventBus)`；`javap -v` 常量池含 `RuntimeVisibleAnnotations: Lnet/neoforged/fml/common/Mod;` + `csbox_livebridge`。
- 本任务不启动真实客户端；真机加载/交互由 lead 的活体客户端验证。

## 7. 文件清单

```
scripts/livecheck/bridge/
  README.md
  build.py
  src/main/resources/META-INF/neoforge.mods.toml
  src/main/java/com/csbox/livebridge/
    LiveBridge.java       @Mod 入口：按 dist 启停 HTTP server、lastError/last_action、daemon 线程
    BridgeHttp.java       GET /state /health、POST /action、超时与错误映射、stop 后关服务
    StateCollector.java   /state 全量快照（窗口/玩家/背包/csgobox 注册表/配置目录/各 Screen）
    ActionExecutor.java   /action 分发（输入、命令、使用物品/方块、切槽、open_bulk/open_screen、stop）
    Reflect.java          反射 + JSON 工具（缺字段/缺类/版本差异容错）
    ItemSummary.java      ItemStack → {id,count,damage,maxDamage,name,components,customData}
build/livecheck/bridge/
  csbox-livebridge-0.1.0.jar   最终产物
  build-info.json              构建与校验证据（sha256、条目、源文件哈希、javap）
  classes/                     javac 输出
  _javac.args                  本次编译的 javac 参数文件
```
