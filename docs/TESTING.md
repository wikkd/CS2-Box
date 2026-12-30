# CS2-Box 测试指南

> 测试分层（L1 单测 → L5 渠道 soak）、CI 矩阵与 GameTest 编写须知以
> [`docs/TESTING-PIPELINE.md`](./TESTING-PIPELINE.md) 为权威；本文是面向开发者的实操总览：
> 怎么跑、测试放哪里、当前各平台测了什么、手工回归去哪看。

## 1. 测试现状一览

| 层 | 内容 | 入口 | 覆盖 |
|---|---|---|---|
| L1 静态门禁 | 版本同步 / 漂移 / 架构 / 资源 / jar 内容 / 门禁自测等 | `scripts/preflight.sh`（默认 11 道，不调 Gradle） | 全仓库 |
| L1 单测 | common JUnit 5：60 个测试类 / 70 个 XML suite（含 `@Nested`）/ 574 用例 | `./gradlew :common:test` | 纯逻辑（概率/档位/保底/约束/解析/存储规则等） |
| L1 平台冒烟 | `PlatformSmokeTest`（JUnit 5，入口类可加载） | `./gradlew :<module>:test -Pactive_versions=<v>` | 九平台全部有 |
| L2 构建矩阵 | `compileJava` + 平台单测 + `checkDistSafety`（Fabric 跳过）+ assemble + jar 内容 + 热类字节码检查 | `.github/workflows/build.yml` / `scripts/local-test-pipeline.sh --layer l2` | 九平台 |
| L3 GameTest | 真实专用服务器内跑服务端权威链路 | `./gradlew :<module>:gameTestServer -Pactive_versions=<v>` / `.github/workflows/gametest.yml` | 六平台（见下表） |
| L4 运行时 E2E | scope + 落盘、真实客户端/专用服 LiveCheck（14 场景 + 视觉/性能探针）、生产 jar boot、GUI/动画/多人同步人工抽查 | `scripts/test-scope-l4.sh`、`scripts/livecheck/`、`docs/RELEASE.md` §3、`docs/RUNTIME-UI-TESTING.md`、`docs/LIVECHECK.md` | 自动化（Windows / macOS）+ 发布前人工 |
| L5 渠道 soak | beta 渠道 + 社区反馈 | `docs/RELEASE.md` | 发布后 |

本地一键串行入口：`scripts/local-test-pipeline.sh`（L1/L2/L3，自动做并发探测与负载门，
每次 Gradle 带 `--max-workers=2 --no-build-cache`，单平台一条 Gradle 调用；
用法见 `docs/TESTING-PIPELINE.md`「本机完整测试流程」）。

## 2. 前置要求

| 平台 | Java | 说明 |
|---|---|---|
| `forge_1_18_2` / `forge_1_20_1` | 17 | ForgeGradle 7.x |
| `v1_21_1` / `fabric_1_21_1` | 21 | NeoForge 21.1 / Loom 1.17.21 |
| `v26_1_2` / `v26_2` / `forge_26_1_2` / `forge_26_2` | 25 + `--enable-preview` | NeoForge / Forge 26.x 线 |
| `fabric_26_1_2` | 25（**无** preview） | fabric-api 不带 preview 类，jar 不能要求玩家 JVM 开 preview |

- Gradle Wrapper 项目自带（9.5.1），无需系统安装；附加 JDK 可在
  `~/.gradle/gradle.properties` 的 `org.gradle.java.installations.paths` 指向本地安装。
- 每次 Gradle 调用只能构建一个 MC 版本，必须带 `-Pactive_versions=<v>`；并发协作探测与
  `--max-workers=2` 纪律见 `AGENTS.md`。
- `local-repo/` 中非提交的 compileOnly 依赖（TACZ / Create / Curios 等）缺失时按 CI 顺序运行
  `scripts/download-tacz.sh` / `scripts/download-tacz-1201.sh` / `scripts/download-create-deps.py` /
  `bash scripts/download-curios-1211.sh` / `bash scripts/download-tacz-fabric.sh`，或直接
  `bash scripts/bootstrap-dev.sh [平台]`。

## 3. 运行测试

### 3.1 静态门禁与 common 单测

```bash
bash scripts/preflight.sh                          # 11 道静态门禁（秒级，不调 Gradle）
bash scripts/preflight.sh --with-gradle            # 追加 :common:test + checkCommonArchitecture
bash scripts/preflight.sh --strict-jar --require-jars   # 发布前口径
./gradlew :common:test                             # 60 个测试类 / 574 用例
./gradlew :common:checkCommonArchitecture          # CONSTRAINT-001
```

注意：`check-jar-contents.py` 在 CI `build.yml` 的 `build` 矩阵每行 assemble 之后运行
（不在 `common-test` job 中）；`check-dev-cache.py` 不在 `build.yml` 中，只由本地
`preflight.sh` 执行。

### 3.2 平台冒烟测试

```bash
./gradlew :v26_1_2:test -Pactive_versions=26.1.2
./gradlew :fabric_26_1_2:test -Pactive_versions=fabric-26.1.2
```

九平台均有 `PlatformSmokeTest`（入口类可加载，不初始化 MC 运行时）。

### 3.3 GameTest 服务器（L3 主要方式）

统一命令（headless 专用服务器，退出码 = 失败用例数；6 平台矩阵见 `gametest.yml`）：

```bash
./gradlew :v1_21_1:gameTestServer -Pactive_versions=1.21.1
./gradlew :v26_1_2:gameTestServer -Pactive_versions=26.1.2
./gradlew :v26_2:gameTestServer -Pactive_versions=26.2
./gradlew :forge_1_18_2:gameTestServer -Pactive_versions=forge-1.18.2
./gradlew :forge_1_20_1:gameTestServer -Pactive_versions=forge-1.20.1
./gradlew :fabric_26_1_2:gameTestServer -Pactive_versions=fabric-26.1.2
```

- `forge_1_18_2` / `forge_1_20_1` 的 `gameTestServer` 是别名 → `runGameTestServer`；
  `fabric_1_21_1` / `fabric_26_1_2` 是别名 → `runGametest`。
- 无单个方法过滤参数（不要用 `--tests`）；要缩小范围请用
  `scripts/local-test-pipeline.sh --module <module>` 单平台回归，或在本地临时注释用例。
- CI 的 `gametest.yml` 在 job 内 grep `@GameTest` / `@GameTestHolder` /
  `RegisterGameTestsEvent`，扫不到用例直接跳过。

当前 GameTest 覆盖：

| 平台 | 本模组用例 | 注册机制 | 说明 |
|---|---|---|---|
| `v1_21_1` | 12 | `@GameTestHolder` 注解扫描 | |
| `forge_1_18_2` | 12 | `@GameTestHolder` 注解扫描 | 无 `helper.assertTrue`，套件内 `check()` 抛 `GameTestAssertException` |
| `forge_1_20_1` | 15 | `@GameTestHolder` 注解扫描 | 额外 3 例库存存储组件（规则/包边界/自动化与比较器） |
| `v26_1_2` | 13 + vanilla `always_pass` = 14 | `RegisterGameTestsEvent` + TEST_FUNCTION 注册表 | 额外配方加载用例 |
| `v26_2` | 13 + vanilla `always_pass` = 14 | `RegisterGameTestsEvent` 事件 | 同上 |
| `fabric_26_1_2` | 13 + vanilla `always_pass` = 14 | `fabric-gametest` entrypoint（`@GameTest` 注解 v1） | 同上 |
| `forge_26_1_2` | — | 上游无注册路径 | 不跑 L3（`gatherTests` 无调用方） |
| `forge_26_2` | — | 上游无注册路径 | 同上 |
| `fabric_1_21_1` | — | 套件已就位 | dev run 被上游 Loom `officialMojangMappings` 半重映射 bug 阻断，不入 CI |

用例覆盖：config→registry 加载（含 `_prices.json` 定价联动）、单开 E2E（发放/消耗/GRADE 印记/
10-tick 防连点）、缺钥匙拒开、`first_open` 保底强制、`max_per_player` 上限、terminal 被 box
executor 拒绝；终端机 3 小时超时→uid 销毁、坏箱子 JSON→带行号 `LoadError` 不拖垮其余箱子、
`/csbox` 指令树全量、item-spec count 与 NBT/组件解析、`PacketSyncBoxDefinitions` 全注册表
wire 往返、军火商报价解析（legacy `gametestArmsDealerOffersResolve` / 26.x 与 fabric_26_1_2
`gametestArmsDealerTradeSetsResolve`）、26.x 配方加载 `gametestRecipesLoadWithoutErrors`；
`forge_1_20_1` 另有 `gametestWeaponCrateStorageRules` / `gametestStoragePacketBounds` /
`gametestWeaponCrateAutomationAndComparator`。

### 3.4 平台专属发布门禁脚本

```bash
bash scripts/test-forge-2612.sh     # forge_26_1_2（L0-L3）
bash scripts/test-forge-262.sh      # forge_26_2
bash scripts/test-forge-1201.sh     # forge_1_20_1
```

详见 `docs/TESTING-FORGE-2612.md` / `docs/TESTING-FORGE-262.md` / `docs/TESTING-FORGE-1201.md`。
`forge_1_18_2` 运行时回归按 `docs/PORTING-forge-1182.md` 的限制说明执行。

## 4. 编写新测试

### 4.1 common 单元测试（JUnit 5）

放在 `common/src/test/java/com/reclizer/csgobox/...`，类名 `XxxTest.java`；纯 JDK 逻辑
（概率、档位、保底、约束、解析、存储规则等）优先补 common 单测。当前主力套件：
`BoxJsonSchemaValidatorTest`（68 用例，17 个根 XML 经 `@Nested` 展开）、`StorageRulesTest`（9）+
`StorageRulesPropertyTest`（3）、`AdvancementResourcesTest`、`VillagerPricingConfigTest` 等。
`@Nested` 子类会展开为独立 XML suite，核对总数时看 `common/build/test-results/test/*.xml`。

### 4.2 GameTest 集成测试

文件位置：各平台 `<module>/src/main/java/com/reclizer/csgobox/<module>/gametest/CsgoBoxGameTests.java`
（随主 jar 发布；已知残留见 `docs/RELEASE.md` §4）。方法命名 `gametestXxx`；每个用例用
fresh mock 玩家（随机 uuid）+ 独立 box id 隔离状态，涉及共享 registry/loader 状态的用例
按 platform 惯例走独立 batch / environment。

注册机制分代：

- NeoForge 21.1 / Forge legacy：`@GameTestHolder("csgobox")` 注解扫描 + `@GameTest(...)`；
- NeoForge 26.x：无注解扫描，`RegisterGameTestsEvent` + `TEST_FUNCTION` 注册表 +
  每用例独立 environment（userdev run 模板自带 `neoforge.enableGameTest=true`）；
- Fabric：`fabric-gametest` entrypoint（`fabric.mod.json`）。`fabric_1_21_1` 实现
  `FabricGameTest` 接口 + vanilla `@GameTest`；`fabric_26_1_2` 用 fabric-api 的
  `net.fabricmc.fabric.api.gametest.v1.GameTest` 注解（属性 environment/structure/maxTicks），
  **无 `FabricGameTest` 接口**，entrypoint 类需 plain class + public 无参构造器。

编写须知（完整版见 `docs/TESTING-PIPELINE.md` §L3「GameTest 编写须知」）：

- 模板 `.nbt` 必须 gzip 压缩；1.21.1/26.x 用单数 `structure/`，1.18.2/1.20.1 用复数
  `structures/`；DataVersion 只能升不能降（2975 / 3465 / 3955 / 4790 / 4903）。
- mock 玩家：1.21+ `makeMockPlayer(GameType)`；1.20.1 无参 `makeMockSurvivalPlayer()`；
  1.18.2 无参 `makeMockPlayer()`。不要用 `makeMockServerPlayerInLevel`。
- fixture 物品必须定价，且用 `ensureFixturePrices(dir)` 合并进已有 `_prices.json`；
  fixture 落在各平台 run 目录 `config/csbox/`（gitignore，改 fixture 后需手动删旧文件）。
- `ItemStack` / `PityPolicy` / `MutableComponent` 全时代无 `equals`，断言用套件内
  `definitionsEqual` 一类显式比较器。
- 26.x 测试函数是 `Consumer<GameTestHelper>`，不能声明 `throws IOException`；
  1.18.2 无 `helper.assertTrue`；26.x `CompoundTag.getInt` 返回 `Optional`。

## 5. CI 工作流

`.github/workflows/` 共 6 个：

| 工作流 | 内容 |
|---|---|
| `build.yml` | 九平台 `build` 矩阵（`compileJava` → 平台单测 → `checkDistSafety`（Fabric 跳过）→ assemble → `check-jar-contents.py --strict --require-all` → `check-hot-class-refs.py --bytecode-only` → 上传）+ `common-test` job（11 步：版本同步、AnimRenderOps 漂移、平台镜像漂移、架构约束、compat-pack id、门禁自测、热类源码引用、语言键集、时代副本、物品模型定义、common 单测） |
| `gametest.yml` | 六平台 GameTest 矩阵（`1.21.1` / `26.1.2` / `26.2` / `forge-1.18.2` / `forge-1.20.1` / `fabric-26.1.2`），job 名 `GameTest ${{ matrix.mc }}` |
| `pr-checks.yml` | PR 描述模板与自查勾选校验（`PR description check`） |
| `box-editor-pages.yml` | box-editor GitHub Pages 自动部署 |
| `box-editor-smoke.yml` | box-editor Playwright 冒烟（独立可选） |
| `publish-stores.yml` | 发布渠道（Modrinth/CurseForge）发布流水线 |

分支保护所需 check 清单见 `docs/CI-PROTECTION.md`（共 17 个）。

## 6. 手动 / 运行时回归

GUI 渲染、动画、音效、多人同步与生产 SRG jar 无法由 L1–L3 自动覆盖：

- 发布前人工清单：`docs/RELEASE.md` §3（开箱动画、批量开箱、磨损、成就、命令、终端机四区、
  村民交易、双客户端定义同步、`/csbox reload` 等）；
- GUI 自动化（CGEvent 驱动 + 帧缓冲像素断言）：`docs/RUNTIME-UI-TESTING.md`；
- 真实客户端 LiveCheck（生产客户端 + 专用服）：`docs/LIVECHECK.md`、
  `docs/LIVECHECK-REPORT.md`、`docs/LIVECHECK-ALL-VERSIONS.md`；
- scope + 进服落盘 L4：`scripts/test-scope-l4.sh`（Windows / Git Bash / macOS / Linux 通用，
  需 `JOIN_ATTEMPTS=5` 与 dev 服 RCON 配置；命令见 `docs/TESTING-PIPELINE.md`「本机完整测试流程」，
  夹具与阶段说明见 `docs/AGENT-KNOWLEDGE/RECIPE-AND-TESTING.md`）。
- macOS / Linux 联机同步 L4：`scripts/livecheck/print_run.gradle` + `dev_platform.py` +
  `bridge_universal/build.py` + `run_version_sync.py`（universal LiveBridge + 本机 dev 客户端/专用服，
  14 个联机同步场景全绿；命令见 `docs/TESTING-PIPELINE.md`「本机完整测试流程」）。

## 7. 调试失败的测试

1. 先看退出码与日志：GameTest 服务器日志在各平台 `run(s)/logs/latest.log` 或
   `build/` 相关目录；本地流水线日志在 `local-tmp/test-pipeline-<时间戳>/<stage>-<module>.log`
   与 `summary.txt`。
2. 单平台复现：`scripts/local-test-pipeline.sh --module <module>` 或直接
   `./gradlew :<module>:gameTestServer -Pactive_versions=<v>`。
3. 确认 fixture/模板：检查 run 目录 `config/csbox/` 中残留旧 fixture、`structure(s)/*.nbt`
   是否被正确加载（`Missing test structure` 线索）。
4. IDE 调试：以 Debug 模式启动对应模块的 `gameTestServer` 运行配置并在测试方法上打断点；
   IDEA 共享运行配置见 `docs/AGENT-KNOWLEDGE/PLATFORM-MODULES.md`。
