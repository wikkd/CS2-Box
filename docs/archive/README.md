# docs/archive — 废弃文档归档

> 本目录集中存放**已废弃 / 历史快照**文档。归档文件**不再随项目更新**，仅作历史参考；权威信息一律以
> `README.md`、`CHANGELOG.md` 与 `docs/` 下的活跃文档为准。

## 归档规则（新增归档时遵守）

1. **只归档已确认废弃的内容**：头部已明确声明「已归档 / 历史快照 / 不再维护」、
   功能已被取代、或版本已过时且无活跃引用。
2. **不要归档用户在途工作**：git 状态为 M / A / ?? 的文件（正在修改或新增）一律不动。
3. 归档时使用 `git mv`（保留历史），并在文件顶部补统一横幅：
   `> ⚠️ 已归档（历史快照 · <日期>）：原位于 <原路径>，已移入 docs/archive/。……`
4. 归档后**修正所有活跃文档中的链接**（指向 `docs/archive/`），并更新本索引。
5. 本目录内文件不予更新；如需引用其内容，复制进新文档并注明出处。

## 归档清单

| 文件 | 原位置 | 归档日期 | 内容/替代 |
|---|---|---|---|
| `REPORT-TERMINAL-DECOUPLING.md` | `docs/` | 2026-09-13 | 终端机解耦实现报告（2026-08） |
| `PLAYER-CHANGELOG-FORGE-1.0.6.md` | `docs/` | 2026-09-13 | Forge 1.0.6 玩家更新日志（历史版本） |
| `port-26.1.2.md` | `docs/` | 2026-09-13 | 1.21.1 → 26.1.2 移植说明（单次移植记录） |
| `update-1.0.4.md` | `docs/` | 2026-09-13 | v1.0.4 更新说明（历史版本） |
| `update-1.0.5.md` | `docs/` | 2026-09-13 | v1.0.5 更新说明（历史版本） |
| `CS2-Box-技术栈全景分析.md` | `docs/tech-analysis/` | 2026-09-13 | 技术栈全景分析快照 |
| `TACZ-NBT-适配调研.md` | `docs/tech-analysis/` | 2026-09-13 | TACZ NBT 适配调研（根因分析） |
| `对接网页开发师文档.md` | `docs/tech-analysis/` | 2026-09-13 | wiki-site 前端对接文档（wiki/ 已清理） |
| `MANUAL-TEST-CHECKLIST-FORGE-2612.md` | `docs/` | 此前 | Forge 26.1.2 手动测试清单快照 |
| `MANUAL-TESTING-v1.0.5.md` | `docs/` | 此前 | v1.0.5 手动测试用例快照 |
| `TEST-REPORT-FORGE-2612-2026-08-11.md` | `docs/` | 此前 | Forge 26.1.2 测试报告快照 |
| `terminal-ui-design.md` | `docs/` | 2026-10-30 | 终端机功能区设计报告（UI 已实现并迭代至 v2.4，演进见 CHANGELOG） |
| `OPTIMIZATIONS.md` | `docs/` | 2026-10-30 | 2026-08 底层优化交付总结（成果权威记录见 CHANGELOG） |
| `SIZE-SLIM.md` | `docs/` | 2026-10-30 | 1.0.6 时代包体积瘦身探索报告 |
| `2026-09-13-随机抽奖算法审查与修复报告.md` | `docs/tech-analysis/` | 2026-10-30 | 抽奖/保底算法审查修复报告（修复已并入 OddsCalculator / PityTracker） |
| `优化与死代码审计-2026-08-13.md` | `docs/tech-analysis/` | 2026-10-30 | 体积/内存优化审计与死代码扫描报告 |
| `EMI与信息显示模组调研.md` | `docs/tech-analysis/` | 2026-10-30 | EMI 与信息显示模组生态调研（现接入现状见 AGENTS.md 差异矩阵） |
| `player-changelogs/`（6 个文件） | `docs/` | 2026-11-29 | 2.0.3 及更早的玩家向更新说明 + 2.0.4 早期草稿（`CHANGELOG-2.0.4-player-draft.md`）；现行玩家说明 = `docs/PLAYER-CHANGELOG-2.0.4.md` |
| `DESIGN-jade-wthit-integration.md` | `docs/` | 2026-11-29 | Jade/WTHIT 集成设计（已全平台落地，README 索引行同步移除） |
| `reports/`（2 个文件） | `docs/reports/` | 2026-11-29 | 文档体系总结报告 docx + box-editor 审计 html（历史产物） |


## 归档子目录

### `superpowers/`（历史计划/规格快照，2026-09 归档）

| 子目录 | 内容 | 说明 |
|---|---|---|
| `plans/`（9 篇） | 2026-08 实施的各项功能计划 | 均已实现，CHANGELOG.md 为权威记录 |
| `specs/`（15 篇） | 对应设计规格 | 同上 |
| `archived/`（2 篇） | 已废弃方向的实施计划 | 顶部横幅注明原位置 |
| `sdd-2026-08/`（19 个文件） | SDD 工作流过程档案（进度账本 / 终审修复报告 / task brief ×8 / report ×8） | 原为根目录未跟踪的 `.superpowers/sdd/`；31 份机器生成的 review diff 包已丢弃（可由 git 历史重建），详见其 `README.md` |

> 军械库整合包 v2 的两篇规格（`2026-08-12-军械库整合包-design.md` / `2026-09-12-军械库整合包-forge-1.20.1-pve-main-spec.md`）原在 `docs/superpowers/specs/` 随开发线更新；RP-11 于 2026-12-09 被维护者永久砍掉后，随 `specs/` 一并归档。

### `agent-tools/`（本地工具状态快照，2026-09 归档）

| 目录 | 内容 | 说明 |
|---|---|---|
| `.planning/`（44 个文件） | 历史规划/审计/情报快照 | 均为历史产物，不再作为工作目录 |
| `.opencode/`（1 个文件） | opencode 计划快照 | 工具本地运行时文件（node_modules 等）已移回根目录 `.opencode/` |

> 这些是 agent 工具的本地工作态（历史规划仓库），归档后不再被工具读写；`.gitignore` 已锚定根目录，
> 再次生成的 `.planning/` / `.opencode/` 不再入库。归档内容内部相对路径可能失效，仅作历史参考。
