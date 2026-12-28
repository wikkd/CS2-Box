# Release Process

> 适用于 2.0.3+ 的九平台发布流程（NeoForge 3 + Forge 4 + Fabric 2，共享同一 `mod_version`；`fabric_1_21_1` / `forge_1_18_2` 已随 2.0.4 首发，`fabric_26_1_2` 已随 2.1.1 首发）。版本矩阵见 `gradle.properties` 的 `active_versions`。

## 1. 版本号同步（四处在升级时必须一致）

| 文件 | 位置 |
|---|---|
| `gradle.properties` | `mod_version=` |
| 各平台 `src/main/resources/META-INF/neoforge.mods.toml`（forge_26_1_2 为 `META-INF/mods.toml`） | `version="${mod_version}"`（模板变量，无需手改） |
| `CHANGELOG.md` | 新版本条目 |
| `README.md` | 版本提及 |

`neoforge.mods.toml` 通过模板变量 `${mod_version}` 从 Gradle 注入，**不要**手动改版本字符串。

## 2. 构建矩阵

NeoGradle userdev 无法在同一次 Gradle 调用中并行加载多个 MC 版本（IDEA 扩展冲突，历史限制），因此**每次 Gradle 调用只构建一个版本**：

```bash
# 9 个平台逐个打包（NeoGradle/ForgeGradle/Loom 每次只能构建一个版本）
for v in 1.21.1 26.1.2 26.2 forge-26.1.2 forge-26.2 forge-1.20.1 forge-1.18.2 fabric-1.21.1 fabric-26.1.2; do
  case $v in
    1.21.1)         ./gradlew :v1_21_1:jar -Pactive_versions=$v ;;
    26.1.2)         ./gradlew :v26_1_2:jar -Pactive_versions=$v ;;
    26.2)           ./gradlew :v26_2:jar -Pactive_versions=$v ;;
    forge-26.1.2)   ./gradlew :forge_26_1_2:jar -Pactive_versions=$v ;;
    forge-26.2)     ./gradlew :forge_26_2:jar -Pactive_versions=$v ;;
    forge-1.20.1)   ./gradlew :forge_1_20_1:renameJar -Pactive_versions=$v ;;  # renameJar 依赖 jar；产物为 -srg.jar（SRG 重映射，1.20.1 生产必需）
    forge-1.18.2)   ./gradlew :forge_1_18_2:renameJar -Pactive_versions=$v ;;  # 同 1.20.1：发布产物为 csgobox-forge-1.18.2-<v>-srg.jar
    fabric-1.21.1)  ./gradlew :fabric_1_21_1:build -Pactive_versions=$v ;;     # Loom；产物 csgobox-fabric-1.21.1-<v>.jar
    fabric-26.1.2)  ./gradlew :fabric_26_1_2:build -Pactive_versions=$v ;;     # 新 Loom 无重映射管线；产物 csgobox-fabric-26.1.2-<v>.jar
  esac
done
```

> 已归档（EOL）平台 v1_21_0 / v1_21_3 / v1_21_4 / v1_21_5 / v1_21_8 / v1_21_10 / v1_21_11 自 2026-08-09 起不再构建发布，最后状态见 tag `eol-legacy-21x-1.0.6`。

> Forge 四模块（`forge_26_1_2` / `forge_26_2` / `forge_1_20_1` / `forge_1_18_2`）纳入
> **正式发布**（与对应 NeoForge 平台保持特性同步，同步纪律见 AGENTS.md「forge_26_1_2 同步」）；
> 发布门禁独立运行 `scripts/test-forge-2612.sh` /
> `scripts/test-forge-262.sh` / `scripts/test-forge-1201.sh`（对应 `docs/TESTING-FORGE-1201.md`）
> 等门禁脚本（L0-L3）+ L4 运行时 E2E；`forge_1_18_2` 自 2.0.4 起、`fabric_1_21_1` 自 2.0.4 起
> 发布，运行时回归按各自 `docs/PORTING-forge-1182.md` / `docs/PORTING-fabric.md` 的限制说明做运行时回归。

产物命名：NeoForge `<module>/build/libs/csgobox-<mc>-<mod_version>.jar`、Forge `<module>/build/libs/csgobox-forge-<mc>-<mod_version>.jar`、Fabric `fabric_*/build/libs/csgobox-fabric-<mc>-<mod_version>.jar`（如 `csgobox-26.1.2-2.1.1.jar` / `csgobox-forge-26.1.2-2.1.1.jar`）。**例外：`forge_1_20_1` / `forge_1_18_2` 的发布产物是 `build/libs/csgobox-forge-<mc>-<mod_version>-srg.jar`**（SRG 重映射版，`renameJar` 任务产出）；`jar` 直出产物只用于 dev/内部，进生产会因 SRG 命名域不匹配而崩溃（如 2.0.0-beta 的 `NoSuchMethodError: CriteriaTriggers.register`）。

## 3. 质量门（发布前必须全绿）

0. **静态门禁一键全绿**：`scripts/preflight.sh --strict-jar --require-jars`
   （默认 11 道静态门禁：门禁自测 / 版本四同步 / AnimRenderOps 漂移 / 平台镜像漂移 /
   compat-pack id / 热类可选模组引用 / 语言键集与占位符 / 时代副本 / 物品模型定义 /
   jar 内容 + 陈旧 / dev 缓存完整性；`--with-gradle` 追加 common 单测与架构约束）。
   九平台 jar 未齐时该步会红——这正是发布前该看到的。
1. **9 平台 clean 编译**：`./gradlew :<module>:clean compileJava -Pactive_versions=<v>`（防止增量缓存假象——曾有模块因 build 产物残留而"假通过"）
2. **common 单元测试 + GameTest**：`./gradlew :common:test`（574 用例 / 60 个测试类，
   含成就资源、终端 3 小时边界、村民价格配置、坏箱子诊断、库存存储规则）；六平台
   `gameTestServer`（`v1_21_1` / `forge_1_18_2` 各 12 用例，`v26_1_2` / `v26_2` /
   `fabric_26_1_2` 各 13 个本模组用例 + vanilla `always_pass` = 14，`forge_1_20_1` 15 用例：
   6 条开箱主链 + 终端超时销毁 / 坏配置优雅报错 / 指令树全量 / item-spec count+NBT·组件 /
   同步包全注册表 wire 往返 / 军火商报价解析 / 26.x 配方加载，`forge_1_20_1` 另有库存存储
   组件三例，命令见 `docs/TESTING-PIPELINE.md` §L3）
3. **运行时回归**（至少 26.1.2 + 1.21.1 两个代表平台）：
   - 开箱动画 + 3D 拖拽旋转（PIP）
   - 批量开箱（Shift+右键 → 总览屏点「开启」直接开箱 → 流水结果屏；「显示全部」网格滚轮 / ↑↓ 滚动浏览，不被收集按钮遮挡）
   - 磨损耐久：单开有耐久物品按磨损值扣耐久（查看界面 wear 显示=实际扣损率，无耐久物品仍为随机磨损率）；`damageItemByWear=false` 时关闭
   - 成就触发：开箱弹出 `first_box`，累计到 `collector_10/50/100`、`grade_restricted/mil_spec/classified`，终端成交 `terminal_deal` / 谈崩 `terminal_broke`
   - `/csbox reload`、`/csbox info error`（加载错误）；**坏箱子 JSON**：放入一个截断/字段类型错误的配置文件后 reload，聊天栏出现带文件名+行号的可点击红色报错，服务不崩、其余箱子照常可开、`/csbox validate <box>` 返回失败
   - **指令树全量**：`/csbox help|info [box|error]|reload|validate [box]|give <玩家> <箱> [数量]|upgrade|nbt hand|nbt look|editor` 逐个执行无异常；`nbt hand` / `nbt look` 的输出 JSON 粘贴回箱子配置后能正常装载（NBT/组件保真）
   - 动态 box item（`/give @p csgobox:<filename>` 图标非紫黑）
   - **终端机 3 小时销毁**：倒计时归零后在线玩家的终端物品消失并收到 `csgobox.terminal.sys.destroyed`；离线/已收纳的终端在下次打开时销毁（destroyed uid 路径）
   - **村民交易列表**：按 `config/csbox/_villager_prices.json` 修改 `buy_rate` / `sell_markup` / `box_sell_ratio` / `pool_enabled` / `fallbacks` 后重启，军火商各级买价、卖价、箱子报价与配置一致；无可定价内容的箱子不出现在交易里
   - **多人箱子定义同步（双客户端）**：专用服 + 2 客户端连入——客户端 JEI/REI 概率页、箱子 tooltip（概率行/物品清单）与终端报价上限全部等于服务端 `config/csbox` 的内容（客户端不读本地配置）；改服务器箱子 JSON 后 `/csbox reload`，已连接客户端无需重登即看到新列表与概率；GameTest 的 `gametest_sync_packet_carries_full_registry` 已覆盖包体保真，此项验证 join/reload 触发与客户端 UI 反射
   - GUI 渲染验证走自动化工作流：`docs/RUNTIME-UI-TESTING.md`（CGEvent 驱动 + 帧缓冲像素断言）
   - 终端机屏幕（`terminal` 物品右键打开，九平台）：
     - 四区静态布局对齐原型（左聊天气泡 / 右下报价卡 / 左下操作条 / 底行三格）；点阵为 512px tile 平铺，无白色块状失真
     - 时间轴：倒计时 DD:HH:MM:SS 每秒递减（初始 2天23:57:45）、打字点循环、武器 2.5s 轮换、8-F 磨损条箭头 0.95s 滑入 + 扫描带
     - 交互：长按「接受」胶囊（700ms）成交 → 第 2 轮报价；长按「拒绝」→ 第 3 轮；第 5 轮拒绝出红色失败横幅；批量上限下拉（30/64/200/400/800/无上限）；「检视」胶囊切换 3D 自转拖拽预览；ESC / ✕ 关闭恢复 HUD
     - 语言：中/英 locale 下对话、皮肤名、磨损档位、计数文案均正确翻译
   - 终端机关闭后 HUD 恢复（1.21.1 无 tint 泄漏：关闭后屏幕无异常着色）

## 4. 发布产物

- CI：`.github/workflows/build.yml` 的 matrix 覆盖全部 9 平台，自动编译 + 冒烟 + 产出 jar（artifacts）
- 手动：见上文构建矩阵脚本
- **发布产物默认瘦身（2026-12-13 起）**：`publish-stores.yml` 的全部 assemble 步骤都带 `-Pslim`，并补齐了此前缺失的 `fabric_26_1_2` 构建步与产物校验（该平台有上传步骤却从未被构建，被本批次发现并修复）。本地/CI 的非发布构建不带该开关，行为不变。
- 瘦身开关（仅代码层体积）：
  - `-Pslim`（编译期剥离 LocalVariableTable，保留 LineNumberTable / SourceFile，崩溃堆栈仍带行号）：**九平台支持**，实测 −9.7%（v1_21_1 同源码 A/B：1,150,945 → 1,039,404 B）/ −10.2%（fabric_1_21_1：1,083,249 → 972,813 B）。命令 `./gradlew :<module>:jar -Pactive_versions=<v> -Pslim`。**fabric 两线的例外**：Loom 的 TinyRemapper 处理 record 类时会重建类定义并还原 LocalVariableTable（fabric_1_21_1 的 325 类中有 101 个 record 保留 LVT，其余 224 个正常剥离），收益仍然完整，但不会归零。
  - `minifyJar`（ProGuard shrink-only，再省 ~8%）：仅 v1_21_1 / v26_1_2 / v26_2 / forge_26_1_2 / forge_26_2 五平台；`forge_1_18_2` / `forge_1_20_1` 走 `renameJar` SRG 重映射、`fabric_1_21_1` 走 Loom intermediary 重映射，ProGuard 与重映射链序未验证，**有意不设** minify 任务；`fabric_26_1_2` 同样不设。**默认不启用**——需先重做类清单门禁与 L4 回归。
  - 产物 `build/libs/csgobox-<mc>-<mod_version>-minified.jar`；发布 minified 前必须过类清单硬门禁：`python scripts/slim-audit-classes.py <orig>.jar <min>.jar --allow com/reclizer/csgobox/box/NetworkLimits.class --allow com/reclizer/csgobox/config/CsboxConfigDefaults.class`（非预期删除必须落成新 `-keep` 规则），`proguard-rules.pro` 需与新增反射面同步，并按 §3 质量门对 minified jar 跑 L4 清单
- 资源层瘦身（已入库，默认构建即生效）：
  - `scripts/terminal-model/` — 终端机物品模型重制工具链（`spec.py` 几何 + `paint_atlas.py` 256² 图集 + `check_model.py` 校验 + `render_preview.py` 软件渲染）：模型 7 元素 / 32 面 / 2.9 KB（紧凑 JSON + 160 色索引图集 3.5 KB；原 863 元素 / 1696 面 / 165 KB；2026-12-22 再压：去元素名/credit/默认 display 字段、裸 `0` 纹理键、`particle: #0`、整数 UV、MAXCOVERAGE 160 色，通道误差 ≤2/255）；旧体素脚本 `scripts/optimize-terminal-model.py` 仅作历史留存
  - `scripts/slim-optimize-png.py` — PNG 无损重编码（Pillow `optimize=True`），当前 9 个文件合计 −11.1 KB
  - 有损量化脚本 `scripts/slim-lossy.py` 与音效重编码 `scripts/slim-encode-sounds.sh` 仍为可选，未接入默认流程（需逐张目视验收）
- 代码层死件清理（2026-12-13）：删掉三个零引用孤儿——`forge_1_18_2/emi/BoxEmiReload.java`（1.18.2 无 EMI 构建，`setRefresher` 永不被调用，同步包每次白算一遍注册表 hashCode）、`forge_1_18_2/create/CreatePlatformItems.java` 与 `fabric_1_21_1/create/CreatePlatformItems.java`（两个平台都没有对应 Create 构建，`DeployerBoxOpen` 未移植）。**不包含** `AnimRenderOps` 的生物预览动画内核——那是 2026-12-05 拍板保留的休眠地基（见 KEY-FILES.md），任何清理批次都不得触碰。
- **已知残留**：`CsgoBoxGameTests` 类随主 jar 发布（每个平台约 −17 KB 的潜在收益），但 `v26_1_2` / `v26_2` 的测试类带 `@EventBusSubscriber(modid = CsgoBox.MODID)`，从 jar 剔除会让 FML 启动期扫描报缺类。要做需先把测试类移出 `main` source set，属独立批次。

## 5. 发布后收尾

- **版本号提升（`gradle.properties` 的 `mod_version`）是发布动作，仅由维护者在发布时明确执行**；未明确给出新版本号时严禁修改
- 更新 `docs/` 下相关文档（`ARCHITECTURE.md` / `CONFIGURATION.md` 若涉及变更）
- 教程内容更新（如有）：直接更新 `docs/tutorials/` 在线版并推送到 Gitee 公开仓库（`gitee.com/hou-xiangling/CS2-Box/docs/tutorials/`）——仅维护者需要；包内不再内置教程，教程内容与 `mod_version` 解耦
- 打 tag：`git tag v<mod_version> && git push origin v<mod_version>`

## 6. box-editor 网站同步（版本耦合改动随发布上线）

铁律见 `AGENTS.md`「版本号管理 → 网站提交铁律」。要点：

- **模组新版本对应的网站功能必须与该版本同步亮相**：`js/data.js` 版本元数据 / schema 变更 / 新玩法字段的编辑器支持（先例：v2.0.1 价格表页与终端机、v2.0.4 玩法扩展区）随对应版本的发布 commit 一起 commit+push，平时保留在工作区。任何 main push 都会触发 `box-editor-pages.yml` 自动部署 Pages——「push 即上线」，版本耦合改动不得提前单独推。
- **与版本无关的网站修复正常 commit+push**（单独触发 Pages 部署属预期）；拿不准是否版本耦合时先问维护者。
- 发布时跑一次 `npm run test:smoke`（CI `box-editor smoke` 同步把关）；打 tag 前确认 `box-editor/` 的全部预期改动已进入发布 commit。
