<!-- generated-by: gsd-doc-writer -->
# CS2-Box 开发指南

> 本文档涵盖 CS2-Box Minecraft 模组的本地开发配置、构建命令、代码规范、分支约定与贡献流程。

## 并发构建与多 Agent 协作（开发规则）

工作区允许同时有多个 agent 会话/维护进程参与开发。为避免构建互相踩踏，**所有自动化流程（含 AI agent）必须遵守以下规则**：

1. **启动 Gradle 构建前先探测**：只要命中任一信号，即视为「其他 agent 进程正在编译/改代码」，**本轮不启动编译**：
   - 系统进程列表中存在命令行含 `gradle` 的 `java.exe`（Windows `tasklist` / `wmic` 可查）；
   - `~/.gradle/daemon/<版本>/` 下 daemon 日志的 mtime 在最近 1–2 分钟内仍在更新；
   - 工作区任意 `*/src/` 源码文件近 60 秒内出现成批 mtime 变化；
   - 同一文件两次读取内容不一致（正被其他进程改写）。
2. **命中后**：停止编译动作，向用户报告探测到的信号与冲突风险，**等待用户发起下一轮对话**再继续；不得自动重试，不得绕过（clean / 移走文件 / 修改他人领域文件）强行编译。
3. **确认可编译时**：优先 `--no-build-cache` / `--rerun-tasks` 或先删除编译输出，避免陈旧 `UP-TO-DATE` / `FROM-CACHE` 快照掩盖真实结果；报告时注明重编译方式与平台清单。
4. 单次 Gradle 调用只能构建一个 MC 版本（`-Pactive_versions=<v>`）；九平台全量验证需串行执行。

## 前置要求

| 平台 | Java | Minecraft | NeoForge / Forge / Fabric | Gradle | NeoGradle / ForgeGradle / Loom |
|---|---|---|---|---|---|
| `v1_21_1/` | 21 | 1.21.1 | NeoForge 21.1.248 | 9.5.1 | 7.1.38 |
| `v26_1_2/` | 25 `--enable-preview` | 26.1.2 | NeoForge 26.1.2.109 | 9.5.1 | 7.1.38 |
| `v26_2/` | 25 `--enable-preview` | 26.2 | NeoForge 26.2.0.59 | 9.5.1 | 7.1.38 |
| `forge_26_1_2/` | 25 `--enable-preview` | 26.1.2 | MinecraftForge 26.1.2-64.1.0 | 9.5.1 | ForgeGradle 7.0.34 |
| `forge_26_2/` | 25 `--enable-preview` | 26.2 | MinecraftForge 26.2-65.1.1 | 9.5.1 | ForgeGradle 7.0.34 |
| `forge_1_20_1/` | 17 | 1.20.1 | MinecraftForge 47.4.22 | 9.5.1 | ForgeGradle 7.0.31 |
| `forge_1_18_2/` | 17 | 1.18.2 | MinecraftForge 40.3.0 | 9.5.1 | ForgeGradle 7.0.31 |
| `fabric_1_21_1/` | 21 | 1.21.1 | Fabric Loader 0.16.14 + Fabric API 0.116.17+1.21.1 | 9.5.1 | Loom 1.17.21 |
| `fabric_26_1_2/` | 25（无 preview） | 26.1.2 | Fabric Loader 0.20.1 + Fabric API 0.155.4+26.1.2 | 9.5.1 | fabric-loom 1.15.5（无重映射） |

Gradle Wrapper 自带,无需系统安装。

## 本地配置

### 1. 克隆仓库

```bash
git clone https://github.com/wikkd/CS2-Box.git
cd CS2-Box
```

### 2. 选择活动版本

`gradle.properties`:

```properties
active_versions=1.21.1  # 可选：1.21.1 / 26.1.2 / 26.2 / forge-26.1.2 / forge-26.2 / forge-1.20.1 / fabric-1.21.1 / fabric-26.1.2 / forge-1.18.2
```

### 3. 引导依赖（可选，通常可跳过）

TACZ（永恒枪械工坊）/ Create（机械动力）的 compileOnly jar 不入库（`*.jar` 全局忽略惯例）。v1_21_1 / forge_1_20_1 / fabric_1_21_1 三个平台在**首次 Gradle 构建时会自动运行下载脚本补齐**（`bootstrapLocalDeps` 任务，产物齐全时零开销跳过），所以直接做第 4 步即可。需要手动触发（例如给 IDE 的 Gradle 同步预热、或脚本需要代理）时：

```bash
bash scripts/bootstrap-dev.sh                 # 全部平台
bash scripts/bootstrap-dev.sh v1_21_1         # 单平台：v1_21_1 / forge_1_20_1 / fabric_1_21_1
# 国内网络慢可加镜像环境变量，见 scripts/download-*.sh 头部说明
```

forge_1_18_2 与其余平台零额外准备（1.18.2 的 TACZ 签名桩在构建内编译）。

补充说明：

- fabric_1_21_1 的补齐发生在**配置期**（Loom 对 `modCompileOnly` 急切解析，任务接线不生效）；给 IDE 首次 Gradle 同步预热时也建议先手动跑一遍上面的脚本。
- 部分校园/企业网封锁 Modrinth（Fastly）等下载源：`download-create-deps.py` 各阶段有硬超时（DNS 污染窗口内快速失败，不再挂死构建）；有代理时 `HTTPS_PROXY=... bash scripts/bootstrap-dev.sh`，或在一台可达的网络上下好后把 jar 拷进 `local-repo/`。

### 4. 构建项目

首次构建会下载 NeoForge/ForgeGradle/Loom 的 userdev 全套依赖（GB 级，十几分钟起步，之后有 Gradle 缓存）:

```bash
./gradlew :v26_1_2:build
```

构建产物:

NeoForge 平台（jar 名 `csgobox-<mc>-<mod_version>.jar`，当前 `mod_version=2.1.1`）：

- `v1_21_1/build/libs/csgobox-1.21.1-2.1.1.jar`
- `v26_1_2/build/libs/csgobox-26.1.2-2.1.1.jar`
- `v26_2/build/libs/csgobox-26.2-2.1.1.jar`

Forge 平台（jar 名 `csgobox-forge-<mc>-<mod_version>.jar`）：

- `forge_1_20_1/build/libs/csgobox-forge-1.20.1-2.1.1-srg.jar`（**发布产物**；`renameJar` 的 SRG 重映射版，1.20.1 生产必需）
- `forge_1_18_2/build/libs/csgobox-forge-1.18.2-2.1.1-srg.jar`（同上，`renameJar` SRG 重映射版）
- `forge_26_1_2/build/libs/csgobox-forge-26.1.2-2.1.1.jar`
- `forge_26_2/build/libs/csgobox-forge-26.2-2.1.1.jar`

Fabric 平台（jar 名 `csgobox-fabric-<mc>-<mod_version>.jar`）：

- `fabric_1_21_1/build/libs/csgobox-fabric-1.21.1-2.1.1.jar`
- `fabric_26_1_2/build/libs/csgobox-fabric-26.1.2-2.1.1.jar`

### 5. 运行开发客户端

```bash
# 客户端(单人创造模式)
./gradlew :v26_1_2:runClient

# 专用服务端
./gradlew :v26_1_2:runServer

# GameTest 集成测试（headless 专用服务器，单平台一条调用）
./gradlew :v26_1_2:gameTestServer -Pactive_versions=26.1.2
# 其他可跑平台：v1_21_1 / v26_2 / forge_1_18_2 / forge_1_20_1 / fabric_26_1_2
# （forge_* 的 gameTestServer 是 runGameTestServer 别名，fabric_* 是 runGametest 别名；详见 docs/TESTING.md §3.3）
```

## 构建命令

| 命令 | 说明 |
|---|---|
| `./gradlew build` | 编译所有模块(由 `active_versions` 决定) |
| `./gradlew :v26_1_2:compileJava` | 仅编译 v26_1_2,快速检查语法 |
| `./gradlew :v26_1_2:runClient` | 启动 v26_1_2 客户端 |
| `./gradlew :v26_1_2:runServer` | 启动 v26_1_2 专用服务端 |
| `./gradlew :v1_21_1:runClient` | 启动 v1_21_1 客户端 |
| `./gradlew :fabric_1_21_1:runClient` | 启动 fabric_1_21_1 客户端（Loom 默认 run 配置） |
| `./gradlew :fabric_26_1_2:runClient` | 启动 fabric_26_1_2 客户端（Loom 1.15.5，无重映射） |
| `./gradlew :fabric_26_1_2:jar -Pactive_versions=fabric-26.1.2` | 构建 fabric_26_1_2 发布 jar（非混淆时代 plain `jar` 即产物） |
| `./gradlew :forge_1_20_1:renameJar -Pactive_versions=forge-1.20.1` | Forge 1.20.1 生产 jar（SRG 重映射，产出 `-srg.jar`；直接 `jar` 产物只供 dev） |
| `./gradlew :forge_1_18_2:renameJar -Pactive_versions=forge-1.18.2` | Forge 1.18.2 生产 jar（SRG 重映射，产出 `-srg.jar`；直接 `jar` 产物只供 dev） |
| `./gradlew :<module>:gameTestServer -Pactive_versions=<v>` | 在测试服务器中运行集成测试（六平台支持，见 `docs/TESTING.md` §3.3） |
| `bash scripts/preflight.sh` | 11 道静态门禁（秒级、不调 Gradle）；`--with-gradle` 追加 `:common:test` + 架构约束 |
| `scripts/local-test-pipeline.sh` | 本地 L1/L2/L3 串行全量流水线（带并发探测、负载门与 `--max-workers=2`） |
| `./gradlew clean` | 删除所有 build/ 目录 |
| `./gradlew tasks --all` | 列出所有可用 Gradle 任务 |

## 代码规范

- **缩进**:4 空格(不用 Tab)
- **行尾**:Unix 风格(LF)
- **编码**:UTF-8
- **Java 命名**:标准 Java 命名约定
- **最大行长度**:120 字符
- **公共 API**:必须加 Javadoc
- **不可变数据**:用 `Record` 类(参见 `BoxDefinition.java`)
- **数据序列化**:用 NeoForge `Codec`(持久化)和 `StreamCodec`(网络流)

### Multiloader 关键约束

- **`common/` 不允许** `import net.minecraft.*` 或 `import net.neoforged.*` / `net.minecraftforge.*`（`:common:checkCommonArchitecture` 自动拦截）
- 所有 GUI / Attachment / 网络上下文 / 注册表访问留在平台模块
- 修改 `common/` 后**必须**在全部受影响平台重新构建验证；**每次 Gradle 调用只能构建一个 MC 版本**，用 `-Pactive_versions=<v>` 指定（`1.21.1` / `26.1.2` / `26.2` / `forge-26.1.2` / `forge-26.2` / `forge-1.20.1` / `fabric-1.21.1` / `fabric-26.1.2` / `forge-1.18.2`）
- 验证一律带 `clean`（增量缓存可能造假象）：

```bash
./gradlew :common:test                                          # common 单测 + 架构检查
./gradlew :v26_1_2:clean :v26_1_2:compileJava -Pactive_versions=26.1.2
./gradlew :v26_2:clean   :v26_2:compileJava   -Pactive_versions=26.2
./gradlew :v1_21_1:clean :v1_21_1:compileJava -Pactive_versions=1.21.1
./gradlew :forge_26_1_2:clean :forge_26_1_2:compileJava -Pactive_versions=forge-26.1.2
```

- **镜像纪律**：跨平台改动先改基准 `v26_1_2`（legacy 线直接改 `v1_21_1`），再定点合入其余平台；**禁止整文件覆盖** `v26_2` / `forge_*` / `fabric_*`（有 API 适配差异），纯新增文件用 `scripts/mirror.sh new <rel-path>`，forge/fabric 同步用 `scripts/port-forge-2612.py` / `port-forge-262.py` / `port-forge-1182.py` / `port-fabric-1211.py` / `port-fabric-2612.py`（仅机械转换）+ 手工适配；镜像漂移基线见 `scripts/check-platform-drift.py` + `scripts/drift-baseline.json`，静态门禁总入口 `scripts/preflight.sh`
- `CONFIG` 是 `public static final`,**不要写 `null` 守卫**

### 多平台 API 差异

| 维度 | v1_21_1 | v26_1_2 |
|---|---|---|
| Screen 渲染入口 | `render(GuiGraphics,...)` | `extractRenderState(GuiGraphicsExtractor,...)` |
| 矩阵 API | `PoseStack` | `Matrix3x2f`(`guiGraphics.pose()`) |
| 渲染管道 | 静态 `RenderSystem` | decoupled `RenderPipelines` |
| 3D 物品预览 | `BakedModel` 管线 | `Icon3DRenderer`(PIP 3D) |
| Blit 签名 | 9-arg overload | `guiGraphics.blit(RenderPipeline,...)` |

GUI 代码先以 v26_1_2 为基准落地,再定点合入其余平台。

## 分支约定

- `main` — 稳定发布分支
- 功能分支命名:`feat/描述`、`fix/描述`、`docs/描述`、`refactor/描述`
- 所有 PR 指向目标开发分支

## Pull Request 流程

1. 从目标分支创建功能分支
2. 在改动的模块下运行 `./gradlew :<module>:build` 确保编译成功
3. 用 `./gradlew :<module>:runClient` 在游戏中测试更改
4. 跨平台验证(如改动影响 `common/`)
5. 提交包含清晰更改描述的 PR

## 项目结构

```
CS2-Box/
├── common/                              # 跨版本业务逻辑 + 共享资源
│   ├── src/main/java/com/reclizer/csgobox/
│   │   ├── box/                         # BoxGrades / BoxRegistryStore / BoxStripGenerator / 价格表 / schema 校验 / EditorPack
│   │   ├── logic/                       # GradeMap / OddsCalculator / OpenBlockGuard / PityPolicy(保底) / 约束追踪
│   │   ├── storage/                     # StorageRules / StorageCountFormat（库存存储组件规则内核）
│   │   ├── config/                      # CsboxConfigDefaults（九平台配置默认值唯一来源）
│   │   ├── terminal/                    # NegotiationModel 谈判状态机 / 磨损 / 库存
│   │   └── utils/                       # ColorTools / OverlayColor / GuiRegion 等
│   ├── src/main/mcshared/               # 跨时代共享 MC 绑定源码根（各平台 srcDir 直编）
│   ├── src/main/mcshared26/             # 26.x 专属共享源码根（仅 5 个 26.x 平台直编）
│   ├── src/test/java/                   # JUnit 5 单测（60 测试类 / 574 用例）
│   └── src/main/resources/              # 共享资源(纹理、配方、advancement、lang、音效、战利品表等；教程仅在线版)
│
├── v1_21_1/                             # MC 1.21.1 / NeoForge 21.1.248 / Java 21（legacy era）
│   └── src/main/java/com/reclizer/csgobox/v1_21_1/
│       ├── CsgoBox.java                 # 模组入口
│       ├── advancement/                 # OpenedBoxTrigger / ModLoadedTrigger
│       ├── capability/                  # 玩家数据附件
│       ├── command/                     # /csbox 命令
│       ├── config/                      # CsboxConfig (ModConfigSpec)
│       ├── event/                       # ClickEvent / ModEvents
│       ├── gui/                         # CsboxScreen / CsboxProgressScreen / CsLookItemScreen
│       ├── item/                        # ItemCsgoBox / ItemCsgoKey / ModItems
│       ├── packet/                      # 网络协议接线 + BoxOpenExecutor
│       └── utils/                       # 共享工具类
│
├── v26_1_2/                             # MC 26.1.2 / NeoForge 26.1.2.109 / Java 25（decoupled era，跨平台基准）
│   └── src/main/java/com/reclizer/csgobox/v26_1_2/
│       ├── (同 v1_21_1 结构)
│       ├── gui/pip/                     # 独有:Icon3DRenderer / Icon3DRenderState
│       ├── service/                     # OpenService / TerminalBuyService（packet 编排服务层）
│       └── utils/                       # 独有:ButtonPalette / RenderFontTool
│
├── v26_2/                               # MC 26.2 / NeoForge 26.2.0.59 / Java 25（v26_1_2 + 26.2 API 适配）
├── forge_26_1_2/                        # MC 26.1.2 / MinecraftForge 64.1.0 / Java 25（与 v26_1_2 特性同步）
│   └── 手工适配:入口 / Networking / ModItems / GUI / AnimRenderOps 等
├── forge_26_2/                          # MC 26.2 / MinecraftForge 65.1.1 / Java 25（forge_26_1_2 + 26.2 适配）
├── forge_1_20_1/                        # MC 1.20.1 / MinecraftForge 47.4.22 / Java 17（SRG 发布、SimpleChannel、NBT）
├── fabric_1_21_1/                       # MC 1.21.1 / Fabric Loader 0.16.14 / Java 21（Loom，modCompileOnly TACZ）
├── fabric_26_1_2/                       # MC 26.1.2 / Fabric Loader 0.20.1 / Java 25（fabric-loom 1.15.5 无重映射、无 preview）
├── forge_1_18_2/                        # MC 1.18.2 / MinecraftForge 40.3.0 / Java 17（无 GuiGraphics，全 PoseStack）
│
├── settings.gradle                       # 模块注册 + active_versions 切换
├── gradle.properties                     # mod_version / pack_format / active_versions
└── docs/                                 # 项目文档
```

## IDE 配置

### IntelliJ IDEA

1. 打开项目根目录
2. 出现提示时选择 "Import Gradle Project"
3. 等待 Gradle 同步完成
4. 运行配置自动生成(`runClient`、`runServer` 等)

### Eclipse

```bash
./gradlew eclipse
```

然后导入生成的 Eclipse 项目文件。

### VS Code

需安装 `Extension Pack for Java` + `Gradle for Java` 扩展。

## 故障排除

### JDK 版本错误导致构建失败

```bash
# 检查 Java 版本
java -version

# 如需要,从 https://adoptium.net/ 安装 JDK 21 / 25
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
```

### Gradle Daemon 问题

```bash
./gradlew --stop
./gradlew :v26_1_2:build
```

### 资源缺失

`common/src/main/resources/` 由九个平台共享。如果 v26_1_2 启动时找不到 `csgo_background.png`,检查 `v26_1_2/build.gradle` 的 `sourceSets.main.resources.srcDirs` 是否包含 common 路径。

## 相关文档

- [README.md](../README.md) — 项目概述
- [docs/ARCHITECTURE.md](./ARCHITECTURE.md) — 系统设计
- [docs/CONFIGURATION.md](./CONFIGURATION.md) — 配置选项
- [docs/TESTING.md](./TESTING.md) — 测试指南
- [CONTRIBUTING.md](../CONTRIBUTING.md) — 贡献流程
