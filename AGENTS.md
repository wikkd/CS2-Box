# CS2-Box — Agent 指南

## 并发协作守则（构建互斥，重要）

工作区可能同时有多个 agent 会话/维护进程在改代码（2026-09 已有并行修改相互踩踏的教训：Create 集成与 `ArmsDealerPriceProvider` 曾在编译中途被改，造成非本会话引入的编译失败与缓存混乱）。为避免互相踩踏：

- **启动任何 Gradle 构建前必须先探测**。只要命中以下任一信号，即视为「其他 agent 进程正在编译/改代码」，本轮**不得启动编译**（不得内联重试、不得 clean、不得临时移走文件规避）：
  1. `tasklist`（Windows）或其他 `ps` 可见 `java.exe` 且命令行含 `gradle` 的进程；
  2. `~/.gradle/daemon/<版本>/` 下 daemon 日志的 mtime 在最近 1–2 分钟内仍在更新；
  3. 工作区任意 `*/src/` 源码文件近 60 秒内出现成批 mtime 变化（其他 agent 活跃写入）；
  4. 同一文件两次读取内容不一致（正被其他进程改写）。
- **命中后**：立即停下编译动作，向用户报告探测到的信号与冲突风险，**等待用户发起下一轮对话**再继续。不要自动重试，也不要自行修复属于其他 agent 领域（`create/` 集成、`villager/` 等）的文件。
- **确认可以编译时**：优先用 `--no-build-cache` / `--rerun-tasks` 或先删除编译输出再执行，避免把陈旧的 `UP-TO-DATE` / `FROM-CACHE` 快照误报为真实编译结果；报告结果时注明采用的重编译方式与平台清单。
- 单次 Gradle 调用只能构建一个 MC 版本（`-Pactive_versions=<v>`）；九平台全量验证需串行执行。

### ⚠️ 编译资源占用铁律（2026-11-10 新增，与上述守则叠加执行）

维护者的机器同时是日常用机，任何编译都不得占满性能：

- **每次本地 Gradle 调用必须带 `--max-workers=2`**（默认 worker 数 = CPU 核数，会吃满全核；CI 不受此限）。
- **多条 Gradle 调用严禁并行**：即使分属不同平台/任务也一律串行（与「单次调用只构建一个 MC 版本」叠加执行）；全平台长跑放入后台任务执行、不阻塞对话，但后台内部仍串行。
- **禁止上调内存参数**：`gradle.properties` 的 `-Xmx3G` + `org.gradle.daemon=false` 是基准，不得为提速改大堆或打开 daemon；NeoForm / ForgeGradle 反编译等 fork 进程的内存保持管线默认值。
- **重管线是占用大头**：`clean` / `--rerun-tasks` 触发的 NeoForm 全管线（反编译/重映射/重编译）单平台即可满核数分钟。「改动涉及平台必须 clean 确认」纪律不变，但全平台 clean 矩阵必须：带 `--max-workers=2`、后台串行执行，且启动前确认维护者不在重度使用机器。
- 编译启动前做两道门：**并发协作探测**（上文四信号）+ **机器负载确认**（前台重负载/游戏/渲染进行中不得启动，先征得同意或等空闲时段），都过才允许执行。

## 子代理使用守则（按任务需求规划，先询问，2026-12-30 新增）

- **按需规划，不默认拆分**：接到任务先按工作量、隔离度与依赖关系判断是否需要子代理。单点改动、步骤强顺序依赖、需要连续上下文的任务由主代理直接完成；只有存在**可独立隔离、无文件重叠**的专项工作（如跨多模块只读调研、并行盘点/核对、独立文档整理）时才规划子代理，并明确每个子代理的职责边界、读写范围与验收标准。
- **使用前必须先向用户询问**：任何子代理派发（含只读代理）之前，先向用户说明拟派数量、各自职责、权限范围（只读/可写文件域）以及是否会触发编译，**得到用户明确同意后**才启动。不得默认启用、不得先派后报；用户拒绝或未答复时由主代理自行完成。
- **与并发/资源纪律叠加**：子代理同样受「并发协作守则」与「编译资源占用铁律」约束——**禁止**子代理启动或并行触发 Gradle 构建（编译统一由主代理串行执行）；多个子代理的可写文件域必须互不重叠，且不得触碰其他 agent 活跃写入的目录；命中并发四信号立即停并报告。
- **产出由主代理核验**：子代理回报仅作材料，主代理必须核验实际文件改动、脚本输出与测试结果后再向用户汇报，不得以子代理自述代替验证。

## 构建

```bash
./gradlew :<module>:compileJava -Pactive_versions=<v>  # 快速编译单个平台
./gradlew :<module>:jar -Pactive_versions=<v>          # 打包
./gradlew :common:test                                 # common 单元测试 (JUnit 5)
```

- **提交前静态门禁**：`scripts/preflight.sh`（默认 11 道，秒级，不调 Gradle；
  `--with-gradle` 追加 `:common:test` + 架构约束；发布前用 `--strict-jar
  --require-jars`）。新增检查项时必须同步在 `scripts/check-gates-selftest.py`
  里补一条「坏夹具必须失败」的用例——否则门禁可能悄悄退化成 no-op。

- **Java**: 17（Forge 1.18.2 / 1.20.1）/ 21（v1_21_1 / fabric_1_21_1）/ 25 + `--enable-preview`（v26_1_2 / v26_2 / forge_26_1_2 / forge_26_2）/ 25 **无** preview（fabric_26_1_2：fabric-api 不带 preview 类，我们的 jar 不能要求玩家 JVM 开 preview）。toolchain 由各模块 build.gradle 指定。
- **每次 Gradle 调用只能构建一个 MC 版本**（NeoGradle userdev IDEA 扩展冲突，历史限制）。用 `-Pactive_versions=<v>` 覆盖 `gradle.properties` 的默认值（当前默认 1.21.1，便于 IDEA 直接导入 v1_21_1 模块；CI 与各 run 配置均显式传 `-P`，不受默认影响）。
- **NeoGradle 全平台统一 7.1.38**（含 v1_21_1/3/4/5——曾用 7.0.171，与 Gradle wrapper 9.5.1 配置阶段不兼容已升级）。wrapper 9.5.1 满足全部模块（forge_26_1_2 的 ForgeGradle 7 要求 ≥9.3）。
- **`forge_1_20_1` 与 `forge_1_18_2` 发布产物必须走各自 `:forge_1_20_1:renameJar` / `:forge_1_18_2:renameJar`**（`net.minecraftforge.renamer` 插件，official→SRG 重映射）：两线生产运行时都是 SRG 名，`jar` 直出产物会在第一个改名过的 Minecraft 成员调用处 `NoSuchMethodError`/`NoSuchFieldError`（2.0.0-beta 的 `CriteriaTriggers.register` 线上事故即此因）；发布物为 `build/libs/csgobox-forge-<mc>-<mod_version>-srg.jar`，普通 `jar` 产物仅 dev 用。
- **物品注册表必须是编译期常量**（v2.0.1 联机事故教训）：**禁止**在 `RegisterEvent` 里按 `config/csbox/` 内容或本地模组环境注册物品——物品注册表是同步且启动期冻结的，客户端与服务端一旦不同就会以「Failed to synchronize registry data from server / 模组版本不匹配」拒绝连接（两侧版本号还会显示成一样，极难排查）。箱子 = **数据**（`config/csbox/*.json` + 物品的 `csgobox:box_id` 标签 + 服务端同步的 `BoxRegistry`），发放走 `/csbox give <玩家> <箱子> [数量]`；要新增"随模组发布的默认箱子"就在各平台 `ModItems` 里加一个固定物品（`fixedBoxItem`），**不要**恢复动态注册。
## 架构约束（CONSTRAINT-001）

- **`common/` 不得 import 任何 `net.minecraft.*` / `net.neoforged.*`**（编译环境无 MC classpath，违反即编译失败）。共享资源（纹理/音效/lang/配方/成就）也放在 `common/src/main/resources/`。该约束由 `:common:checkCommonArchitecture` Gradle task 自动化执行（挂载在 `compileJava` 依赖上，任何编译/测试都会触发，含 forge_26_1_2 把 common 源码编进自身 classpath 的场景）。
- 平台模块通过 `srcDir project(':common').file('src/main/resources')` 共享资源。
- **`common/src/main/mcshared/`（2026-09-27 新增）— 跨时代共享的 MC 绑定源码根**：九平台经 `srcDir project(':common').file('src/main/mcshared')` 直编（`forge_1_18_2` 排除 `mcshared/wthit/**`：1.18.2 无 WTHIT 构建），存放各平台**逐字节一致**（包名归一化后哈希相同）、只依赖 1.18.2~26.2 全线稳定 MC API 与 loader 中立第三方 API（WTHIT/Cloth）的类。当前 29 类 + 1 package-info（共 30 文件，2026-12-24 随 `TerminalText` 翻译缓存新增）：`mcshared/box/BulkOpenResult`、`mcshared/packet/PacketValidation`（原包私有，已改 public）、`mcshared/gui/terminal/TerminalOfferItems`、`mcshared/gui/config/SharedClothConfigScreen`（Cloth 配置屏唯一实现，2026-11-10 自八平台副本注入式下沉：平台薄壳传 `CsgoBox.CONFIG`（实现 common `CsboxConfigAccess`）+ 文案工厂（1.18.2 传 `TranslatableComponent::new`，其余 `Component::translatable`）+ 保存回调（spec `save()` / fabric `saveConfig()`））、`mcshared/terminal/TerminalRoundData`、`mcshared/terminal/TerminalSessionCore` + `TerminalSessionManagerCore`（+ `TerminalBoxView`/`TerminalGradeView` 两视图接口，2026-11-29 终端逻辑内核下沉：平台 `TerminalSession`/`TerminalSessionManager` 改薄 facade，`Hooks` 注入 ItemCsgoBox 胶水/StateStore/玩家名与销毁通知——详见 KEY-FILES.md 终端条目）、`mcshared/gui/terminal/TerminalGfx` + 五件套核心 `TerminalChatRegion`/`TerminalOfferRegion`/`TerminalBottomRow`/`TerminalConfirmDialog`/`TerminalActionBar` + `TerminalText` 无参翻译缓存（按 `Language.getInstance()` 失效；2026-11-29 终端 GUI 内核下沉：1523 行 ×8 → 单份；平台 `TerminalGfxAdapter` 包自家 AnimRenderOps/RenderFontTool——契约=贴图 id String/renderItem2D 中心锚/renderItem3D 左上锚/clearDepth 与 modal z=101 lift 对（26.x/1.21.x no-op）/text getString/openInspect——详见 KEY-FILES.md 终端 GUI 条目）、`mcshared/command/CsboxCommandCore`（2026-11-29 命令树内核下沉：`/csbox` 全树 + help/info/reload/validate/give/upgrade/nbt-hand 共用；平台 `CsboxCommand` 只剩 Hooks 时代胶水（文本工厂/sendSuccess 形态/权限检查/参数类型/Registry/序列化）+ `nbt look` 整个执行体（时代序列化槽位不同）——详见 KEY-FILES.md 命令条目；`CommandBoxView`/`CommandGradeView` 两视图由 BoxDefinition/GradeGroup 实现，`ValidationReport` 包装平台 ValidateResult）、`mcshared/util/WorldClock`（世界钟：game ticks × 50 → ms 的唯一换算点，谈判倒计时/终端状态域专用——`getGameTime()` 的 tick 域调用（OpenBlockGuard/BoxConstraintTracker/批量屏）保持裸 tick，不得经此）、`mcshared/box/WorldIdentity`（2026-12-13 下沉：存档/服务器自动标识键 = 世界文件夹名 + 单人存档显示名，`ServerIdentity.bind` 的输入；九平台副本逐字节一致、只用 1.18.2~26.2 稳定 API）、`mcshared/wthit/RecyclerBlockProvider`、`mcshared/api/preview/` 四类（轮55 预览适配接口公开面，见下文「预览适配接口」）、`mcshared/api/audio/` 两类（轮60 检视音频接口公开面，见下文「检视音频接口」）。该目录**合法 import MC**，`checkCommonArchitecture` 只扫 `src/main/java`/`src/test/java`、不覆盖它；`check-platform-drift.py` 三个家族中这些文件已随之消失。**下沉新文件前必须先验证各平台副本归一化哈希一致**；已知暂不可下沉：`wthit/CsgoBoxWthitPlugin`（引用平台方块类）。

- **`common/src/main/mcshared26/`（2026-12-13 新增）— 26.x 专属共享源码根**：只有 5 个 26.x 模块（`v26_1_2` / `v26_2` / `forge_26_1_2` / `forge_26_2` / `fabric_26_1_2`）经 `srcDir` 编译，`v1_21_1` / `forge_1_20_1` / `fabric_1_21_1` / `forge_1_18_2` **不含**。存放只在这五代成立、且用到 26.x 专有 API（`RegistryFriendlyByteBuf` / `GuiGraphicsExtractor`）的共享类；当前 5 类：`box/GradeGroup`、`box/LoadError`、`gui/UiBackdrop`、`item/ItemCsgoKey`、`utils/RenderFontTool`（每个都先验证五平台副本归一化哈希一致、零 loader import、零平台包 import）。**其余同文副本一律不可下沉**（依赖平台的 `BoxDefinition` / block entity / `PacketTerminalState` / `AnimRenderOps` / `ArmsDealerPriceProvider`，或 26.1.2↔26.2 存在真实 MC API 差异如 `PipModelBridge` 的 `SubmitNodeCollector` 签名、`CsboxBulkResultScreen` 的 4 个变体），逐条判定见 KEY-FILES.md 下沉注。
- 依赖方向：`平台 → common`，`common` 不依赖任何平台。
- **`premium_supply_box` / `ItemPremiumBox` 永久移除（2026-08-19）**：该「军火商高级箱」物品已从代码、资源、配置与全部文档中彻底删除，**禁止以任何形式再次引入**（含历史条目复活）。`forge_26_1_2` / `forge_26_2` 的 `PlatformSmokeTest` 含反向守卫（`premiumBoxItemIsPermanentlyRemoved`）断言该字段永不回归，新增字段/资源/交易时勿再使用该命名。

## 平台模块镜像纪律（重要！）

3 个 NeoForge 平台模块**不是纯拷贝**：26.2 有 API 适配（如 `BuiltInRegistries.ITEM.get()` 返回 Optional、`spawnAtLocation(ServerLevel,...)`、`lookup()`、`MouseButtonEvent` 事件、`setScreenAndShow`、PIP 渲染器等）。**禁止用 `v26_1_2` 整文件覆盖 `v26_2`**——会破坏适配（历史教训，曾导致 v1_21_10 编译失败；该平台现已与其余 legacy 一并归档）。

跨平台改动的正确姿势：

1. 先改基准模块：new 用 `v26_1_2`（legacy 唯一模块 `v1_21_1` 直接改）
2. `scripts/mirror.sh new <rel-path>` — 仅用于**无适配差异**的纯新增文件（目标已存在会警告跳过，`--force` 覆盖，`--dry-run` 预演不写盘）
3. 有适配差异的文件用**定点合入**（`v26_1_2` → `v26_2` 手工适配；幂等合入脚本范例与 `scripts/port-12111.py` 已随 EOL 平台删除）
4. 每平台 `compileJava` 验证（增量缓存可能造假象——**改动涉及平台时用 `clean` 编译确认**）

### forge_26_1_2 同步（自 2.0.0 线起）

`forge_26_1_2` 与 `v26_1_2` 保持**特性同步**，但 loader 不同（MinecraftForge vs
NeoForge），**整文件覆盖同样禁止**。同步纪律：

1. 基准仍是 `v26_1_2`（先改基准模块）；
2. `scripts/port-forge-2612.py` 做机械转换（包名 `v26_1_2 → forge_26_1_2` +
   NeoForge→Forge import/API 映射），**只负责纯机械文件与新增文件**；
3. 有适配差异的文件（入口 `CsgoBox.java`、`Networking`、`ModItems`、`ModCapability`、
   packet handler、GUI/渲染层、AnimRenderOps 等）走**手工适配**，不得被脚本覆盖
   （`--force` 仅用于确认无本地改动时重灌）；
4. forge 侧专有的修复（如 `GuiItemMove` PIP 高清 3D、`items/` 模型定义）保留在
   forge 模块内，同步时手工合入对应 v26_1_2 改动；
5. 每次同步后：删除 `build.gradle` 中已同步的 2.0.0 排除项 → `clean compileJava`
   （`-Pactive_versions=forge-26.1.2`）→ `scripts/test-forge-2612.sh` 门禁 → 必要时
   L4 运行时回归。漂移盘点用 `scripts/port-forge-2612.py --dry-run`。

### fabric_26_1_2 同步（2026-12-05 入驻）

`fabric_26_1_2` 与 `v26_1_2` 保持**特性同步**，但 loader 与管线均不同（Fabric +
`net.fabricmc.fabric-loom` 1.15.5 无重映射 vs NeoGradle；MC 26.1+ 非混淆时代，
细节见 `docs/PORTING-fabric.md` §26.1.2）。同步纪律：

1. 基准仍是 `v26_1_2`（先改基准模块）；
2. `scripts/port-fabric-2612.py` 做机械转换（包名平移 + `ModList`→`FabricLoader` /
   `FMLPaths`→`getConfigDir` / `PacketDistributor`→PlayNetworking /
   `NeoForge.EVENT_BUS.post`→`CsgoBus.post` 等），**只负责纯机械文件与新增文件**；
   **重跑会覆盖手工件——手工件必须第一时间进 EXCLUDE**；
3. 有适配差异的文件（入口 `CsgoBox`/`CsgoBoxClient`、`Networking`、`ModItems`、
   packet、GUI/渲染层、AnimRenderOps、26.x PIP 六件）走**手工适配**，不得被脚本覆盖；
4. fabric 侧专有件保留在模块内（AW `accessWidener v1 official`、mixin、
   `fabric.mod.json` entrypoints）；26.x 五平台（`v26_1_2` / `v26_2` / `forge_26_1_2` /
   `forge_26_2` / `fabric_26_1_2`）的 vanilla 配方裸串副本——**改 common 配方后五份
   副本必须同步重生成**，见 RECIPE-AND-TESTING.md；
5. 每次同步后：`:fabric_26_1_2:compileJava`（`-Pactive_versions=fabric-26.1.2`）
   → PlatformSmokeTest / `:fabric_26_1_2:gameTestServer` 门禁 → 必要时 dev 客户端
   实测。漂移盘点用 `scripts/check-platform-drift.py`（家族 `v26_1_2|fabric_26_1_2`）
   与 `scripts/port-fabric-2612.py --dry-run`。

## 版本号管理（升级时四处同步）

`gradle.properties` 的 `mod_version=` + `neoforge.mods.toml`（模板变量 `${mod_version}` 自动注入）+ `CHANGELOG.md` + `README.md`。发布流程见 `docs/RELEASE.md`。一致性检查：`scripts/check-version.sh`（CI 的 `common-test` job 已接入）。

### ⚠️ 版本号变更铁律

- **未经维护者明确给出新版本号，严禁修改 `gradle.properties` 的 `mod_version`** —— 改版本号即发布动作，只能由维护者拍板执行。
- 教程**仅在线版**：源在 `docs/tutorials/`（文件名带版本号仅为归档习惯，与 `mod_version` 解耦），推送到 Gitee 在线仓库后由 `/csbox help` 的可点击链接打开；包内不再内置教程，`config/csbox/` 不再生成 `_tutorial_v*.md`（历史落盘文件不清理，可手动删除）。

### ⚠️ 网站提交铁律（box-editor 与正式发布对齐，2026-11-19 新增并同日修订）

- **模组新版本对应的网站功能必须随该版本正式发布一起 commit+push 上线**：新玩法字段 / 版本可见性 / schema 与 `js/data.js` 版本元数据等——先于版本上线，玩家会用网站配出游戏内不存在的字段/玩法；落后于版本上线，玩家无法配置新功能。此类改动平时保留在工作区，不单独推送——`box-editor-pages.yml` 对 main 任何 push 都会自动部署 Pages，「push 即上线」。
- **与版本无关的网站自身改动（样式 / 脚本 bug 修复、纯前端 UX 等）正常 commit+push**，单独触发 Pages 部署属预期。
- 判断是否版本耦合拿不准时，推送前先问维护者；发布清单见 `docs/RELEASE.md` §6。

## 知识库索引（必读文件，2026-11-29 拆分）

本文件只保留**规则与铁律**；平台模块档案、关键文件契约、配方/测试、平台差异矩阵已迁至
`docs/AGENT-KNOWLEDGE/`（内容不丢，只搬家）。**做对应领域改动前必须先读对应文件**：

| 文件 | 内容 | 何时读 |
|---|---|---|
| `docs/AGENT-KNOWLEDGE/KEY-FILES.md` | 关键文件行为契约、预览/检视管线硬知识、历史教训 | 改任何平台代码前 |
| `docs/AGENT-KNOWLEDGE/PLATFORM-MODULES.md` | 九平台模块档案（依赖/dev 环境/已知坑） | 动平台模块、dev 环境前 |
| `docs/AGENT-KNOWLEDGE/PLATFORM-MATRIX.md` | 平台 Java 文件差异矩阵 + 新平台矩阵（含刷新纪律） | 跨平台镜像改动前 |
| `docs/AGENT-KNOWLEDGE/RECIPE-AND-TESTING.md` | 配方时代副本规则 + 测试矩阵/GameTest 须知 | 改配方、跑测试前 |
| `docs/README.md` | docs/ 全量索引（玩家/配置/开发/测试/兼容/RFC） | 找文档时 |

`docs/tutorials/`（在线教程）与 `docs/archive/`（废弃文档，归档规则见其 README）。
