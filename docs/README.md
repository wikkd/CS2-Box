# docs/ — 文档索引

> 按「玩家 → 配置 → 开发 → 测试 → 兼容 → 设计」分层。agent 协作守则与构建命令在仓库根
> `AGENTS.md`；版本历史在根 `CHANGELOG.md`；已废弃文档见 [archive/](archive/README.md)
> （归档规则同页）。文档默认纯文本排版，不用 emoji。

## 玩家文档

| 文档 | 内容 |
|---|---|
| [PLAYER-INTRO.md](PLAYER-INTRO.md) | 面向玩家的模组介绍与玩法说明 |
| [PLAYER-CHANGELOG-2.0.4.md](PLAYER-CHANGELOG-2.0.4.md) | 玩家向 2.0.4 更新说明（对外文案以此为准；更早版本已归档） |
| [GETTING-STARTED.md](GETTING-STARTED.md) | 完整安装与首次运行步骤 |
| [mcmod-intro.md](mcmod-intro.md) | MC 百科介绍页文案源 |

## 配置与数据

| 文档 | 内容 |
|---|---|
| [CONFIGURATION.md](CONFIGURATION.md) | TOML / JSON 配置参考（全字段） |
| [STRUCTURE-LOOT.md](STRUCTURE-LOOT.md) | 结构战利品表注入约定（RP-04 形态 C：数据包覆盖 + 时代矩阵 + 模板） |
| [box-schema/](box-schema/) | 箱子与价格表 JSON Schema（IDE 补全 + box-editor 内嵌） |
| [examples/](examples/) | 箱子配置示例 |
| [tutorials/](tutorials/) | 在线教程（`/csbox help` 可点击链接打开；v2.0.4 起包内不再内置）。文件名带版本号仅为归档习惯（现含 v1.0.6 ~ v2.0.3 历史版本），最新版 = `_tutorial_v2.0.3*.md` |

## 开发流程

| 文档 | 内容 |
|---|---|
| [DEVELOPMENT.md](DEVELOPMENT.md) | 开发环境搭建与日常流程 |
| [RELEASE.md](RELEASE.md) | 发布流程与质量门 |
| [CODE-REVIEW.md](CODE-REVIEW.md) | 代码审查标准与流程 |
| [CI-PROTECTION.md](CI-PROTECTION.md) | 分支保护与 CI 配置 |
| [ROADMAP.md](ROADMAP.md) | 路线图（RP 项与已归档方向的现状说明） |

## 架构 / 平台与移植

| 文档 | 内容 |
|---|---|
| [ARCHITECTURE.md](ARCHITECTURE.md) | 架构总览与下沉（common / mcshared）模式 |
| [PLATFORM-APIS.md](PLATFORM-APIS.md) | 各平台 loader API 差异速查 |
| [PORTING-fabric.md](PORTING-fabric.md) | Fabric 平台移植与 dev 环境限制 |
| [PORTING-forge-1182.md](PORTING-forge-1182.md) | Forge 1.18.2 平台移植 |
| [TESTING-FORGE-1201.md](TESTING-FORGE-1201.md) / [TESTING-FORGE-2612.md](TESTING-FORGE-2612.md) / [TESTING-FORGE-262.md](TESTING-FORGE-262.md) | Forge 三线的测试流程 |

## 测试与质量

| 文档 | 内容 |
|---|---|
| [TESTING.md](TESTING.md) | 测试总览 |
| [TESTING-PIPELINE.md](TESTING-PIPELINE.md) | 测试分层（L1–L5）与 GameTest 编写须知 |
| [RUNTIME-UI-TESTING.md](RUNTIME-UI-TESTING.md) | 运行时 UI 回归清单 |
| [LIVECHECK.md](LIVECHECK.md) | 真实客户端 `D:\minceraft` + 专用服务端 LiveCheck（随机联动模组排列、收包/同步） |
| [LIVECHECK-REPORT.md](LIVECHECK-REPORT.md) | LiveCheck 首轮结果（2026-12-23，83 PASS / 0 FAIL / 1 WARN） |
| [LIVECHECK-ALL-VERSIONS.md](LIVECHECK-ALL-VERSIONS.md) | 九平台 LiveCheck 全版本回归记录 |
| [TEST-REPORT-2.1.1.md](TEST-REPORT-2.1.1.md) | 2.1.1 发布前测试报告历史快照（2026-12-23，571 用例） |
| [TEST-HELPER-MOD-SPEC.md](TEST-HELPER-MOD-SPEC.md) | TestHelper dev 模组（全输入日志） |

## 兼容与公开 API

| 文档 | 内容 |
|---|---|
| [PREVIEW-API.md](PREVIEW-API.md) | 预览适配接口（JSON 声明层 + 代码 SPI） |
| [INSPECT-AUDIO-API.md](INSPECT-AUDIO-API.md) | 检视音频接口 |
| [KUBEJS-EVENTS.md](KUBEJS-EVENTS.md) | KubeJS 事件（BoxOpenedEvent 等） |
| [CREATE-COMPAT.md](CREATE-COMPAT.md) | Create / 自动化联动 |
| [BIOME-INTEGRATION.md](BIOME-INTEGRATION.md) | 军火商小屋群系生成接入 |
| [SHADER-COMPAT.md](SHADER-COMPAT.md) | Shader 模组兼容（Iris/Oculus 降级） |
| [MODERN-UI-COMPAT.md](MODERN-UI-COMPAT.md) | Modern UI 软兼容 |

## 设计 RFC（待评审）

| 文档 | 内容 |
|---|---|
| [DESIGN-rarity-mapping.md](DESIGN-rarity-mapping.md) | 稀有度映射协议 RFC（草案） |
| [DESIGN-terminal-protocol.md](DESIGN-terminal-protocol.md) | 终端机谈判通用化设计（草案） |

## 内部规格

| 文档 | 内容 |
|---|---|
| [TERMINAL-LAYOUT-SPEC.md](TERMINAL-LAYOUT-SPEC.md) | 终端机排版对照规范（单一事实源） |

## 历史快照

[player-changelogs/](archive/player-changelogs/)（2.0.3 及更早玩家更新说明）、
[archive/](archive/README.md)（废弃设计 / 报告 / 旧计划索引）。

## Agent 知识库（自 AGENTS.md 迁出 · 2026-11-29）

| 文件 | 内容 |
|---|---|
| [AGENT-KNOWLEDGE/KEY-FILES.md](AGENT-KNOWLEDGE/KEY-FILES.md) | 关键文件行为契约、预览/检视管线硬知识、历史教训 |
| [AGENT-KNOWLEDGE/PLATFORM-MODULES.md](AGENT-KNOWLEDGE/PLATFORM-MODULES.md) | 九平台模块档案（依赖 / dev 环境 / 已知坑） |
| [AGENT-KNOWLEDGE/PLATFORM-MATRIX.md](AGENT-KNOWLEDGE/PLATFORM-MATRIX.md) | 平台 Java 文件差异矩阵 + 新平台矩阵 |
| [AGENT-KNOWLEDGE/RECIPE-AND-TESTING.md](AGENT-KNOWLEDGE/RECIPE-AND-TESTING.md) | 配方时代副本规则 + 测试矩阵 / GameTest 须知 |
