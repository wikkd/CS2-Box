<!-- generated-by: gsd-doc-writer -->
# 为 CS2-Box 贡献代码

感谢你考虑贡献 CS2-Box。本文档覆盖本地开发环境、代码规范、分支约定、PR 流程与问题报告。

## 开发环境配置

### 快速配置

1. 安装 **Git**（Windows 上会附带 bash；JDK 无需手动安装——Gradle toolchain 经 foojay 自动下载 17/21/25）
2. 克隆仓库：`git clone https://github.com/wikkd/CS2-Box.git && cd CS2-Box`
3. 配置活动版本（默认 `1.21.1`）：编辑 `gradle.properties` 中的 `active_versions`，可选值 `1.21.1` / `26.1.2` / `26.2` / `forge-26.1.2` / `forge-26.2` / `forge-1.20.1` / `fabric-1.21.1` / `fabric-26.1.2` / `forge-1.18.2`
4. 验证构建：`./gradlew :v26_1_2:build` 或 `./gradlew :v1_21_1:build`。v1_21_1 / forge_1_20_1 / fabric_1_21_1 首次编译会自动补齐不入库的 TACZ/Create 依赖（详见 [docs/DEVELOPMENT.md §引导依赖](docs/DEVELOPMENT.md)）；国内网络慢可先跑 `bash scripts/bootstrap-dev.sh` 并按需设置镜像变量
5. 启动开发客户端：`./gradlew :v26_1_2:runClient`（或 `:v1_21_1:runClient` / `:v26_2:runClient`）

### 构建矩阵

| `active_versions` | Gradle 项目 | 编译命令 | 启动客户端 |
|---|---|---|---|
| `1.21.1`(默认) | `:v1_21_1` | `./gradlew :v1_21_1:compileJava` | `./gradlew :v1_21_1:runClient` |
| `26.1.2` | `:v26_1_2` | `./gradlew :v26_1_2:compileJava` | `./gradlew :v26_1_2:runClient` |
| `26.2` | `:v26_2` | `./gradlew :v26_2:compileJava` | `./gradlew :v26_2:runClient` |
| `forge-26.1.2` | `:forge_26_1_2` | `./gradlew :forge_26_1_2:compileJava` | `./gradlew :forge_26_1_2:runClient` |
| `forge-26.2` | `:forge_26_2` | `./gradlew :forge_26_2:compileJava` | `./gradlew :forge_26_2:runClient` |
| `forge-1.20.1` | `:forge_1_20_1` | `./gradlew :forge_1_20_1:compileJava` | `./gradlew :forge_1_20_1:runClient` |
| `fabric-1.21.1` | `:fabric_1_21_1` | `./gradlew :fabric_1_21_1:compileJava` | `./gradlew :fabric_1_21_1:runClient` |
| `fabric-26.1.2` | `:fabric_26_1_2` | `./gradlew :fabric_26_1_2:compileJava` | `./gradlew :fabric_26_1_2:runClient` |
| `forge-1.18.2` | `:forge_1_18_2` | `./gradlew :forge_1_18_2:compileJava` | `./gradlew :forge_1_18_2:runClient` |

由于 NeoGradle 7.x 在同一 Gradle invocation 中只能加载一个版本（参考 `settings.gradle` 注释），每次构建只启用一个 `active_versions`。CI / 手工 build 需要串行切换各版本（本地可用 `scripts/local-test-pipeline.sh` 串行跑 L1–L3）。

### 项目结构

仓库是 multiloader Gradle 多模块结构:

```
CS2-Box/
├── common/                          # 跨版本业务逻辑 + 共享资源
│   └── src/main/
│       ├── java/com/reclizer/csgobox/
│       │   ├── box/                  # BoxDefaults / BoxGrades / BoxRegistryStore / BoxStripGenerator / schema 校验
│       │   ├── logic/                # GradeMap / OddsCalculator / OpenBlockGuard
│       │   ├── storage/              # StorageRules / StorageCountFormat(库存存储组件规则内核)
│       │   ├── config/               # CsboxConfigDefaults(九平台配置默认值唯一来源)
│       │   ├── terminal/             # NegotiationModel / TerminalAnims / WearBands / WearPenalty(平台无关)
│       │   └── utils/                # ColorTools / OverlayColor / GuiRegion / EntityChineseMap / Easing 等
│       ├── mcshared/                 # 跨时代共享 MC 绑定源码根(九平台直编)
│       ├── mcshared26/               # 26.x 专属共享源码根(5 个 26.x 平台直编)
│       └── resources/                # 共享资源(纹理、音效、配方、advancement、lang、战利品表)
├── v1_21_1/                         # MC 1.21.1 / NeoForge 21.1.248 / Java 21
│   └── src/main/java/com/reclizer/csgobox/v1_21_1/
│       ├── CsgoBox.java              # 模组入口
│       ├── advancement/              # 自定义进度触发器
│       ├── box/                      # BoxDefinition / BoxRegistry / BoxJsonLoader / GradeGroup
│       ├── capability/               # NeoForge 玩家数据附件
│       ├── command/                  # 服务端控制台命令
│       ├── config/                   # TOML 配置处理
│       ├── event/                    # 事件订阅(客户端/服务端)
│       ├── gui/                      # 客户端 UI 界面
│       ├── item/                     # 物品定义和注册
│       ├── packet/                   # 网络协议接线
│       ├── sounds/                   # 音效事件定义
│       └── utils/                    # EntityChineseMap / GuiItemMove / IconListTools / RandomItem / RenderFontTool
├── v26_1_2/                         # MC 26.1.2 / NeoForge 26.1.2.109 / Java 25
│   └── src/main/java/com/reclizer/csgobox/v26_1_2/
│       ├── (同 v1_21_1 结构,外加 26.x 特有适配)
│       ├── gui/pip/                  # 独有:Icon3DRenderer + Icon3DRenderState (PIP 3D 管线)
│       └── utils/                    # 独有:ButtonPalette + 26.x 适配的 RenderFontTool
├── v26_2/                           # MC 26.2 / NeoForge 26.2.0.59 / Java 25
│   └── src/main/java/com/reclizer/csgobox/v26_2/
│       ├── (与 v26_1_2 镜像结构,当前代码为 v26_1_2 复制 + 包名替换)
│       └── (含 26.2 decoupled API 适配:setScreenAndShow / HudVisibility 等)
├── forge_26_1_2/                    # MC 26.1.2 / MinecraftForge 26.1.2-64.1.0 / Java 25（正式发布模块）
│   └── src/main/java/com/reclizer/csgobox/forge_26_1_2/
│       └── (与 v26_1_2 特性同步,loader 为 MinecraftForge;经 scripts/port-forge-2612.py + 手工适配)
├── forge_26_2/                      # MC 26.2 / MinecraftForge 26.2-65.1.1 / Java 25（正式发布模块）
│   └── src/main/java/com/reclizer/csgobox/forge_26_2/
│       └── (以 forge_26_1_2 为基准迁移，loader 为 MinecraftForge；经 scripts/port-forge-262.py + 手工适配)
├── forge_1_20_1/                    # MC 1.20.1 / MinecraftForge 47.4.22 / Java 17（正式发布模块，1.20.1 回移）
│   └── src/main/java/com/reclizer/csgobox/forge_1_20_1/
│       └── (以 forge_26_1_2 为基准回移，复用 common/ 纯 Java 逻辑；Networking/Capability/渲染三大重写)
├── forge_1_18_2/                    # MC 1.18.2 / MinecraftForge 40.3.0 / Java 17（正式发布模块，无 GuiGraphics）
├── fabric_1_21_1/                   # MC 1.21.1 / Fabric Loader 0.16.14 / Java 21（Loom，modCompileOnly TACZ）
├── fabric_26_1_2/                   # MC 26.1.2 / Fabric Loader 0.20.1 / Java 25（fabric-loom 1.15.5 无重映射）
├── settings.gradle                  # 模块注册 + active_versions 动态 include
├── gradle.properties                # mod_version / pack_format / active_versions
├── scripts/                         # 构建/镜像/门禁/测试脚本（preflight.sh、local-test-pipeline.sh 等）
└── docs/                            # 项目文档
```

## 代码规范

- **语言**:Java 21 / 25（由 toolchain 强制）
- **构建系统**:Gradle + NeoForged userdev 插件
- **代码风格**:
  - 遵循标准 Java 命名规范
  - 4 空格缩进,LF 行尾
  - 最大行长度:120 字符
  - 公共 API 添加 Javadoc 注释
  - 使用 `Record` 类处理不可变数据结构(参见 `BoxDefinition.java`)
  - 使用 NeoForge 的 `Codec` 和 `StreamCodec` 进行数据序列化
  - **Cloth Config 可选（仅客户端 GUI）**：存储始终是 `ModConfigSpec`/`ForgeConfigSpec` TOML；Cloth 屏只读/写同一份 `ConfigValue`（见 `docs/CONFIGURATION.md`）
- **构建命令**:
  - `./gradlew build` — 完整构建
  - `./gradlew :v26_1_2:compileJava` — 快速编译检查
  - `./gradlew :v26_1_2:runClient` — 启动 v26_1_2 客户端
  - `./gradlew :v1_21_1:runClient` — 启动 v1_21_1 客户端
  - `./gradlew :v26_1_2:runServer` — 启动 v26_1_2 服务端
  - `./gradlew :v26_1_2:gameTestServer -Pactive_versions=26.1.2` — 运行 GameTest 集成测试（六平台支持，模块名与 `-Pactive_versions` 按平台替换）
  - `bash scripts/preflight.sh` — 11 道静态门禁（秒级、不调 Gradle）；`scripts/local-test-pipeline.sh` — 本地 L1–L3 串行全量流水线
- **依赖方向**:`common/` **不得**直接 `import net.minecraft.*` 或 `import net.neoforged.*`(版本敏感代码留在平台模块)

## 分支约定

- `main` — 稳定发布分支
- 功能分支命名:`feat/描述`、`fix/描述`、`docs/描述`、`refactor/描述`
- 所有 PR 应指向 `main`(或活跃开发分支)

## PR 指南

1. **Fork 并创建分支**:从目标分支(如 `main`)创建描述性名称(如 `feat/add-new-box-type`)
2. **保持更改专注**:每个 PR 一个功能或修复
3. **测试更改**:
   - 在修改的模块下运行 `./gradlew :<module>:build` 确保编译成功
   - 用 `./gradlew :<module>:runClient` 进行手动测试
   - 跨平台验证(如改动影响 common)
4. **更新文档**:如更改影响行为:
   - 更新对应 `docs/*.md` 或根目录 `README.md`
   - 更新 JSON schema 文档
5. **提交信息格式**(推荐 Conventional Commits):
   - `feat: add new box type`
   - `fix: resolve key validation issue`
   - `docs: update configuration guide`
   - `refactor: extract ButtonPalette from CsboxScreen`
6. **提交 PR**:附上清晰的更改描述、测试说明、影响的 MC 版本

## 问题报告

在 [GitHub Issues 页面](https://github.com/wikkd/CS2-Box/issues) 报告问题。

报告 bug 时请包含:

- Minecraft 版本(1.21.1 或 26.1.2 / 26.2)
- NeoForge 版本(21.1.248 或 26.1.2.109 / 26.2.0.59)
- 模组版本(`1.0.6` 等)
- 重现步骤
- 预期与实际行为
- 相关日志文件(来自 `.minecraft/logs/latest.log` 或 `runs/client/logs/latest.log`)

功能请求请描述:

- 使用场景
- 如何让用户受益
- 任何现有的替代方案

## 游戏测试框架

CS2-Box 使用 NeoForge 内置的 GameTest 框架。详见 [docs/TESTING.md](./docs/TESTING.md)。

测试应放在:

```
common/src/test/java/      (跨版本测试)
v1_21_1/src/test/java/     (1.21.1 平台特化)
v26_1_2/src/test/java/     (26.1.2 平台特化)
```

运行游戏测试:

```bash
./gradlew gameTestServer
```

## 配置系统

配置文件为 TOML + JSON 双轨:

- `config/csgobox.toml` — 主模组配置(`ModConfigSpec` 持久化)
- `config/csbox/*.json` — 箱子数据定义

添加新配置选项时:

1. 在 common 与各平台模块的 `CsboxConfig.java` 中同步添加字段（common 为默认值唯一来源，见 `CsboxConfigDefaults.java`）
2. 通过 `builder.define*().get()` 内联求值(扁平化访问,不用 `init()` 延迟填充)
3. 在 [docs/CONFIGURATION.md](./docs/CONFIGURATION.md) 中记录
4. `CONFIG` 是 `public static final` —— **不要写 `CONFIG != null` 守卫**

## 宝箱定义 JSON 格式

宝箱定义使用 Mojang 1.21+ DataComponent 系统。修改 `BoxDefinition.java` 时:

1. 用新字段更新 `BoxDefinition` Record
2. 更新 JSON 序列化的 `CODEC`
3. 更新网络传输的 `StreamCodec`
4. 在 GUI 中添加对应字段(如适用)

详细 schema 见 [docs/CONFIGURATION.md §3](./docs/CONFIGURATION.md)。

## Multiloader 开发注意事项

- 修改 `common/` 后需在各平台模块重新构建验证
- GUI 代码改动先在 v1_21_1 落地(legacy `GuiGraphics`),再迁移到 v26_1_2(`GuiGraphicsExtractor` decoupled API)
- v26_1_2 渲染管线变更:用 `nextStratum()` 分层、用 `RenderPipelines.GUI_TEXTURED` 替换静态 `RenderSystem` 调用、用 `Lighting` instance API

## 许可证

为 CS2-Box 贡献代码即表示您同意您的贡献将采用 MIT 许可证。参见 [LICENSE](./LICENSE) 文件了解详情。
