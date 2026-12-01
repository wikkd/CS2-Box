# 配方与测试档案（自 AGENTS.md 迁出 · 2026-11-29）

## 配方

`common/src/main/resources/data/csgobox/recipe/`（单数 `recipe`）。`csgo_key3` 仅锻造台（`smithing_transform`）。**v2.1.1 新增 `trade_up.json`（RP-01 Trade Up，特殊配方 `csgobox:trade_up`）**：六文件时代副本其中 `forge_1_20_1` / `forge_1_18_2` 的 `recipes/trade_up.json`（1.20.1 带 `category`，1.18.2 无）；序列化器由各平台 `crafting/ModRecipes` 注册，四代 API 差异见 KEY-FILES.md「v2.1.1 批次新增面」。
**时代注意（2026-11-06 修复）**：单数目录是 1.21（24w21a）布局——`forge_1_20_1` / `forge_1_18_2` 只读复数名，靠各平台 `recipes/` / `advancements/` / `loot_tables/`（1.20.1 另有 `structures/`）时代映射副本生效（字段翻译：`icon/result` 的 `"id"`→`"item"`、`ItemPredicate.items` 裸字符串→数组；1.18.2 的 `csgo_key3_smithing` 用旧 `minecraft:smithing`，无 template 项），两平台 `processResources` 同时排除死单数目录；common 继续单源，改共享配方后必须同步重生成两平台副本。1.18.2 无 `netherite_upgrade_smithing_template` 物品。

## 测试

- `common` 有 JUnit 5（2026-11-27 核对：44 个测试类 / 426 用例，其中 `BoxJsonSchemaValidatorTest` 54 用例；新增 `AdvancementResourcesTest`（成就树/触发 id/父链/双语键）、`VillagerPricingConfigTest`（军火商价格配置）与终端 3 小时边界/坏箱子诊断用例）：`./gradlew :common:test`（CI 独立 `common-test` job 跑一次，不再随各平台矩阵重复执行）
- `common` 架构约束检查由 `:common:checkCommonArchitecture` 自动挂载在编译上（见「架构约束」节）
- AnimRenderOps 跨平台签名漂移检查：`scripts/check-animops-drift.sh`（3 平台，CI 已接线，本地改门面后必跑）
- 平台层最小测试：**八平台均有 `PlatformSmokeTest`**（JUnit 5，验证入口类可加载，不初始化 MC 运行时；`v1_21_1` / `v26_2` 于 2026-10-25 补齐——此前文档声称 v26_2 有而实际缺失）：`./gradlew :<module>:test -Pactive_versions=<v>`
- **GameTest 集成测试（2026-11-07 起六平台有真实用例；2026-11-27 扩到 11 用例）**：`<module>/src/main/java/…/gametest/CsgoBoxGameTests.java`，同一套 11 用例（6 条主链：config→registry 加载、单开 E2E 发放/消耗/防连点、缺钥匙拒开、first_open 保底、max_per_player、terminal 拒绝；扩展 5 条：终端机 3 小时超时→destroyed uid、坏箱子 JSON→带行号 LoadError 且不拖垮注册表、`/csbox` 指令树全量+help/validate 可执行、item-spec count 区间与 NBT/`custom_data` 解析、`PacketSyncBoxDefinitions` 全注册表 wire 往返——`ofAll()` 服务端编码→客户端解码逐定义 record 相等+报价上限保真，广播触发归 L4 双客户端）跑在 v1_21_1 / v26_1_2 / v26_2 / forge_1_18_2 / forge_1_20_1（headless 命令统一 `./gradlew :<module>:gameTestServer -Pactive_versions=<v>`，forge 两平台为别名→`runGameTestServer`；exit 码=失败用例数，CI `gametest.yml` 五平台门禁）。注册机制分三代：NeoForge 21.1 / Forge legacy 用 `@GameTestHolder` 注解；**NeoForge 26.x 无注解扫描**——`RegisterGameTestsEvent` 事件（userdev run 模板自动带 `neoforge.enableGameTest=true`）+ TEST_FUNCTION 注册表（`RegisterEvent`）+ 每用例独立 environment（= batch）；fabric 走 `fabric-gametest` entrypoint（fabric-api）+ 复用 `EMPTY_STRUCTURE`。模板 `.nbt` 分时代：1.18.2/1.20.1 复数 `structures/`（2975/3465），1.21.1/26.x 单数 `structure/`（3955/4790/4903），DataVersion 只能升不能降。**forge_26_1_2/forge_26_2 无覆盖**（上游 26.x 无注册路径：`gatherTests` 无调用方、无事件）；**fabric_1_21_1 套件已就位但 dev run 被上游阻断**（Loom officialMojangMappings 半重映射崩 server.LanguageMixin，与 runServer 同因，见 PORTING-fabric.md）——均见 TESTING-PIPELINE.md。26.x 总数显示 12：vanilla 数据包自带 1 个 always_pass 示例用例。开箱执行器接缝：packet 族 `BoxOpenExecutor.execute`；NeoForge 26.x `OpenService.openSingle`（行为保持提取）。**编写须知**（gzip 模板/DataVersion/mock 玩家三代差异/fixture 定价/独立 batch/1.18.2 无 assertTrue/26.x CompoundTag getInt 返回 Optional/**ItemStack 与 PityPolicy 全时代无 equals——断言走套件内 `definitionsEqual` 显式比较器，勿用 record equals**）见 `docs/TESTING-PIPELINE.md` §L3；测试流程分层（L1 单测 → L5 渠道 soak）总览同文档
- 其余平台暂无自动化测试；运行时回归清单见 `docs/RELEASE.md` 质量门
- **代码审查标准与流程见 `docs/CODE-REVIEW.md`**（专属审查清单：CONSTRAINT-001 / 镜像纪律 / 版本四同步 / AnimRenderOps 漂移 / 并发权威等）；PR 描述模板 `.github/PULL_REQUEST_TEMPLATE.md` 由 CI `pr-checks.yml` 校验；GameTest 集成测试 CI 见 `gametest.yml`；分支保护设置见 `docs/CI-PROTECTION.md`

