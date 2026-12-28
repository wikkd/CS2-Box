# CS2-Box 代码审查标准与流程

> 本文档定义 CS2-Box 的代码审查（Code Review）标准与流程，目标是把"质量参差不齐"变成"可预期、可审查、可自动化门禁"的常态。
> 审阅者请遵循 **Code Review Expert** 角色：像导师一样评论——每条意见都要**具体、解释为什么、给出可操作建议**，并按优先级标注。

---

## 1. 目的与适用范围

- 统一九个活跃平台（NeoForge `v1_21_1` / `v26_1_2` / `v26_2` + Forge `forge_1_18_2` / `forge_1_20_1` / `forge_26_1_2` / `forge_26_2` + Fabric `fabric_1_21_1` / `fabric_26_1_2`）+ `common` 共享层的改动验收口径。
- 把项目固有风险（跨版本镜像、架构约束、并发权威、渲染状态）变成**显式、可勾选**的审查项，而不是靠个人经验兜底。
- 适用于所有进入 `main` 的 Pull Request，以及发布前的质量门复核。
- 不适用于：已归档（EOL）平台（2026-08-09 移出仓库，见 `AGENTS.md`）；仓库内九个平台全部适用。

---

## 2. 角色与职责

| 角色 | 职责 |
|---|---|
| **Author（作者）** | 提交前完成 §6.1 自查；保证 CI 门禁全绿；在 PR 描述中说明改动范围、影响平台、测试方式；积极回应评论。 |
| **Reviewer（审查者）** | 按本文档清单逐条核对；运行必要的本地验证；给出带优先级的评论；在门禁全绿 + 无未解决 Blocker 时批准。至少 1 名 Reviewer 批准（核心/跨平台改动建议 2 名）。 |
| **Maintainer（维护者）** | 判断是否需要第二审查者；负责合并；对 `CONSTRAINT-001` 与镜像纪律的最终责任；发布前跑 §6.4 质量门。 |

> 审查不是"挑错比赛"。好代码要**当面表扬**（clever solution / clean pattern），待改进点要**教学式**解释，让作者下次做得更好。

---

## 3. 审查优先级体系

每条评论必须标注其一：

| 标记 | 含义 | 合并前要求 |
|---|---|---|
| 🔴 **Blocker（必须改）** | 会破坏编译/运行时/架构约束/数据安全，或绕过平台适配 | **不修不能合并** |
| 🟡 **Suggestion（应当改）** | 正确但存在可靠性/可维护性/性能隐患，或违反项目纪律 | 需讨论并达成共识，建议本轮修 |
| 💭 **Nit（锦上添花）** | 风格、命名、注释等不影响行为的小改进 | 可后续跟进，不强求 |

评论格式见 §8。

---

## 4. CS2-Box 专属审查清单（核心）

> 这部分是 CS2-Box 区别于普通 Java 项目的**关键审查面**。任何一条命中即按规则升级优先级。

### 4.1 架构约束 CONSTRAINT-001 🔴
`common/` **不得** `import net.minecraft.*` 或 `net.neoforged.*`（编译环境无 MC classpath，违反即编译失败）。

- 审查点：
  - 改动是否新增了 `common/` 对 MC/NeoForge 类的引用？若有 → **Blocker**，版本敏感代码必须下沉到平台模块（common 无 MC 依赖，2026-08 已移除 platform 接口层）。
  - 版本敏感代码是否真的下沉到了平台侧？平台专属逻辑是否留在了平台模块、common 只保留纯逻辑与共享资源？
  - 新共享资源（纹理/音效/lang/配方/advancement）是否放在 `common/src/main/resources/`？
- 自动化：Gradle task `:common:checkCommonArchitecture`（`common/build.gradle` 定义，非 scripts/ 目录脚本）已挂载在 `compileJava`。若 CI 的 `common-test` 过了，该项基本可信，但 Review 时仍需**肉眼确认**有没有"为了编译通过把逻辑硬塞进平台、common 却留下隐式依赖"的取巧。

### 4.2 多平台镜像纪律 🔴/🟡
九个平台**不是纯拷贝**，各有 API 适配：NeoForge 侧 `v26_2` 有 decoupled API 适配（`BuiltInRegistries.ITEM.get()` 返回 `Optional`、`spawnAtLocation(ServerLevel,...)`、`lookup()`、`MouseButtonEvent`、`setScreenAndShow`、PIP 渲染器等）；Forge 侧四平台与 NeoForge 分属不同 loader（`SimpleChannel` vs `CustomPayload`），`forge_1_20_1` 更有 Networking / Capability / 渲染三大重写区；`forge_1_18_2` 无 GuiGraphics（GUI 全 PoseStack 重写）；`fabric_1_21_1` 走 Loom intermediary 重映射（`modCompileOnly` 需重映射），`fabric_26_1_2` 为非混淆时代（新 `net.fabricmc.fabric-loom` 1.15.5 无重映射、plain implementation/compileOnly、`release=25` 无 preview）。

- 审查点：
  - 是否用 `v26_1_2` 整文件覆盖了 `v26_2`？→ **Blocker**（`v26_2` 适配会被破坏，历史教训）。
  - 是否用 `v26_1_2` / `forge_26_1_2` 整文件覆盖了其它 Forge / Fabric 模块？→ **Blocker**（同上，Forge 侧以 `forge_26_1_2` 为基准定点合入，`fabric_26_1_2` 以 `v26_1_2` 为基准经 `scripts/port-fabric-2612.py` 机械转换 + 手工适配）。
  - 纯新增无适配差异的文件，是否走 `scripts/mirror.sh new <rel-path>`（`--dry-run` 预演、`--force` 覆盖）？
  - 有适配差异的文件，是否做了**定点合入**（`v26_1_2` → `v26_2` 手工适配），而非整文件覆盖？
  - 改动是否应在九个正式发布平台同步？是否漏改某平台（尤其 `v26_2`、`forge_26_2`、`forge_1_20_1`、`forge_1_18_2`、`fabric_26_1_2` 的 API / 时代适配点）？
  - 涉及平台代码的改动，CI 是否用 **clean 编译**验证（增量缓存会造假象）？
- 参考：`AGENTS.md`「平台模块镜像纪律」节、`scripts/mirror.sh`、`scripts/check-platform-drift.py`（+ `scripts/drift-baseline.json`）。

### 4.3 版本号四同步 🔴
升级版本时 `gradle.properties` 的 `mod_version=` + 各平台 `META-INF/neoforge.mods.toml`（`${mod_version}` 模板变量）+ `CHANGELOG.md` + `README.md` 必须一致。

- 审查点：
  - 是否手动改了 `mods.toml` 的版本字符串？→ **Blocker**，必须保留 `${mod_version}` 模板变量（由 Gradle 注入，手改会过期）。
  - `CHANGELOG.md` / `README.md` 是否补了对应版本条目/提及？
- 自动化：`scripts/check-version.sh`（CI `common-test` 已接线）。PR 若动版本号，确认该检查通过。

### 4.4 AnimRenderOps 跨平台签名漂移 🔴
`utils/AnimRenderOps.java` 每平台一份，是**唯一渲染原语适配点**。当前基准 `v1_21_1` 共 **25 个公开 op**（按 `public static` 方法计，含重载）跨平台签名必须一致：`blitTextured`×3 / `fill` / `fillGradient` / `scissor` / `scissorDisable` / `setBlendNormal` / `flush` / `clearDepth` / `renderBlurredBackground` / `renderItem2D` / `renderItem3D` / `renderItem3DUnclipped` / `supports3D` / `hasPreviewMobInstance` / `clearPreviewMobInstance` / `tickPreviewMobAnimations` / `resetPreviewMobAnimation` / `personPreviewSkin` / `setPersonPreviewSkin` / `personPreviewPlayerUuid` / `personPreviewPlayerName` / `setPersonPreviewPlayer` / `renderPersonHeldPreview`。

- 审查点：
  - 是否改了 `AnimRenderOps`？若改，**漂移门禁覆盖的四平台（`v1_21_1` / `v26_1_2` / `v26_2` / `fabric_26_1_2`）必须同步补同一组 op**，否则漂移检查失败；其余五平台（Forge 四 + `fabric_1_21_1`）按镜像纪律手工同步。
  - 是否新增渲染原语？→ 须四平台同步补（见 `scripts/check-animops-drift.sh` 守护的 25 op 基准清单）。
  - 文件头 `// era: legacy|decoupled` 标注是否正确（1.21.1=legacy，26.x 与 `fabric_26_1_2`=decoupled）？
  - 屏与助手是否**只经门面**调用渲染原语（无残留原始 `draw`/`RenderSystem` 调用）？可用 grep 审计。
- 自动化：`scripts/check-animops-drift.sh`（CI `common-test` 已接线）。

### 4.5 配置同步 🟡
`CsboxConfig`（NeoForge / Forge `ModConfigSpec`；Fabric 薄壳）字段需在所有九个平台 + `common`（`CsboxConfigDefaults` 为默认值唯一来源）同步定义；`builder.define*().get()` 扁平内联求值；`CONFIG` 是 `public static final`，**不得写 `CONFIG != null` 守卫**。服务端权威项（如 `bulkOpenCount`，0=无上限）勿在客户端自行解释。

- 审查点：是否新增/修改配置项但漏改某平台？是否误加了 null 守卫？是否同步更新了 `docs/CONFIGURATION.md`？

### 4.6 TACZ 软依赖守卫 🟡
`v1_21_1` / `forge_1_20_1` 的 TACZ（永恒枪械工坊：零）为 `compileOnly` 软依赖，`fabric_1_21_1` 为 `modCompileOnly`（TaCZ: Refabricated），`forge_1_18_2` 为数据级联动 + 编译期签名桩；运行时经 `ModList.isLoaded("tacz")` / `FabricLoader.isModLoaded("tacz")` 检测，无 TACZ 环境须**静默降级**。同类纪律适用于 Curios（`v1_21_1` / `forge_1_20_1` 的可选饰品依赖）。

- 审查点：TACZ 相关代码是否都包在 `isLoaded("tacz")` 判断内？未装 TACZ 时功能是否干净降级（不报错、不紫黑块）？`AnimRenderOps` / `ItemPreviewStrategies` 等热类是否保持 0 个 `com/tacz` / `top/theillusivec4` 常量池引用（可选模组实现集中在 `TaczPreviewImpl` / `CuriosPreviewImpl`，经中立门面惰性调用）？`scripts/check-hot-class-refs.py` 已把该纪律纳入门禁。

### 4.7 并发与权威 🔴/🟡
开箱链路是**服务端权威 RNG** + 异步线程池 + 主线程 finalize；`PacketCsgoProgress` 用 `ConcurrentHashMap` 与每 100 tick 清理的 `OPEN_BLOCKED_UNTIL_TICK`；批量开箱 `BULK_COMPUTE_POOL` 异步计算、`finalizeBulkOpen` 主线程复核。

- 审查点：
  - 是否信任了客户端发来的数值（如批量开箱 `actualK`、钥匙数量）？→ **Blocker**，必须服务端权威 + 复核。
  - 异步计算窗口内是否有库存/结果数量变化导致 `subList` 越界（历史缺陷，已用 `Math.min(actualK, results.size())` 截断）？
  - `ConcurrentHashMap` 的清理/迭代是否有竞态？
  - 注册时机：动态 item 是否用 `RegisterEvent` deferred supplier（**不要**用 `FMLCommonSetupEvent.enqueueWork`，registry 已 freeze）？
- 安全延伸：服务端绝不信任客户端包；权限命令（如 `/csbox`）是否做 2 级权限检查。

### 4.8 GUI / 动画渲染状态 🟡
legacy 门面内部强制 `SRC_ALPHA` blend；decoupled 走 `RenderPipelines`（自带 blend 状态，`setBlendNormal`/`flush` 空操作）。26.2 无 `Options.hideGui`，HUD 用 `HudVisibility` 包装。

- 审查点：
  - 是否有 `RenderSystem.setShaderColor` / `enableBlend` 等状态未复位导致**渲染泄漏**（关闭屏幕后异常着色）？
  - 26.2 的 HUD 显隐是否走 `HudVisibility.show()/toggle()/isHidden()`，而非直接调用已移除的 `Options.hideGui`？
  - 帧首三连（`setShaderColor(1,1,1,1)`+`enableBlend`+`defaultBlendFunc`）是否已统一收口到门面（不应再散落）？

### 4.9 Forge / Fabric 模块边界 🟡
Forge 四平台（`forge_1_18_2` / `forge_1_20_1` / `forge_26_1_2` / `forge_26_2`）与 Fabric 两平台（`fabric_1_21_1` / `fabric_26_1_2`）均为**正式发布平台**（与 NeoForge 三平台共享同一 `mod_version`，九平台同步发行），**不再是实验平台**。

- 同步链路：`v26_1_2` → `forge_26_1_2`（`scripts/port-forge-2612.py` 机械转换 + 手工适配）→ `forge_26_2`（`scripts/port-forge-262.py`）；`forge_1_20_1` 为向 MC 1.20.1 的回移，以 `forge_26_1_2` 为基准；`forge_1_18_2` 为向 MC 1.18.2 的回移（`scripts/port-forge-1182.py` + 1.20.1/1.21.1 镜像）；`fabric_1_21_1`（`scripts/port-fabric-1211.py`，基准 `v1_21_1`）与 `fabric_26_1_2`（`scripts/port-fabric-2612.py`，基准 `v26_1_2`）走机械转换 + 手工适配。
- 门禁：`scripts/test-forge-2612.sh` / `scripts/test-forge-262.sh`（各 7 项）/ `scripts/test-forge-1201.sh`；九个平台模块均有 `PlatformSmokeTest`。
- 审查点：Forge / Fabric 模块是否被误当「非正式平台」而降低审查标准？CI 矩阵已覆盖九平台（`build.yml`），本地改动仍必须 `clean compileJava` 并跑对应门禁脚本。注意 Forge 四模块**不参与** NeoForge 三平台的镜像纪律（`v26_1_2` → `v26_2`）与 `AnimRenderOps` 漂移门禁，不要用这两项要求它们；`fabric_26_1_2` 参与 `AnimRenderOps` 漂移门禁但不走 NeoForge 镜像链。GameTest 覆盖六平台（`v1_21_1` / `v26_1_2` / `v26_2` / `forge_1_18_2` / `forge_1_20_1` / `fabric_26_1_2`；26.x Forge 上游无注册路径，`fabric_1_21_1` 被 Loom 半重映射阻断）。
- 参考：`AGENTS.md`「forge_26_1_2 同步」「fabric_26_1_2 同步」节、`docs/TESTING-FORGE-2612.md` / `TESTING-FORGE-262.md` / `TESTING-FORGE-1201.md`、`docs/PORTING-fabric.md` / `docs/PORTING-forge-1182.md`。

### 4.10 专用服务器 dist 安全（入口类客户端类型隔离）🔴
平台入口类 `CsgoBox`（`EVENT_BUS.register(this)` 或生命周期反射的扫描对象）**编译产物常量池不得引用任何 `net.minecraft.client` 类型**——专用服务器上 NeoForge 的 `RuntimeDistCleaner` 会直接抛 `Attempted to load class ... for invalid dist DEDICATED_SERVER`（2.0.1 线上事故：Cloth Config 注册 lambda 虽包在 `Dist.CLIENT` 守卫内，但 javac 把它编进主类合成方法，事件总线反射解析方法签名时加载了 `Screen`，issue #2）。

- 门禁：七平台（NeoForge 三 + Forge 四）`checkDistSafety` Gradle 任务（挂 `check`，随 `compileJava` 产物扫描），命中即失败并提示 `config/ClothConfigHook` 持有类模式；`fabric_1_21_1` / `fabric_26_1_2` 经 `fabric.mod.json` entrypoint 结构天然隔离，无此任务（本地流水线与 CI 均对 fabric_ 前缀跳过该任务）。
- 审查点：
  - 客户端类型引用（Screen、IConfigScreenFactory、ConfigScreenFactory 等）是否都收敛在「专用服务器永不加载」的类里：`Dist.CLIENT` 嵌套类（`ClientModEvents`）或 `config/ClothConfigHook` 这类持有类？
  - **dist 守卫只防执行、防不住签名扫描**——新增注册逻辑不要把客户端 lambda 写进入口主类，哪怕外面套了 `if (dist == CLIENT)`。
  - NeoForge 三平台 `EVENT_BUS.register(this)` 会反射扫主类全部方法；Forge 四平台勿在主类新引入该调用（会开始扫描含 Cloth 潜伏引用的类）。

---

## 5. 通用代码质量审查清单

在 §4 专属项之外，按五维审视（不限于风格）：

### 正确性
- 边界条件（空集合 / 越界 / null / 除零 / 负数）是否处理？
- 逻辑分支是否覆盖所有 `Optional`、枚举、状态机路径？
- JSON schema（`BoxDefinition` / 动态 box item）变更是否同步更新 `CODEC` + `StreamCodec` + GUI，并有 schema 校验测试（`BoxJsonSchemaValidatorTest`）覆盖？

### 安全
- 客户端包是否做了输入校验与权限检查（勿信任客户端）？
- 命令参数、NBT/DataComponent 解析是否有注入/崩溃风险（畸形 JSON 不应导致服务端崩溃）？
- RNG 是否服务端权威，客户端无法操纵开箱结果？

### 可维护性
- 命名是否清晰、无歧义？方法是否过长（>60 行考虑拆分）？
- 是否消除了重复（抽公共助手 / 走 `AnimRenderOps` 门面）？
- 公共 API / 平台接口是否补 Javadoc？
- `Record` 用于不可变数据结构、`Codec`/`StreamCodec` 用于序列化（见 `CONTRIBUTING.md` 代码规范）？

### 性能
- 是否存在 N+1（如逐物品重复解析 JSON）？是否复用 `BoxJsonLoader` 的 SHA-256 内容指纹缓存？
- 启动/加载是否阻塞主线程（配置/资源扫描应保持轻量，勿在主线程做重 IO）？
- 渲染热路径是否避免不必要分配 / 状态切换？

### 测试
- 改动核心逻辑是否补/改了 `common` 的 JUnit 5 测试（`BoxJsonSchemaValidatorTest` 等）？
- 平台层变更是否有对应平台的 `PlatformSmokeTest` 级别覆盖（九平台均有）？
- 涉及方块/物品交互的行为是否补/跑了对应平台的 GameTest（六平台套件，见 `docs/TESTING.md` §3.3）？
- 跨版本/运行时行为是否在 PR 描述中说明手动测试（参考 `docs/RUNTIME-UI-TESTING.md`、`TESTING.md`）？

---

## 6. 审查流程

### 6.1 作者提交前自查（Author Checklist）
- [ ] 改动聚焦单一功能/修复，PR 描述清晰（影响平台、测试方式）。
- [ ] `common/` 无 `net.minecraft.*` / `net.neoforged.*` 引用（§4.1）。
- [ ] 跨平台改动已在 **九个平台**同步（纯新增走 `mirror.sh`，适配差异走定点合入，未整文件覆盖 `v26_2` / `forge_*` / `fabric_*`）（§4.2）。
- [ ] 若动版本号：四处同步 + `mods.toml` 保留 `${mod_version}`（§4.3）。
- [ ] 若动 `AnimRenderOps`：漂移门禁覆盖的四平台（`v1_21_1` / `v26_1_2` / `v26_2` / `fabric_26_1_2`）签名一致、其余五平台按镜像纪律同步、era 头正确（§4.4）。
- [ ] 配置项九平台 + common 同步，`CONFIG` 无 null 守卫（§4.5）。
- [ ] TACZ / Curios 可选依赖代码包在加载门内，热类零可选模组类型引用（§4.6）。
- [ ] 已运行 `bash scripts/preflight.sh`（默认 11 道静态门禁，不调 Gradle；改 common/平台代码再跑 `--with-gradle`）。
- [ ] 不信任客户端数值，服务端权威 + 复核（§4.7）。
- [ ] 渲染状态无泄漏，26.2 HUD 走 `HudVisibility`（§4.8）。
- [ ] 相关文档（`CHANGELOG` / `CONFIGURATION` / `README` / `docs/*`）已更新。
- [ ] 提交信息遵循 Conventional Commits（`feat:`/`fix:`/`docs:`/`refactor:`）。

### 6.2 提交 PR
使用 `.github/PULL_REQUEST_TEMPLATE.md`，在描述中勾选上述自查项、填写「改动说明 / 影响平台 / 测试说明 / 截图或日志」。PR 指向 `main` 或活跃开发分支。

### 6.3 审查进行中（Reviewer Steps）
1. 先读 PR 描述，明确改动意图与范围。
2. 对照 §4 专属清单逐条核对（这是 CS2-Box 的「必查项」）。
3. 读变更 diff，关注 §5 五维。
4. **本地验证（必要时）**：
   - `bash scripts/preflight.sh`（默认 11 道静态门禁，秒级不调 Gradle）/ `bash scripts/preflight.sh --with-gradle`（追加 `:common:test` + `:common:checkCommonArchitecture`）——版本同步、AnimRenderOps 漂移、平台镜像漂移、热类引用、语言键、时代副本、物品定义等。
   - `./gradlew :common:test` —— common 单元测试（60 个测试类 / 574 用例，JUnit 5）。
   - `./gradlew :<module>:clean compileJava -Pactive_versions=<v>` —— 跨平台改动**务必 clean 编译**确认（防止增量缓存假象）。
   - `./gradlew :<module>:gameTestServer -Pactive_versions=<v>` —— 涉及方块/物品交互的行为（六平台 GameTest 套件）。
5. 意图不清时**先问**而非直接判错（见 §8 示例）。
6. 用 §3 优先级标注每条意见，给出 why + 建议。一轮给完整反馈，不拖轮次 drip-feed。

### 6.4 合并门禁（必须全绿）
**CI（分支保护共 17 个必需 check，清单见 `docs/CI-PROTECTION.md`）**：
- `build.yml` → `build` job（九平台矩阵 9 行）：`compileJava` + `PlatformSmokeTest`（`v1_21_1` / `forge_1_20_1` / `fabric_1_21_1` 由前置步骤下载 TACZ / Create / Curios 等 compileOnly 依赖；`forge_1_18_2` 的 TACZ 签名桩在构建内编译）+ `checkDistSafety`（Fabric 两平台跳过）+ assemble（`fabric_1_21_1` 用 `remapJar`，其余用 `jar`）+ `check-jar-contents.py --strict --require-all` + `check-hot-class-refs.py --bytecode-only` + 上传产物。
- `build.yml` → `common-test` job（11 步）：`check-version.sh` → `check-animops-drift.sh` → `check-platform-drift.py --baseline scripts/drift-baseline.json` → `:common:checkCommonArchitecture` → `check-ids.py` → `check-gates-selftest.py` → `check-hot-class-refs.py --source-only` → `check-lang-parity.py` → `check-era-resources.py` → `check-item-definitions.py` → `:common:test`。
- `gametest.yml` → 六平台 GameTest（`1.21.1` / `26.1.2` / `26.2` / `forge-1.18.2` / `forge-1.20.1` / `fabric-26.1.2`）。
- `pr-checks.yml` → `PR description check`。

**人工发布门**（发布前，见 `docs/RELEASE.md` §3）：九平台 clean 编译 + common 单测（574 用例）+ 六平台 GameTest（12/15/13+vanilla）+ 运行时回归（开箱动画/批量开箱/磨损耐久/成就/命令/动态 item/GUI 像素断言/终端机四区与交互/库存存储组件/石斧级采集等）。

> 合并硬条件：**CI 全绿 + 无未解决 🔴 Blocker + 至少 1 名 Reviewer 批准**。

### 6.5 合并与归档
-  squash 或 rebase 合并到目标分支（保持线性历史）。
- 若涉及版本号变更，确认 `CHANGELOG.md` 已落「未发布」或对应版本段。
- 跨平台/架构类 PR 合并后，建议跑一次 §6.4 人工门确认无回归。

---

## 7. 自动化门禁一览（可直接引用）

| 检查 | 命令 / 文件 | 守护的约束 | 接入 CI |
|---|---|---|---|
| 架构约束 | `./gradlew :common:checkCommonArchitecture` | §4.1 CONSTRAINT-001 | `common-test` |
| 版本同步 | `scripts/check-version.sh` | §4.3 | `common-test` |
| AnimRenderOps 漂移 | `scripts/check-animops-drift.sh` | §4.4（四平台 / 25 op 基准） | `common-test` |
| 平台镜像漂移 | `scripts/check-platform-drift.py --baseline scripts/drift-baseline.json` | §4.2 | `common-test` |
| 门禁自测 | `scripts/check-gates-selftest.py` | 每道静态门禁的坏夹具必须失败 | `common-test` |
| 热类可选模组引用 | `scripts/check-hot-class-refs.py`（`--source-only` / `--bytecode-only`） | §4.6 类加载隔离 | `common-test` + `build`（assemble 后字节码） |
| 语言键/时代副本/物品定义/id 审计 | `check-lang-parity.py` / `check-era-resources.py` / `check-item-definitions.py` / `check-ids.py` | 资源与配置一致性 | `common-test` |
| common 单测 | `./gradlew :common:test` | §5 测试/正确性（60 测试类 / 574 用例） | `common-test` + `build`（矩阵各平台 `PlatformSmokeTest`） |
| 九平台编译+打包 | `./gradlew :<m>:clean compileJava jar -Pactive_versions=<v>` | §4.2 | `build`（矩阵 9 行 + 产物门禁） |
| 集成测试 | `./gradlew :<module>:gameTestServer -Pactive_versions=<v>` | §5 正确性 | `gametest.yml`（六平台） |
| 本地静态门禁一键入口 | `bash scripts/preflight.sh` | L1 收口（11 道，不调 Gradle） | 本地（CI 拆分为 `common-test` 各步） |

> 分支保护下的 17 个必需 check 已在 GitHub 配置，清单与设置方法见 `docs/CI-PROTECTION.md`；本地一键 L1/L2/L3 入口为 `scripts/local-test-pipeline.sh`。

---

## 8. 审查评论格式（含 CS2-Box 示例）

```
🔴 **架构约束：common 引用了 MC 类**
文件 common/box/BoxRegistry.java:42
import net.minecraft.world.item.Item;  ← 违反 CONSTRAINT-001。

**Why:** common 编译环境无 MC classpath，CI 的 checkCommonArchitecture 会失败，且破坏「平台→common」依赖方向。

**Suggestion:** 把 Item 类型下沉到平台模块的注册代码；common 侧不引入任何 MC 类型（2026-08 已移除 platform 接口层，版本敏感代码一律下沉平台模块）。
```

```
🟡 **镜像纪律：v26_2 漏改适配点**
文件 v26_2/.../gui/CsboxScreen.java
此处直接复用了 v26_1_2 的 spawnAtLocation 旧签名，但 26.2 的 API 返回 Optional。

**Why:** 26.2 是 decoupled 适配平台，整文件复制会触发编译错误/运行时 NPE。
**Suggestion:** 用定点合入把 v26_1_2 的改动手工适配到 v26_2（lookup()/Optional 处理），不要整文件覆盖。
```

```
💭 **Nit：方法名可更表意**
PacketCsgoProgress.java:88 `tickOpenBlockMap` —— 考虑 `cleanupExpiredOpenBlocks` 更贴合「每 100 tick 清理」语义。
```

```
❓ **澄清（先问再判）**
BoxDefaults.upgradeLegacyTerminalConfig 会改写用户已有的 terminal.json——这次改动是否覆盖玩家自定义配置的场景？确认不会误伤，再决定优先级。
```

---

## 9. 常见反模式速查（Review 时一票告警）

| 反模式 | 为何危险 | 对应章节 |
|---|---|---|
| `common/` import `net.minecraft.*` | 编译失败 + 破坏分层 | §4.1 |
| 用 `v26_1_2` 整文件覆盖 `v26_2` | 破坏 26.2 适配 | §4.2 |
| 手改 `mods.toml` 版本字符串 | 版本过期不一致 | §4.3 |
| 改 `AnimRenderOps` 只改一个平台 | 漂移检查失败、运行时缺 op | §4.4 |
| `CONFIG != null` 守卫 | 违背 `public static final` 设计 | §4.5 |
| 信任客户端发来的开箱数量 | 作弊 / 越界崩溃 | §4.7 |
| 渲染后不复位 `RenderSystem` 状态 | 屏幕关闭后异常着色泄漏 | §4.8 |
| 热类直接持有 TACZ / Curios 可选模组类型 | 未装模组时类验证期 `NoClassDefFoundError` | §4.6 |
| 石斧级方块漏 `requiresCorrectToolForDrops` 或双标签 | 挖掉不掉落 / 空手可破坏 | §5 正确性 |
| 阻塞主线程做下载/解析 | 启动卡顿 | §5 性能 |

---

## 10. 参考文件
- `AGENTS.md` —— 规则本体：并发守则、架构约束、镜像纪律、版本铁律、发布铁律。
- `docs/AGENT-KNOWLEDGE/` —— 平台模块档案、关键文件契约、镜像矩阵、配方与测试须知。
- `CONTRIBUTING.md` —— 代码规范、分支/PR 约定、配置系统、宝箱 JSON。
- `docs/RELEASE.md` —— 版本四同步、质量门与发布流程。
- `docs/TESTING.md` / `docs/TESTING-PIPELINE.md` / `docs/RUNTIME-UI-TESTING.md` —— 测试实操、测试分层（L1–L5）与运行时回归清单。
- `docs/CI-PROTECTION.md` —— 分支保护 17 个必需 check 清单。
- `scripts/preflight.sh` / `scripts/local-test-pipeline.sh` —— 本地静态门禁与 L1–L3 串行流水线入口。
- `scripts/check-version.sh` / `scripts/check-animops-drift.sh` / `scripts/check-platform-drift.py` / `scripts/mirror.sh` —— 自动化守护脚本。
- `.github/workflows/build.yml` / `gametest.yml` / `pr-checks.yml` —— CI 矩阵、六平台 GameTest 与 PR 描述检查。
- `.github/PULL_REQUEST_TEMPLATE.md` —— PR 提交时落地的自查模板。
