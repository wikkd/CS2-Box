# 测试流程分层（Testing Pipeline）

2026-11-07 起效的发布前测试分层。原则：越便宜、越自动的层跑得越频繁；
越贵、越人工的层放在发布前收口，长尾交给发布渠道 soak。

```
┌─ L1 静态/单测 ──── 每次 push ─── CI 自动，分钟级
├─ L2 平台编译 ──── 每次 push ─── CI 自动
├─ L3 GameTest ──── 每次 push ─── CI 自动，真实服务端内跑
├─ L4 运行时 E2E ── 发布前 ──── scope + LiveCheck 自动化（Windows/macOS）+ 人工清单
└─ L5 渠道 soak ─── 每次发布 ─── beta 渠道 + 社区
```

> 口径提醒：L5 专指发布渠道 soak；`scripts/livecheck/` 虽在 Windows 维护机历史上被称为
> 「L5 Livecheck」，在本分层体系中归 **L4 运行时 E2E**，与 `scripts/test-scope-l4.sh` 同层。

## 本机完整测试流程（Local Pipeline）

`scripts/local-test-pipeline.sh` 把 CI 的 L1/L2/L3 收敛成一条本机命令，逐层串行执行：

```bash
scripts/local-test-pipeline.sh --dry-run              # 预演完整执行计划（不跑）
scripts/local-test-pipeline.sh --layer l1              # 静态门禁 + common 单测（分钟级）
scripts/local-test-pipeline.sh --layer l2,l3           # 九平台编译/产物 + 六平台 GameTest
scripts/local-test-pipeline.sh                         # L1 + L2 + L3 全量
scripts/local-test-pipeline.sh --module forge_1_20_1   # 单平台 L2 + L3 快速回归
scripts/local-test-pipeline.sh --release               # 发布口径组装（SRG renameJar / remapJar / build）
scripts/local-test-pipeline.sh --rerun --continue      # 强制 --rerun-tasks，失败不中断
scripts/local-test-pipeline.sh --net-retries 3         # 仅网络/DNS 类失败的重试次数（默认 2）
scripts/local-test-pipeline.sh --from-failed           # 仅重跑最近一次失败的层/平台（收敛后快速收口）
scripts/local-test-pipeline.sh --from-failed=local-tmp/test-pipeline-YYYYMMDD-HHMMSS  # 指定某次汇总
```

**前置条件**：JDK 17 / 21 / 25 三个 toolchain（本机经 `~/.gradle/gradle.properties` 的
`org.gradle.java.installations.paths` 指向本地安装）、Python 3、可执行 `./gradlew`、
`local-repo/` 中的非提交 compileOnly 依赖（缺失时按 CI 顺序执行 `scripts/download-tacz.sh` /
`scripts/download-tacz-1201.sh` / `scripts/download-create-deps.py` /
`bash scripts/download-curios-1211.sh` / `bash scripts/download-tacz-fabric.sh`）。
脚本启动前自动做**环境自检 + 并发协作探测（AGENTS.md 四信号的自动部分）+ 机器负载门**
（load1 > CPU 核数 × 1.5 时拒绝启动，可用 `--force-load` 显式放行）；命中并发信号即停，不自动重试。

**资源纪律**：所有 Gradle 调用串行，每次带 `--max-workers=2 --no-build-cache` 与单个
`-Pactive_versions=<v>`，不动 `gradle.properties` 内存参数；每平台一条 Gradle 调用串起
`compileJava` / `test` / `checkDistSafety`（Fabric 无此任务）/ 组装任务，随后跑
`check-jar-contents.py --module <m> --strict --require-all`；L2 末尾跑一次
`check-hot-class-refs.py --bytecode-only`。L3 跳过三个上游受限平台（见下表），跳过项在汇总里显式记为 SKIP。
本机经 TUN 加速器访问 Mojang/Forge 元数据偶发 `UnresolvedAddressException`；脚本对**仅网络类**
Gradle 失败做有限重试（默认 2 次，每次重试前复查并发信号），编译/测试/断言失败一律不重试。

**日志与汇总**：`local-tmp/test-pipeline-<时间戳>/<stage>-<module>.log` 与 `summary.txt`
（`local-tmp/` 已 gitignore）。退出码 `0` 全绿、`1` 有阶段失败、`2` 前置不满足。
`--from-failed` 从最近一次（或指定的）`summary.txt` 解析 `FAIL` 行，自动推导需要重跑的层与平台，
与 `--layer` / `--module` 互斥；上次全绿时直接结束不启动 Gradle。

**L4 运行时回归的本地可得性（macOS / Windows 通用）**：`scripts/test-scope-l4.sh` 与
`scripts/livecheck/` 已移植 macOS，不纳入 `local-test-pipeline.sh` 一键入口（它们会启动
真实客户端与专用服，占用图形界面与 25565/25566、25576/25577、41521/41522 端口），需单独执行；
L5 为发布渠道 soak，无本地命令。

```bash
# L4：scope + 配置同步落盘（基准平台 forge_1_20_1；run/server.properties 需
# enable-rcon=true、rcon.password=csboxdev、rcon.port=25576）
JOIN_ATTEMPTS=5 bash scripts/test-scope-l4.sh

# L5：universal LiveBridge + dev 客户端/专用服全量 14 场景（先导出 runconf，
# 务必保留 MOD_CLASSES 环境变量；见 scripts/livecheck/print_run.gradle）
./gradlew :v1_21_1:printLivecheckRun -Pactive_versions=1.21.1 -PrunTarget=:v1_21_1 \
  -I scripts/livecheck/print_run.gradle --console=plain --max-workers=2 --no-build-cache \
  > build/livecheck/runconf-v1_21_1.txt
python3 scripts/livecheck/dev_platform.py --platform v1_21_1 \
  --import-runconf build/livecheck/runconf-v1_21_1.txt
python3 scripts/livecheck/bridge_universal/build.py --module v1_21_1
python3 scripts/livecheck/run_version_sync.py --platform v1_21_1 \
  --out build/livecheck/sync-mac-v1_21_1
```

macOS 注意：① `print_run.gradle` 必须导出 `MOD_CLASSES`，否则 NeoForge `UserdevLocator`
把 `build/resources/main` 当作独立 mod 根扫描，找不到 `@Mod` 类，导致 `CsgoBox` 不注册、
`csbox=no` 启动超时；② 首次启动 `forge_1_20_1` 客户端会逐批下载约千个 Minecraft 资产，
建议 `JOIN_TIMEOUT=600` 或在资产缓存完成后再跑；③ S15 视觉截图走 universal
LiveBridge 的 `screenshot` 动作（原版 `Screenshot.grab`，覆盖 4/5/3 参签名），
macOS 上同样产出真实帧缓冲 PNG，窗口级兜底在 Windows 走 GDI、macOS 走
`screencapture`；④ 还原/夹具安装通过移动到 `build/livecheck/dev-backups/` 与
`forge_1_20_1/build/l4-backups/` 替代批量删除，避免触发 safe-delete 保护。

## L1 — 静态检查与单元测试（`build.yml` → `common-test` job）

全部自动，命中即红：

| 检查 | 命令 | 防什么 |
|---|---|---|
| common 单测（JUnit 5） | `./gradlew :common:test` | 纯逻辑：概率/档位/保底/约束/解析 |
| 版本四同步 | `scripts/check-version.sh` | gradle.properties/CHANGELOG/README/mods.toml 漂移 |
| AnimRenderOps 漂移 | `scripts/check-animops-drift.sh` | 渲染门面四平台签名不一致 |
| 镜像漂移门禁 | `scripts/check-platform-drift.py --baseline …` | 26 系镜像家族越界改动 |
| 架构约束 | `:common:checkCommonArchitecture` | CONSTRAINT-001（common 禁 import MC） |
| compat-pack id 核查 | `scripts/check-ids.py` | 联动包 JSON 语法/结构/id 合法性 |
| 热类可选模组引用 | `scripts/check-hot-class-refs.py` | 2.1.0 崩溃类：热类带 TACZ/Curios 类型，未装即 `NoClassDefFoundError`（类验证期） |
| 语言键集/占位符 | `scripts/check-lang-parity.py` | 缺键回落原始键名、`%s` 数量不一致导致 `String.format` 运行时抛错、重复键静默覆盖 |
| 时代副本 | `scripts/check-era-resources.py` | common 加了配方/战利品/成就却漏补 1.18.2/1.20.1 复数副本或 26.x 裸串副本 |
| 物品模型定义 | `scripts/check-item-definitions.py` | 26.x `assets/<ns>/items/` 家族集合漂移、模型/贴图引用悬空（紫黑图标，dev 不可见） |
| 门禁自测（meta） | `scripts/check-gates-selftest.py` | 门禁本身退化成 no-op：每个门禁必须拒绝它的坏夹具 |

> `check-jar-contents.py` 不在 `common-test` 里：它在 `build` 矩阵每行 assemble 之后运行
> （见 L2）；`check-dev-cache.py` 不在 `build.yml` 中，只由本地 `preflight.sh`（默认十一道
> 静态门禁）执行，用于 launch classpath 里的 jar 坏一个条目就报 vanilla 类 ASM 错
> （2026-12-23 Forge 1.20.1 `DropperBlockEntity.class` CRC 事故）。

本地等价入口：`scripts/preflight.sh`（默认十一道静态门禁，秒级；`--with-gradle`
追加单测与架构约束；`--strict-jar --require-jars` 为发布前口径）。

**几条门禁对应的历史事故**（新增检查时优先补同类门禁，而不是只修当时那一处）：

- `check-hot-class-refs.py` ← 2.1.0 拆解台崩溃：`AnimRenderOps` 直接持有
  `BedrockModel` 等 TACZ 类型，未装 TACZ 的客户端一碰就崩。门禁在**源码**
  （白名单外的 import）与**字节码**（常量池斜杠形态类型引用）两层拦；
  反射字符串（`resolveTaczClass("com.tacz...")`）不参与类验证，显式放行。
- `check-jar-contents.py` ← 2026-12-23 `fabric_1_21_1` 发布 jar 停留在旧构建：
  Loom 的 `jar` 只写 `build/devlibs/`，`build/libs` 是陈旧产物，武器箱资源整体缺失。
- `check-era-resources.py` ← 武器箱批次要求「四份时代副本」（common 单数 /
  旧 Forge 复数 / 26.x 五平台裸串），漏一份就是某个平台静默缺配方。
- `check-item-definitions.py` ← 26.x 把物品模型挪到 `assets/<ns>/items/`，五个平台
  各写一份，漏写或贴图引用悬空就是紫黑图标——dev 环境里模型目录不同，永远看不出。

## L2 — 平台编译矩阵（`build.yml` → `build` job）

九平台 `compileJava` + `PlatformSmokeTest` + `jar`（矩阵见 workflow）。
本地全量验证用 `scripts/local-test-pipeline.sh --layer l2` 的串行链（构建互斥探测规则见
AGENTS.md，单次 Gradle 调用只能构建一个 MC 版本）。

每个平台 assemble 之后追加两道**产物门禁**（dev 运行永远覆盖不到的层）：

- `scripts/check-jar-contents.py --module <m> --strict --require-all`——
  元数据/版本注入/关键资源进包、jar 不旧于源码；
- `scripts/check-hot-class-refs.py --bytecode-only`——热类编译产物常量池零
  可选模组引用（这是权威检查，源码检查只是早期防线）。

## L3 — GameTest 集成测试（`gametest.yml`）

在真实专用服务器内（flat world、无 GPU、headless）跑服务端权威链路，
跑完 `System.exit(失败用例数)`，CI 拿退出码当门禁。

**6 平台矩阵**（2026-11-07 扩展并实跑全绿，2026-11-27 扩到 11 用例，2026-12-05 接入 fabric_26_1_2，
2026-12-19 起 12–13 用例，2026-12-28 当前 12 / 15 / 13+vanilla）：同一套用例（6 条开箱主链 +
终端机 3 小时超时销毁、坏箱子配置优雅报错、指令树全量、item-spec 的 count/NBT·组件解析、
`PacketSyncBoxDefinitions` 全注册表 wire 往返、军火商报价解析）在六个代表平台上跑，
26.x 另有配方加载用例（`gametestRecipesLoadWithoutErrors`），`forge_1_20_1` 另有库存存储组件
与存储包负向边界用例（共 15 个）——每个平台的开箱执行器、GRADE 印记、mock 玩家 API、模板时代
都不一样，平台移植本身就是回归面（Inventory.add 消耗语义 bug 只在 packet 族四平台修、
26.x OpenService 家族本来就不经同一代码）。26.x 三个运行平台（`v26_1_2` / `v26_2` /
`fabric_26_1_2`）上 vanilla 数据包自带 1 个 `always_pass` 示例用例，所以这三平台总数
比本模组方法多 1（13 个本模组方法 + 1 = 14）。

| 平台 | 任务 | 注册机制 | 模板目录 / DataVersion | mock 玩家 | 实跑 |
|---|---|---|---|---|---|
| v1_21_1 | `gameTestServer`（别名） | `@GameTestHolder` 注解扫描 | `structure/` 3955 | `makeMockPlayer(GameType)` | ✅ 12/12 |
| v26_1_2 | `gameTestServer`（别名） | `RegisterGameTestsEvent` 事件 | `structure/` 4790 | `makeMockPlayer(GameType)` | ✅ 13/13+vanilla |
| v26_2 | `gameTestServer`（别名） | `RegisterGameTestsEvent` 事件 | `structure/` 4903 | `makeMockPlayer(GameType)` | ✅ 13/13+vanilla |
| forge_1_18_2 | `gameTestServer`（别名） | `@GameTestHolder` 注解扫描 | `structures/` 2975 | `makeMockPlayer()`（无参） | ✅ 12/12 |
| forge_1_20_1 | `gameTestServer`（别名） | `@GameTestHolder` 注解扫描 | `structures/` 3465 | `makeMockSurvivalPlayer()`（无参） | ✅ 15/15（含存储组件 + 存储包负向边界） |
| fabric_1_21_1 | `runGametest`（别名 `gameTestServer`） | `fabric-gametest` entrypoint（`FabricGameTest` 接口） | 复用 fabric-api `EMPTY_STRUCTURE` | `makeMockPlayer(GameType)` | ⛔ 见下 |
| fabric_26_1_2 | `runGametest`（别名 `gameTestServer`） | `fabric-gametest` entrypoint（@GameTest 注解 v1，无 FabricGameTest 接口） | 复用 fabric-api `EMPTY_STRUCTURE` | `makeMockPlayer(GameType)` | ✅ 13/13+vanilla（本地 gameTestServer，2026-12-05） |

**已知平台限制**：
- `forge_26_1_2` / `forge_26_2` 暂无 GameTest 覆盖——MinecraftForge 26.x 保留了
  `@GameTest`/`@GameTestNamespace` 注解与 `ForgeGameTestHooks.gatherTests()` API，
  但**没有任何东西调用 gatherTests**（FML 不扫描、无注册事件；Forge 26.1.2 的
  `RegistryDataLoader` 无 NeoForge 式 patch，TEST_INSTANCE 是纯 datapack 注册表），
  代码注册的用例进不了运行时。等上游补齐后再接入（`gametest.yml` 注释里有同样记录）。
- `fabric_1_21_1` 套件已就位（`fabric-gametest` entrypoint + `FabricGameTest`
  实现，编译通过），但 dev 专用服务器在 Loom `officialMojangMappings` 半重映射下
  崩于 fabric-resource-loader-v0 的 `server.LanguageMixin`（与 `runServer` 同一
  上游问题，见 `docs/PORTING-fabric.md`「已知 dev 环境限制」）；gametest run 同为
  dev 服务器，世界生成阶段同点崩溃。上游（loom/fabric-api）修复后再加回 CI 矩阵。

- **用例位置**：各平台 `<module>/src/main/java/…/gametest/CsgoBoxGameTests.java`
  （26.x 走 `RegisterGameTestsEvent` + TEST_FUNCTION 注册表 + 每用例独立
  environment；其余走 `@GameTestHolder` 注解；fabric 走 `fabric-gametest` entrypoint——
  1.21.1 实现 `FabricGameTest` 接口，26.x 用 fabric-api 的 `@GameTest` 注解 v1、无
  `FabricGameTest` 接口）。
  用例覆盖：config→registry 加载（含 `_prices.json` 定价联动）、单开 E2E
  （发放/消耗/GRADE 印记/10-tick 防连点）、缺钥匙拒开、first_open 保底强制、
  max_per_player 上限、terminal 被 box executor 拒绝；扩展四例（2026-11-27）：
  终端机 3 小时超时→uid 销毁标记（`TerminalSessionManager.tickSessions`），
  坏箱子 JSON → 带行号的 `LoadError` 且不拖垮其余箱子（并验证 `/csbox validate`
  干跑），`/csbox` 指令树全量子命令注册且 help/validate 可执行，item-spec
  的 `count` 区间与 NBT/`custom_data` 解析在开箱后仍保留；同步包往返（2026-11-27
  第五例）：`PacketSyncBoxDefinitions.ofAll()` 按服务端编码、按客户端解码，
  断言全注册表逐定义 record 相等（权重/价格/物品栈/玩法字段）+ 报价上限阶梯
  保真——join/reload/热重载三次广播发的就是 `ofAll()`，广播触发本身是
  transport glue，归 L4 双客户端（docs/RELEASE.md 质量门）。首跑即抓到真 bug：
  1.20.1/1.18.2 的 `TextColor` 组件 JSON 解码拒收 ARGB hex（`>#FFFFFF`），
  彩色箱子名同步到客户端后掉色——修法为同步包在 writeComponent 旁携带原始
  int 颜色、read 侧 `withColor` 还原（forge 两线 `BoxDefinition.encode/decode`）。
  后续扩展：军火商报价解析（legacy 命名 `gametestArmsDealerOffersResolve`；
  26.x / fabric_26_1_2 改为 TradeSet 命名 `gametestArmsDealerTradeSetsResolve`，2026-12 批）、
  26.x 三平台配方加载（`gametestRecipesLoadWithoutErrors`，2026-12-23 批，防 8 份裸串
  配方解析失败）、库存存储组件规则（`gametestWeaponCrateStorageRules`，仅 `forge_1_20_1`；
  同种合并 / 终端按箱定义归一 / 总量上限 / 搜索 / 包往返 / 服务端整形点击 /
  整箱掉落携带库存，2026-12-19；2026-12-25 改为潜影盒式战利品表复制 `Entries` + 单堆叠禁入容器 + 活塞保留内容物；同日补 55 种跨页 / 按需快照断言）。
  存储包负向边界（`gametestStoragePacketBounds`，`forge_1_20_1`，2026-12-23）：
  超长 query 解码拒绝、负数页号/负数页容量拒绝、55 格页在分配前拒绝、
  54 格与 >99 计数往返保真——客户端伪造包的解码面都在 GameTest 内闭合。
  存储组件自动化与比较器（`gametestWeaponCrateAutomationAndComparator`，`forge_1_20_1`）：
  漏斗/投掷器自动化只收箱子与终端机、比较器信号与占格比例一致。
- **开箱执行器接缝**：packet 族四平台直接调
  `BoxOpenExecutor.execute(player, box, true, true)`；NeoForge 26.x 族调
  `OpenService.openSingle(player, box)`（2026-11-07 从 packet handler 里
  行为保持地提取的接缝——`handleSingleOpen` 只剩 transport 包装）。
- **CI 守卫**：job 内 grep `@GameTest`/`@GameTestHolder`/
  `RegisterGameTestsEvent`，扫不到用例自动跳过。
- **结构性盲区**：GameTest 只覆盖服务端权威路径；客户端渲染/GUI、
  多人同步、生产 remap（SRG）不在其内，归 L4。

### GameTest 编写须知（2026-11-07 实战踩坑，写用例前必读）

1. **结构模板必须 gzip 压缩**：`.nbt` 模板经
   `NbtIo.readCompressed` 读取，裸 NBT 会在 `tryLoad` 的静默 catch 里变成
   `Missing test structure`（唯一线索是日志一行
   `Couldn't load structure …`）。生成脚本：`local-tmp/gen-empty-template.py`
   （已参数化输出各时代 DataVersion）。
2. **模板目录分时代**：1.21.1/26.x 是单数 `data/csgobox/structure/*.nbt`；
   1.18.2/1.20.1 是复数 `structures/`。经 datapack 资源加载，CI fresh
   checkout 自动可用。文件系统兜底目录 `<run 目录>/gameteststructures/*.snbt`
   （忽略命名空间）仅 IDE 运行存在，不要依赖。
3. **DataVersion 必须与平台匹配**：模板 NBT 里的 DataVersion 只能被
   DataFixer **升**不能**降**——26.1.2 的模板放进 1.21.1 会炸。每平台各带
   自己的模板（2975/3465/3955/4790/4903，见生成脚本）。
4. **系统属性分 loader**：NeoForge 21.1 用 `neoforge.enabledGameTestNamespaces`
   + `neoforge.gameTestServer`（`forge.*` 旧名不认）；NeoForge 26.x 改由
   userdev run 模板自带 `neoforge.enableGameTest=true`（这是
   `RegisterGameTestsEvent` 在 `RegistryDataLoader` 里触发的开关）；Forge
   legacy（1.18.2/1.20.1）用 `forge.enabledGameTestNamespaces`；fabric 用
   `-Dfabric-api.gametest=true`（Loom `runs.gametest` 已配）。
5. **mock 玩家各代不同，都别用 `makeMockServerPlayerInLevel`**：后者走
   `placeNewPlayer`，玩家登录时的 `PacketSyncBoxDefinitions` 广播会被 mock
   的 embedded channel 拒发（"may not be sent to the client"）并中断 mock
   创建。1.21+ 是 `makeMockPlayer(GameType)`；1.20.1 是无参
   `makeMockSurvivalPlayer()`（GameType 参数 1.20.5 才加）；1.18.2 是无参
   `makeMockPlayer()`（creative，但执行器分支只看 `abilities.instabuild`，
   强制 false 即可）。未放置的 mock 足以覆盖开箱链路；只有统计/权限/loot
   解析分支需要真 ServerPlayer（26.x `openSingle` 对这几处加了
   `instanceof ServerPlayer` 守卫，与 v1_21_1 执行器同约定）。
6. **fixture 物品必须定价——且要合并进已有价格表**：v2.0.1 起装载器拒载含
   未定价 id 的箱子。fixture 价格用 `ensureFixturePrices(dir)` **合并**写入
   `_prices.json`（既有键优先、幂等），不要 `writeIfAbsent` 覆盖——forge_1_20_1
   的 dev run 目录里已有 85 条价格但没有 `minecraft:stone`，writeIfAbsent
   直接漏写 → 5 个 fixture 箱全部被静默跳过（装载器的 skip 不落日志，唯一
   线索是「Scanned N; loaded 5, skipped 8」的差值）。
7. **状态隔离靠 fresh uuid + 独立 box id**：OpenBlockGuard /
   BoxConstraintTracker / PityTracker 都按 (player, box) 键控；每用例新 mock
   玩家（随机 uuid）+ 独立箱子 id 即免 reset。10-tick 防连点这类「同玩家
   连续两次」的断言放同一用例内做（需要跨 tick 用 `helper.runAfterDelay`）。
8. **共享 registry/loader 状态的用例必须每用例独立 batch**：vanilla 语义是
   「batch 之间顺序、同 batch 内测试在 server 线程上交错推进」。注解形态用
   `@GameTest(batch = "gt1".."gt10")`；26.x 事件形态给每用例注册独立
   environment（`registerEnvironment` 返回的 Holder 就是 batch 键）。全放
   默认 batch 时 10 个用例并行交错，`loadAll`（内含 LegacyPriceMigration 的
   文件重写）彼此竞态，registry 会出现瞬时缺定义。fixture 部署做双层幂等
   （registry 已有 def 则整个跳过），只有第一个 batch 真正跑 loader。
9. **1.18.2 没有 `helper.assertTrue`**：直接 `throw new
   GameTestAssertException(msg)`（套件里包了个 `check()` 辅助）。
   26.x 的测试函数是 `Consumer<GameTestHelper>`，**不能声明 throws
   IOException**——fixture 写盘要在内部包掉。
10. **本地复跑注意**：fixture 文件落在各平台 run 目录的
    `config/csbox/`（gitignore），`writeIfAbsent` 语义下改 fixture JSON 时
    要手动删旧文件。2026-11-27 新增 `gametest_nbt_spec.json`，`deployFixtures`
    的幂等守卫同时检查 `gametest_plain` 与 `gametest_nbt_spec` 已注册，旧 run
    目录会自动补写这一个文件；改既有 fixture 内容仍须删旧文件。fabric 的 `runGametest` 用 `-Dfabric-api.gametest=true`
    触发，entrypoint `fabric-gametest` 在 fabric.mod.json（生产 jar 带着它
    是无害的：非 gametest 模式下注册的用例不运行）。
11. **逐字段比较器，别用 record equals（2026-11-28 同步包用例实战）**：
    `ItemStack` 在 1.18.2/1.20.1/1.21.1/26.x 全时代都**不覆写 `equals`**（比较走
    `ItemStack.matches` 静态方法：item+count+tag/组件）——`GradeGroup` 的
    `List<ItemStack>` 用 record equals 比较是引用比较，loader 建的栈与 wire 解码
    的栈永远不等；`PityPolicy` 是无 equals 的普通类，`Optional<PityPolicy>` 同坑；
    1.18.2 的 `MutableComponent` 也无 equals（彩色名是 § 码字面量，文本+style 颜色
    逐项比即可）。断言请用各套件里的 `definitionsEqual` 显式比较器。

## L4 — 运行时 E2E（发布前自动化 + 人工清单）

清单与口径见 `docs/RELEASE.md` 质量门。本层由自动化与人工抽查互补构成：

- **scope + 配置同步落盘自动化**：`scripts/test-scope-l4.sh`（`forge_1_20_1` 基准，
  Windows / Git Bash / macOS / Linux 通用），RCON 断言 + 真实客户端四腿进服；
  命令见上文「本机完整测试流程」。
- **LiveCheck（真实客户端 + 专用服务端，2026-12-23 新增）**：`scripts/livecheck/`
  分两套入口，覆盖同一联机 E2E 链路（登录收包、配置/检视文字/报价上限同步、
  `/csbox reload` 在线更新、开箱/终端/村民/武器箱/回收机/批量等）：
  - **Windows 维护机生产式套件**：直接驱动 `D:\minceraft` 的 HMCL 生产式客户端与
    独立 NeoForge 21.1.268 服务端，按 seed 随机排列/组合适配联动模组做真实 GUI
    启动冒烟（含无 TACZ 等缺模组场景）；`docs/LIVECHECK.md`、`scripts/livecheck/README.md`。
  - **macOS / Linux 通用移植套件（2026-12-30 落地）**：universal LiveBridge +
    `dev_platform.py` 直连本机 `runClient`/`runServer`（导出 runconf 时**必须保留
    `MOD_CLASSES`**），`run_version_sync.py` 跑 14 个联机同步场景；命令见上文
    「本机完整测试流程」与 `scripts/livecheck/print_run.gradle`。
- **LiveCheck 性能与视觉探针（2026-12-23 新增，2026-12-30 跨平台）**：sync 场景附带
  `S13 perf`（服务端 MSPT < 50ms / TPS ≥ 18、客户端 FPS、桥接读取延迟中位数
  < 250ms、武器箱开屏 < 5s——阈值刻意宽松，只抓数量级回归）与
  `S15 视觉截图`（首选 bridge `screenshot` 动作 → 原版 `Screenshot.grab` 抓真实帧缓冲，
  覆盖 1.18.2/1.20.1/1.21.1 的 4 参、26.x 的 5 参 `downscaleFactor` 与 3 参兜底；
  窗口级兜底 Windows 走 GDI、macOS 走 `screencapture`，纯黑/白帧记 SKIP；
  `scripts/livecheck/baselines/<name>.png` 存在时做像素差分，基线由维护者目视认可后入库）；
  武器箱存取另跑短 soak（默认 3 轮 + 5 次开关屏）。
- **仍需人工抽查**：生产 jar boot 冒烟（`renameJar`，1.18.2 / 1.20.1 为 SRG 重映射产物
  `-srg.jar`，装进正式 NeoForge/Forge 服务端 boot——历史上 2.0.0-beta
  `CriteriaTriggers.register` 事故即「dev 全绿、生产 remap 炸」，dev 链路永远测不到
  这一层）；双客户端连接同步的 GUI 肉眼确认（`Failed to synchronize registry data
  from server`，2.0.1 联机事故形态）；完整清单见 `docs/RELEASE.md` §3。

## L5 — 发布渠道 soak

成熟模组的共同做法是「发布得更分层」而不是「测得更仔细」：

1. **alpha**（可选）：小圈子（Discord 测试组）拿最新构建，报崩溃/兼容。
2. **beta**：Modrinth/CurseForge 以 **beta 渠道**发布——release-only 用户
   不受影响，敢开 beta 的用户就是免费 soak 测试群。
3. **release**：soak 稳定后转 release，双平台渠道标记保持一致。

流程要求：2.0.x 线每次功能性更新先走 beta 渠道（同一 jar 换渠道标记），
至少过一轮社区反馈再转正；hotfix 可直发 release。
