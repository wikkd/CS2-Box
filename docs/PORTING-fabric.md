# Fabric 移植说明（fabric_1_21_1 / fabric_26_1_2）

2026-10-23 首建，2026-10-24 编译与冒烟测试全绿。以 `v1_21_1`（NeoForge 21.1.248）为
移植基准，Fabric Loader + Fabric API + **Mojang 官方映射**（与 NeoForge 基线同名
API，最大化源码可移植性）。产物：`csgobox-fabric-1.21.1-<版本>.jar`。
fabric_26_1_2（MC 26.1+ 非混淆时代）见文末专节。

## 模块结构

- 注册名 `fabric-1.21.1`（`-Pactive_versions=fabric-1.21.1`），模块目录
  `fabric_1_21_1`，包名 `com.reclizer.csgobox.fabric_1_21_1`。
- 与其它平台一致：`common/src/main/java` + `common/src/main/mcshared` 直编进模块，
  `common/src/main/resources` 共享资源；物品注册表仍是编译期常量（fixedBoxItem）。
- 机械移植走 `scripts/port-fabric-1211.py`（包名 + 窄文本替换：ModList→FabricLoader、
  FMLPaths→FabricLoader.getConfigDir、PacketDistributor→Client/ServerPlayNetworking、
  IPayloadContext→FabricPayloadContext 包装、NeoForge.EVENT_BUS.post→CsgoBus.post）。
- 冒烟测试 `PlatformSmokeTest`（3 用例：入口类可加载 / 网络接线类存在 /
  premium_supply_box 永久移除反向守卫）。

## 构建命令（注意 JAVA_HOME）

```
JAVA_HOME="C:/Users/FrostStarInquire/.jdks/ms-25.0.4.1" \
  ./gradlew :fabric_1_21_1:clean :fabric_1_21_1:build \
  -Pactive_versions=fabric-1.21.1 --no-build-cache
```

- Gradle 进程跑在 JDK 25 上（Loom 1.17+ 的依赖链需要；toolchain 仍按模块声明用
  Java 21 编译产物）。wrapper 仍是 9.5.1，**不要**全局升 wrapper（NeoGradle/ForgeGradle
  兼容性未验证，影响其它五平台）。
- **Loom 锁 1.17.21**：1.18 整线要求 Gradle ≥9.7（plugin-api 9.7 构建）+ JVM 25，
  1.19 线要求 Gradle ≥9.8，在 wrapper 9.5.1 下均不可用。
- **JEI fabric 锁 19.44.0.401**：19.69.0.457 fabric 版由 Loom 1.18.2 构建，Loom 的
  `ArtifactMetadata` 会拒绝「比自身新的 loom 构建的 mod jar」（检查 manifest 的
  `Fabric-Loom-Version`，比较 major.minor）。其余依赖（fabric-api 0.116.17、
  REI 16.0.799、EMI 1.1.24、Jade 15.10.6、WTHIT fabric-12.10.2、Cloth 15.0.140、
  Mod Menu 11.0.3）全部兼容。
- **Access widener 用 ClassTweaker 格式**（Loom 1.17 起 AW 解析委托
  `net.fabricmc:class-tweaker`）：header 必须是文件第一行
  `classTweaker v2 named`，**不支持 `#` 注释**。本模块用它放开 vanilla 的
  `PoiTypes.registerBlockStates`（private；NeoForge 注册 POI 时自动补状态表，
  Fabric 必须手动调用，否则村民无法认领工作方块）。
- 本机网络封锁 `maven.neoforged.net`（用户级 init 脚本 `~/.gradle/init.d/zz-bmclapi-mirror.gradle`
  移除该仓库）；`maven.fabricmc.net` 可达，已在 `settings.gradle` pluginManagement 增加
  `FabricLoom` 仓库解析 `fabric-loom` 插件（init 脚本只按名移除 NeoForged，不会动它）。

## 与 NeoForge 版（v1_21_1）的差异映射

| NeoForge | Fabric |
|---|---|
| `@Mod` + `IEventBus` 生命周期 | `ModInitializer` / `ClientModInitializer` |
| `DeferredRegister` | `Registry.register` + `Suppliers.memoize`（保留 `.get()` 调用形态） |
| `RegisterPayloadHandlersEvent` | `PayloadTypeRegistry` + `ServerPlayNetworking.registerGlobalReceiver`（客户端接收器在 `CsgoBoxClient` 注册，保专用服务器 dist 安全） |
| `IPayloadContext` | `net/FabricPayloadContext`（enqueueWork 内联执行——Fabric 播放接收器本就主线程；reply→ServerPlayNetworking.send） |
| `NeoForge.EVENT_BUS.post` | `event/CsgoBus`（静态小总线；六个模组自有事件改为普通类 + `Cancellable` 接口 + `event/PlayerEvent` 基类） |
| `ModConfigSpec`（csgobox.toml） | `config/CsboxConfig`（JSON：`config/csgobox.json`，同 getter/setter 面，Cloth 屏经 `CsgoBox.saveConfig()` 持久化；配置路径懒解析——裸 JVM 可加载入口类） |
| `IConfigScreenFactory` 扩展点 | Mod Menu `modmenu` entrypoint → `CsgoBoxModMenuHook`（无 Mod Menu 时不注册；Cloth 再校验一次） |
| `RegisterCommandsEvent` | `CommandRegistrationCallback`（`CsboxCommand/EditorCommand.register` 直收 dispatcher） |
| `LivingDeathEvent` / `PlayerEvent.PlayerLoggedIn/Out` / `ServerTickEvent.Pre` | `ServerLivingEntityEvents.AFTER_DEATH` / `ServerPlayConnectionEvents.JOIN/DISCONNECT`（取 `handler.player`） / `ServerTickEvents.START_SERVER_TICK` |
| `PlayerInteractEvent.RightClickItem`（客户端） | `UseItemCallback` |
| `ScreenEvent.Opening/Closing` | `ScreenEvents.BEFORE_INIT`（4 参）+ 每屏 `ScreenEvents.remove(screen)`（restore 幂等） |
| `ClientTickEvent.Post` | `ClientTickEvents.END_CLIENT_TICK` |
| `RegisterMenuScreensEvent` | `MenuScreens.register`（客户端 init 直调） |
| `ModelEvent.ModifyBakingResult`（动态箱模型兜底） | **不移植**（见降级表） |
| `RegisterEvent`（CUSTOM_STAT / TRIGGER_TYPE / POI / 职业 / 创造模式标签等） | `Registry.register(BuiltInRegistries...)`；注意 `BuiltInRegistries.TRIGGER_TYPES` 是复数；POI 手动 `PoiTypes.registerBlockStates`（经 access widener） |
| 物品 capability（RecyclerHandler） | 不需要——方块实体本身实现 vanilla `WorldlyContainer`，原版漏斗与 Fabric Transfer API 兜底包装直接可用 |
| `CreativeModeTab.builder()` 无参重载 | `FabricItemGroup.builder()`（vanilla builder 1.21.1 无 `withTabsBefore`，标签页顺序由注册顺序决定） |
| `Item.getMaxStackSize(stack)` / `ItemStack.getEnchantmentLevel(holder)` | `stack.getMaxStackSize()` / `EnchantmentHelper.getItemEnchantmentLevel(holder, stack)`（均为 NeoForge 补丁方法） |
| REI `@REIPluginClient` 注解发现 | fabric.mod.json `rei_plugins` entrypoint（注解是 Forge/NeoForge 机制） |
| `javax.annotation.Nullable`（NeoForge 自带 jsr305） | `org.jetbrains.annotations.Nullable`（MC 1.21 自带 jetbrains annotations） |

## 功能降级（相对 v1_21_1，均为上游无 Fabric 构建所致）

| 适配项 | 状态 | 说明 |
|---|---|---|
| Create 部署器自动开箱 | 降级 | Create 无 1.21.1 Fabric 构建（`create-fabric` 查询为空）。`create/` 3 个 NeoForge 文件未移植；回收站仍可被原版漏斗/Transfer API 管道自动化 |
| The One Probe | 不接入 | TOP 仅发布 Neo 构建（Modrinth `1.21_neo-*`）；悬停信息由 Jade + WTHIT 覆盖 |
| 动态箱模型兜底重映射 | 不移植 | 1.21.1 的 `ModelResourceLocation` 是 record（不继承 ResourceLocation），Fabric `resolveModel` 的 id 流无法表达 MRL；该路径只为「物品模型文件缺失」的病态安装兜底，正常安装所有箱子物品均带模型文件。代价仅是损坏安装时显示紫黑棋盘格 |

（TACZ 检视视口曾在此表——2026-10-25 起已完整适配 TaCZ:
Refabricated，见文末「TACZ 适配」节；`/csbox tacz` 子树随 2.0.4 命令树简化移除。）

## 完整保留的适配（Fabric 1.21.1 均有构建，版本已核实）

JEI 19.44.0.401 / REI 16.0.799 / EMI 1.1.24+1.21.1+fabric（JEI 注解发现、REI 经
`rei_plugins` entrypoint、EMI 注解发现）、Jade 15.10.6+fabric（@WailaPlugin）、
WTHIT fabric-12.10.2（`waila_plugins.json` 原生机制）、Cloth Config 15.0.140
（同一配置屏，JSON 后端）、Mod Menu 11.0.3（配置入口）。

## 待办（后续版本）

- [ ] L4 运行时回归：开箱 / 批量开箱 / 终端机 / 回收站 / 村民交易 / `/csbox` 全子命令
- [x] AGENTS.md 平台清单与文件差异矩阵补 fabric_1_21_1 行（2026-10-25 以「新平台补充矩阵」形式补齐，与 forge_1_18_2 同表）
- [x] CHANGELOG Unreleased 段补 Fabric 平台条目（2026-10-25）
- [x] CI 矩阵接线（2026-10-25：`build.yml` 8 平台全量，fabric job 先跑 `download-tacz-fabric.sh`；ProGuard minify 仍未做，按需另立项）

## IDEA 启动项（2026-10-24）

仓库共享启动项已加入 `.idea/runConfigurations/`（IDEA 自动识别，随 git 提交）：

- **MC Fabric 1.21.1 - Client / Server** → `:fabric_1_21_1:runClient|runServer`
- **MC Forge 1.18.2 - Client / Server** → `:forge_1_18_2:runClient|runServer`

每个启动项自带 `-Pactive_versions=<版本>` 脚本参数——IDEA 保持默认 sync（1.21.1）
即可直接启动：运行时是独立的 Gradle 调用（daemon 已关，单版本配置），完全符合
「单次调用单版本」纪律。Gradle JVM 用项目默认 21 即可（已实测 Loom 1.17.21
在 JVM 21 上配置/编译正常；JVM-25 要求只属 Loom 1.18+ 线）。fabric 首次
runClient/runServer 需联网下载 assets/服务端分发包。

## 2026-10-24 运行验证补充（REI 入口点 / loader 钉版 / #tag 时机）

测试数据包 `compat-packs/test-pack-fabric-1.21.1/` 首次实机验证暴露并修复了四个问题：

1. **REI 入口点键名（致命）**：`fabric.mod.json` 里 REI 插件注册在已废弃的
   `rei_plugins` 键下。REI 16 在客户端只是 deprecation 警告，但在**专用服务器
   main entrypoint 阶段直接抛异常**（"Rerached side issue ... use rei_server /
   rei_client / rei_common"）——fabric 的 runServer 从接入 REI 起就没真正跑
   通过。已改为 `rei_client`（插件实现的是 `REIClientPlugin`）。
2. **fabric-loader 钉版（2026-11-22 升至 0.19.5）**：0.20.x 与 Loom 1.17
   版本错位（0.20 要求 access widener 头为新名 `classTweaker v2 named`，
   0.16.x/0.19.x 时代标准头仍是 `accessWidener v2 named`；AW 头保持旧名）。
   最初钉 0.16.14 是 1.21.1 时代与 Loom 1.17 同期的保守线；2026-11-22 因
   dev 第三方模组（森罗厨房 Refabricated 1.6.0.9 要求 `fabricloader >= 0.19`、
   TaCZ Refabricated 要求 `>= 0.17.2`）升至 **0.19.5**——0.19 仍接受旧 AW 头，
   `runClient` 实测 78 mods 正常启动。本模组 `fabric.mod.json` 仍声明
   `fabricloader >= 0.16.0`，生产玩家不受影响。
3. **`#tag` 条目加载时机（自愈）**：物品标签在客户端首次资源加载 /
   服务器数据包加载前未绑定，早期扫描（`onInitialize`）必然展开失败；而
   `BoxJsonLoader` 的解析缓存会把带错误的解析结果按文件+价格表哈希**粘住**，
   后续重扫永远复用失败结果。修复：带 LoadError 的解析不再缓存复用
   （错误箱每次重扫重解析，自愈）；客户端在 `CLIENT_STARTED`（资源与标签
   已绑定）补一次 `loadAll()`。
4. **标签成员伪 NBT 警告**：`parseItemTag` 给每个展开成员调
   `applyComponents` 时会把 `tag: "#xxx"` 再当 NBT 解析（每成员一条
   "Failed to parse NBT tag"）。已在 `applyComponents` 加 `#` 前缀守卫。

**已知 dev 环境限制（上游问题，非本模组）**：fabric 专用 dev 服务器在世界生成
阶段崩溃于 fabric-resource-loader-v0 的 `server.LanguageMixin`（"Scanned 0
target(s)"）。根因：Loom 在 `officialMojangMappings()` 下重映射该 jar 时注解
半重映射——类名已 mojmap（`net/minecraft/locale/Language`）而方法名仍是
intermediary（`method_29425`），dev 命名环境找不到目标。已排除：loader 版本
（0.16.14/0.20.1 均复现）、loom 缓存陈旧（清缓存重建后复现）。**生产环境
（intermediary 命名）与客户端（不加载 server mixin 配置）均不受影响**；箱子
加载在崩溃点之前已全部完成并验证（wool 标签展开 16 成员、`server started
with 2 box definitions`）。等待上游（loom/fabric-api）修复，不在本仓库处理。

验证记录（专用服务器 + `csbox info`）：两箱装载 skipped 0、32 条价格、
`#minecraft:wool` 展开 16 成员、`components` 组件剑条目无警告、`#` 守卫后
NBT 伪警告 0 条；remapJar 在 loader 0.16.14 下正常出包。另：runServer 首次
运行需在 `fabric_1_21_1/run/eula.txt` 写 `eula=true`（Forge 模块 run 目录
已带，fabric 是本次首次跑过 EULA 检查）。

## 2026-10-25 TACZ 适配（TaCZ: Refabricated）

上游出现了 TACZ 的非官方 Fabric 移植 [TaCZ: Refabricated]
(https://github.com/Sh1roCu/TACZ-Refabricated)（Modrinth/CurseForge 同名，
mod id 仍为 `tacz`，1.21.1 线追踪上游 TACZ 1.1.8），本模块的 TACZ 集成自此
**完整对齐 v1_21_1 基准**，不再降级。

依赖（与 v1_21_1 的 `com.tacz:tacz:1.1.8-hotfix-r6` 同机制）：

- `com.tacz:tacz-refabricated:1.21.1-0.7.1-forge1.1.8-hotfix2`（~58MB，
  gitignored；`scripts/download-tacz-fabric.sh` 灌入 local-repo，cursemaven
  主路由 + Modrinth CDN 兜底）。**`modCompileOnly`**（非 plain
  compileOnly）：生产 jar 是 intermediary 命名，Loom 借此重映射到
  Mojang 官方映射供 javac 使用——这是与 NeoForge 模组的实质差异。
- `com.github.mcmodderanchor:simplebedrockmodel-fabric:2.3.0.1+mc1.21.1`
  （从 TACZ jarjar 内嵌 jar 提取；`AnimateGeoItemRenderer` 的父接口
  `IFPGeoItemRenderer` 所在，javac 解析类层次必需；pom 随库提交、jar 忽略）。

代码适配点（相对 v1_21_1 仅三处，其余逐行同源）：

1. `ModList.get().isLoaded("tacz")` → `FabricLoader.getInstance().isModLoaded("tacz")`
   （TaczInspectViewportImpl / AnimRenderOps / TaczList / BoxItemCodec 四处）。
2. 渲染器获取：NeoForge 的
   `IClientItemExtensions.of(stack).getCustomRenderer()` 在 Fabric 不存在；
   Refabricated 用自家 `cn.sh1rocu.tacz.api.extension.IItem#getCustomRenderer()`
   暴露（枪械物品 `AbstractGunItem` 实现该接口，返回
   `GunItemRendererWrapper extends AnimateGeoItemRenderer`）。
3. `ServerLifecycleHooks.getCurrentServer()` → 本模块既有的
   `CsgoBox.currentServer()`（validateTacz 的「服务器在场才查 gun pack」门）。

解桩/移植清单：`TaczInspectViewportImpl`（新建，检视视口全套：enter/display/
trigger/render/exit + 第一人称检视会话）、`AnimRenderOps`（renderItem2D 的
无显示实例守卫、renderItem3D 的枪械分支、`renderGunModel3D` 与包围盒遍历
`gunBounds/collectPartBounds`）、`BoxItemCodec.validateTacz`（IGun 门 +
checkTaczNbt/normalizeTaczNbt + gun pack 缺失警告——这两个纯 NBT 助手此前
就保留着，本次接上）。`TaczInspectViewport` 门面与全部调用点
（CsLookItemScreen / FirstPersonInspectHandler）在移植时就已按门面模式写好，
本次零改动。

API 核验方式：对 release jar（0.7.1-forge1.1.8-hotfix2）逐类 javap 比对
v1_21_1 集成用到的全部签名（TimelessAPI/GunDisplayInstance/BedrockGunModel
六参 render/AnimateGeoItemRenderer/LuaAnimationStateMachine/AnimationController/
ObjectAnimationRunner/IClientPlayerGunOperator/LocalPlayerDataHolder.clientStateLock/
SoundPlayManager/IGun/Common*Index/POJO/AttachmentType）——全部同名同签名；
注意 1.21.1 分支源码已比 release 新（引用 MAE 动画库），**以 release jar 为准**。

运行时注意（2026-11-22 更新）：Refabricated 声明 `fabricloader >= 0.17.2`，
本模块 dev 环境已升至 **0.19.5**（见上文 loader 钉版说明），**dev runClient
可正常加载 TACZ 联测**；runServer 仍被上游 fabric-resource-loader-v0 的
`server.LanguageMixin` 阻断（与 loader 版本无关，见「已知 dev 环境限制」）。
生产环境玩家侧 loader 自选不受影响。另一运行时依赖 Forge Config API Port
（`forgeconfigapiport`），真实加载 TACZ 时必须同装。枪包方面：1.20.1 枪包需
经 TACZ Pack Upgrader 升级为 1.21.1 NeoForge 兼容格式后方可用于 Refabricated
（上游 README 声明）。

## 2026-11-22 dev 第三方模组部署（Immersive Aircraft / 森罗厨房 / TACZ Refabricated）

`scripts/deploy-fabric-1211-dev.sh` 把 Fabric 1.21.1 构建的第三方模组与对应
`compat-packs/` 数据包部署进 `fabric_1_21_1/run/`（gitignored，零 build.gradle
改动，幂等重跑）。模组集（2026-11-22 按发布 jar 的 `fabric.mod.json` 与
`models/item` 实测）：

| 模组 | 版本 / 文件 | 说明 |
|---|---|---|
| Immersive Aircraft | `immersive_aircraft-fabric-1.7.0+1.21.1.jar` | `ia_crate`/`ia_terminal` 的 27 个 id 全在 |
| Kaleidoscope Cookery | `kaleidoscope_cookery-1.6.0.9-fabric+mc1.21.1.jar` | Refabricated 1.6.0.9；`kc_crate`/`kc_terminal` 的 21 个 id 全在。1.0.1 缺 12 个（`bamboo_tube_rice`/`barley_tea`/`biluochun`/`apple_platter`/`baozi_plate`/`beef_noodle`/`candied_potato`/`trash_can`/`buddha_jumps_over_the_wall`/`cold_cut_ham_slices_block`/`teapot_3d`/`eight_immortals_table`），不要退回 |
| TaCZ: Refabricated | `tacz-refabricated-1.21.1-0.7.1-forge1.1.8-hotfix2.jar` | `local-repo`（`scripts/download-tacz-fabric.sh`）；`gun_crate`/`tacz_terminal` 的真枪条目 |
| Forge Config API Port | `ForgeConfigAPIPort-v21.1.6-1.21.1-Fabric.jar` | 森罗厨房 Refabricated 与 TACZ Refabricated 的硬前置 |

`fabric-api` **不要**复制进 `run/mods`：Loom 已在运行时 classpath 提供
0.116.17，重复 mod id 会直接拒绝启动。数据包部署 `ia_*`/`kc_*`/`gun_*`
六份 JSON，`_prices.json` 经 `scripts/merge-prices.py` 合并（既有键优先）。
注意 **未定价 id 会拒绝整箱**：`gun_crate` 的 `minecraft:iron_nugget` 曾因此
被跳过，已在 `compat-packs/tacz-pack/_prices.json` 补价。

验证（loader 0.19.5，`runClient`）：78 mods 加载，`csgobox` / `tacz` /
`immersive_aircraft` / `kaleidoscope_cookery` / `forgeconfigapiport` 全在场；
启动时 `Loaded 111 price(s)`，补 `minecraft:iron_nugget` 后 `/csbox reload`
载入 112 条；8 个箱子 JSON 全载、`skipped 0`（reload 日志 `loaded 8,
skipped 0`）；TACZ 枪包导出并扫描到 `tacz_default_gun`。
日志中 `Removed resource pack tacz/kaleidoscope_cookery ... no longer compatible`
是 vanilla 对内置资源包 pack_format 的裁剪（模组资源仍经 `tacz_resources` /
模组资源管理器加载），非装载失败。`runServer` 仍受上文 LanguageMixin 上游
限制，联测一律用 `runClient`。本次为**装载级验证**；3D 预览 / 检视的 L4
视觉回归由维护者用 `runClient` 实测（`/csbox give @p csgobox:ia_crate` 等）。

## 2026-10-25 Superb Warfare（卓越前线）3D 预览

与 TACZ 的「借渲染器」路线不同，SBW 集成**零依赖**：`AnimRenderOps.renderItem3D`
新增 `isSuperbWarfareItem` 分支（`BuiltInRegistries.ITEM` 命名空间判
`superbwarfare`，物品存在即证明模组已载，无需 `FabricLoader` 门），对命中物品改用
`ItemDisplayContext.FIXED`（展示框上下文）走 vanilla `ItemRenderer`——SBW 的
separate-transforms 模型把 gui 透视指到 2D 图标、3D 模型只在其余透视渲染，
FIXED 是其中标定最好的上下文（`displaysettings/*.item.json` 按一格展示框调参）。
不 import 任何 SBW/GeckoLib 类，未装 SBW 或渲染异常时按序降级（命名空间不命中
→ 原有 GUI 平面路径；渲染抛错 → 2D 图标）。三平台（v1_21_1 / forge_1_20_1 /
fabric_1_21_1）同构，26.x 无 SBW 不加。示例箱
`compat-packs/superb-warfare-pack/`。**本平台遗留**：ReFabricated（Fabric 移植）
的模型接线机制未核验（Modrinth CDN 网络不可达拉不到 jar）——若其枪械不走
separate-transforms，FIXED 渲染退化为与 GUI 相同的平面图标，无崩溃面；
待拿到 jar 后实测确认。

### 2026-11-28 dev 联测受阻定案（ReFabricated 0.8.9.2）

jar 已到手（0.8.9.2，2026-11-26 投入 `run/mods`），但 dev `runClient` 在 SBW
自己的 main entrypoint 必崩（`Initializing game`，整个客户端到不了标题屏）。
根因：dev 运行时是 officialMojangMappings（named），loader 的
`RuntimeModRemapper` 在类加载期重映射 SBW 字节码，但**不重映射 Kotlin
`@Metadata` 注解里的字符串**（loader 内嵌 tiny-remapper 无 Kotlin 扩展）；
SBW 的 `Prop`/`GunProp` 属性系统在类初始化期经 kotlin-reflect 从元数据解析
属性返回类型，读到 intermediary 名 `net.minecraft.class_243`（= Mojang
`Vec3`）→ `ClassNotFoundException`。fabric dev 里 SBW 是唯一 Kotlin 模组，
其余（TACZ 等）全 Java 不受影响；生产环境（intermediary 运行时）元数据与
字节码一致，无此问题。Loom 1.17.21 的 `KotlinMetadataTinyRemapperExtension`
只挂构建期依赖重映射（`ModProcessor`，且需项目应用 Kotlin Gradle 插件），
覆盖不到 run/mods 原始 jar。

处置（2026-11-28 维护者拍板）：SBW jar 移出 `run/mods/`（存档
`local-repo/dev-mods-staging-fabric/superbwarfare-1.21.1-0.8.9.2.jar`），
fabric dev 保持纯 Java 模组集，SBW fabric 的枪械 FIXED 预览验证转生产环境
L4；`fabric-language-kotlin` 留在 run/mods（无害，其余模组不依赖）。TACZ
自带内嵌 `simplebedrockmodel-fabric 2.3.0.1`，不依赖 SBW 内嵌的 2.4.6，移出
后环境自洽。若未来要在 dev 联测 SBW：不要手写元数据重映射工具——给本模块
应用 Kotlin Gradle 插件并把 SBW 改为 `modRuntimeOnly` 声明依赖（Loom 构建
期重映射连 `@Metadata` 一起改），或搭一次性 scratch 工程产出
named+metadata 重映射 jar 再投放 run/mods。

---

# fabric_26_1_2（MC 26.1+ 非混淆时代）

2026-12-05 首建并合入主线（27a1f66c，151 文件）。以 `v26_1_2` 为移植基准，
`scripts/port-fabric-2612.py` 机械转换。产物：
`csgobox-fabric-26.1.2-<版本>.jar`（`jar` 任务直出即发布物——新 Loom 无 remapJar）。
注册名 `fabric-26.1.2`，包名 `com.reclizer.csgobox.fabric_26_1_2`。

## 时代定案（非混淆 = 全新形态）

- **Mojang 自 26.1 起停止混淆 jar**：Fabric 直接以 mojmap 运行，intermediary
  退役（meta 里占位 0.0.0）、Yarn 不再支持。v26_1_2 基线本就官方名 → 零重映射。
- **Loom 插件 id `net.fabricmc.fabric-loom`**（同 artifact 双 id）：无 `mappings`
  行、无 modImplementation（plain `implementation`/`compileOnly`/`runtimeOnly`）。
  版本 pin **1.15.5**——wrapper 9.5.1 不可动，1.16+ 要 Gradle ≥9.7/1.18+ 要 ≥9.8。
- **AW 头 = `accessWidener v1 official`**（`v2 named` 是重映射时代格式，26.x 不识别）。
- **Java 25 无 `--enable-preview`**：preview 是 NeoForge 线自身需求（NeoForge API
  用 preview 类文件）；fabric-api 不带，我们的 jar 不能要求玩家 JVM 开 preview。
- `fabric.mod.json` 的 minecraft 区间 `"~26.1.2"`（loader tilde=[26.1.2,26.2)）。
- **gradlew 管道吞退出码**：`./gradlew … | tail` 的 `$?` 是 tail 的——重定向进文件
  再 grep `BUILD` 状态。

## AW 放开清单（vanilla 26.x 收私有/收签名的点）

`GuiGraphicsExtractor.guiRenderState` 字段（PIP 提交走
`guiRenderState.addPicturesInPictureState(...)`，NeoForge 的
`submitPictureInPictureRenderState` 是补丁方法）；`MenuScreens.register`；
`BlockEntityType` 构造器（收 `Set<Block>` 非 varargs）+ 内部接口
`BlockEntitySupplier`；`PoiTypes.registerBlockStates`（POI 手动补状态表，
Fabric 专属缺口）；`Level.isClientSide` 字段（改方法调用 `isClientSide()`）。

## API 形态差异（相对 v26_1_2 NeoForge）

- `Item.Properties` 必须 `setId(ResourceKey)`（NeoForge DeferredRegister 隐式补，
  fabric 手动 `propertiesWithId`）——缺了 `itemIdOrThrow` NPE。
- `CreativeModeTab.builder(Row, int)` 两参（无参形态是 NeoForge 补丁）；
  `withTabsBefore` 是 NeoForge 补丁方法，fabric 侧删除，页签顺序=注册顺序。
- `PayloadTypeRegistry.playC2S/playS2C` → `serverboundPlay()/clientboundPlay()`。
- `UseItemCallback` 返回 `InteractionResult` 接口（`InteractionResultHolder` 退役；
  PASS/SUCCESS 静态实例）。
- `FabricLoader.isModLoaded`（不是 isLoaded——1211 时代的替换名是错的）。
- `LivingEntityRenderer.render` 消失（submit 无实体引用）→ 全景隐藏 mixin 挂
  `EntityRenderDispatcher.shouldRender(E,Frustum,DDD)`（cir.setReturnValue(false)）。
- REI 26.x EntryStacks 重载引用 architectury FluidStack → `compileOnly
  dev.architectury:architectury-fabric:20.0.6`；JEI 29.x API 全在主 artifact，
  entrypoint 键 `jei_mod_plugin`（我们的 @JeiPlugin 注解路径仍有效）。

## MixinExtras 与 loader pin

- loader pin **0.20.1**（dev + fabric.mod.json 地板）：MixinExtras 0.5.5 需要；
  loader ≤0.19 内置的 0.5.4 对 Fabric Mixin 0.17.4 编译的 @Redirect 崩
  `ArrayList→AnnotationNode`（0.5.5 release note 修复项）。
- jar `include` 内嵌 **`io.github.llamalad7:mixinextras-fabric:0.5.5`**（Maven
  Central 在列；旧组 `com.llamalad7.mixinextras` 才是 404）。

## 26.x vanilla 配方时代副本

26.x vanilla 配方材料语法 = **裸字符串/数组**（`{"item":X}` 对象形态在 26.x 全部
五个平台都会解析失败，2026-12-23 CI GameTest 实证）→ 8 份时代副本入五个模块资源
（`v26_1_2` / `v26_2` / `forge_26_1_2` / `forge_26_2` / `fabric_26_1_2`；
trade_up.json 不拷走自家 codec），`duplicatesStrategy=EXCLUDE` 压 common 基线。
**改 common 配方后五个 26.x 模块的副本必须同步重生成**
（RECIPE-AND-TESTING.md 有同样的硬性提醒）。

## GameTest（第四代注册形态）

- fabric-api fat jar **不含** gametest API → 独立钉
  `net.fabricmc.fabric-api:fabric-gametest-api-v1:4.0.19+867b87624c`
  （**BOM 陷阱**：fabric-api-bom 的 .module 无依赖变体，`platform()` 不产生约束，
  裸模块 id 会解析到 stale 2.0.4）。
- vanilla `@GameTest` 注解已删（26.x NeoForge 走 TEST_FUNCTION 注册表的根因）；
  fabric **自带** `net.fabricmc.fabric.api.gametest.v1.GameTest`，属性全改名：
  `environment`/`structure`/`maxTicks`（无 batch/template/timeoutTicks；maxTicks
  默认 20，要显式 400）。
- **无 FabricGameTest 接口**：fabric-gametest entrypoint 被 TestAnnotationLocator
  反射扫 @GameTest 方法（plain class + public 实例方法）。
- 统一入口 `:fabric_26_1_2:gameTestServer`（runs.gametest 的别名）；CI
  GameTest Integration 已接线（fabric_1_21_1 的 LanguageMixin 崩溃在无重映射
  时代不存在，gametest 可真跑）。

## 26.x fabric 客户端入口时机坑（本模块专属，两轮迭代定案）

**main + client 两 entrypoint 都跑在 `Minecraft.<init>` 内部**（startClient hook），
而物品数据组件绑定晚于此——任何 `new ItemStack(...)` 抛
`NullPointerException: Components not bound yet`。结果：启动三遍 loadAll
（主入口/客户端入口/CLIENT_STARTED 重扫）前两遍整场全炸。
修法：①`CsgoBox.onInitialize` loadAll 加 `EnvType.SERVER` 门；②CLIENT_STARTED
自身也竞态（间歇 "loaded 0, skipped N"）→ 终态 = `ClientTickEvents.END_CLIENT_TICK`
金丝雀轮询（`new ItemStack(Items.STONE)` 试探，not-bound 下 tick 重探，10s 放弃，
首个干净探测打一次 loadAll；日志 "Item components bound; loading boxes on the
client" 一行 = 时机修好铁证）。残存预期行为：CLIENT_STARTED 时无服务器 →
注册表驱动组件（enchantments）解析失败、菜单期警告一次（v26_1_2 同款单条警告）；
进世界后 `onServerStarting` 重载满血。
`BoxItemCodec.decodeComponents` 对裸 JsonOps 上 Holder 查找抛出的无消息
NPE/ClassCastException 兜底成异常类名（fabric 侧可读化）。

## 生态（2026-12-05 maven 元数据实查）

JEI 29.54.0.123 / REI 26.1.819 / Jade 26.1.11+fabric / WTHIT fabric-19.0.2 /
Cloth 26.1.154 / ModMenu 18.0.2（与 NeoForge 线同版本号族）；
**EMI / TACZ / TOP / Create 无 26.1.2 fabric 构建** → 降级集与 v26_1_2 一致。
Point Blank 2.2.0 有精确 26.1.2 的 fabric 构建（硬前置
geckolib-fabric ≥5.5.2，缺则 loader 炸引导；双双经 cursemaven 通道落
`run/mods` + staging）。

## dev 环境与布防

- `fabric_26_1_2/run/mods` 五罐：badpackets-fabric-0.12.2 / jade-26.1.11+fabric /
  wthit-fabric-19.0.2 / geckolib-fabric-26.1.2-5.5.3 / pointblank-fabric-26.1.2-2.2.0。
- `run/config/csbox` 全套测试箱（test-pack + modern_crate + preview_g1 +
  pointblank-pack + gametest fixtures），九平台最全一份。
- `scripts/deploy-all-dev-envs.sh` 已有 fabric_26_1_2 段（jar 从
  `local-repo/dev-mods-staging` 取，幂等）。
- IDEA run 配置随仓库共享（`.idea/runConfigurations/`）：
  `MC Fabric 26.1.2 - Client/Server/GameTestServer` 三件。

## 与 v26_1_2 的已知永差异（非滞后）

- 26.x 预览策略链（`api/preview/**`）排除——同 v26_1_2；
- `BlockOutlineSuppressHandler` 无 fabric 对应物（NeoForge
  ExtractBlockOutlineRenderStateEvent 无等价事件），靠压暗兜底；
- `ClothConfigHook` → `CsgoBoxModMenuHook`（ModMenu entrypoint）；
- 检视路由（same-id 实体约定 / 平贴图判定 / PIP 提交）在 fabric 侧首次实装，
  临时 `[inspect-route]/[inspect-pip]` 一次性探针日志在案（eb48e071），
  预览修复落地后移除。
- 漂移盘点：`scripts/check-platform-drift.py` 家族 `v26_1_2|fabric_26_1_2`。
