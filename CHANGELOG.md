# 更新日志

## [Unreleased]

> 2.1.1 发布后的加固与修复批次（`1a62adfc` / `17bba752`）；版本号仍为 `2.1.1`，未发版。

### 新增（玩法）

- **CS2 磨损模型 opt-in（九平台 + common）**：箱子 JSON 新增 box 级可选字段 **`"wear_model": "cs2"`**——启用 CSFloat 2020 实测的两步磨损模型：先按原始档位权重抽档（**FN 3% / MW 24% / FT 33% / WW 24% / BS 16%**，替代全区间均匀时 BS ~55% 的泛滥），再在档位原生区间内均匀取值并线性压缩进箱子 `wear` 区间；档位间保留 CS2 空隙（磨损永不落在 0.07–0.08 / 0.15–0.16 / 0.38–0.39 / 0.45–0.46）。实现于 common `Cs2WearModel`（float32 全程 + 越界钳制 + 退化区间不吃随机数，档位抽取复用无偏抽样）；九平台 `BoxDefinition` 增 `cs2Wear` 组件（builder + 网络读写 + `sampleWear` 分支）、`BoxJsonLoader` 接线。**缺省 / `"uniform"` / `"legacy"` 保持旧行为**，未知值警告回退；不开 cs2 的箱子 RNG 消耗序列逐位不变。schema 与 CONFIGURATION.md §3.7 同步；新增 `Cs2WearModelTest` 6 用例（全区间档位率 3/24/33/24/16±2%、空隙 10 万次零命中、钳制、退化、确定性、档位表）。

### 性能

- **约束追踪与价格表微优化（common，零行为变化）**：`BoxConstraintTracker` 复合键从 `uuid + "|" + boxId` 字符串拼接改为 `record Key`（消除每次查询/记录的分配），清扫从每 2048 次写全量 O(n) 扫改为预算制部分扫描（每次 ≥1024 或 1/4 容量窗口，数个周期覆盖全图；硬上限驱逐语义与全量 `sweep` 测试钩子不变，新增 2 条单测）；`PriceTable.variantId` 的 SNBT 分支加四字段名 `indexOf` 预过滤，长 tag 字符串在箱子加载期直接跳过 O(len) 正则扫描（词边界正则的超集，无假阴性）。

### 修复

- **库存存储组件加固（九平台）**：
  - 网格 SWAP（数字键 / 副手 F）、THROW 与 CLONE（创造中键）统一由服务端处理：SWAP 按栈真实消耗热键物品并把旧种类返还、修复空位存入时物品被复制的问题，非创造 CLONE 拒绝并保持光标为空；`WeaponCrateMenu.filteredEntries` 按 `(query, revision)` 缓存，BE 维护 `cachedTotal` / `revision` 与 `insertNormalized`，避免重复求和/归一/克隆；搜索输入 60ms 防抖，格内计数、页码与容量标签按服务端快照预计算；`StorageCountFormat` 改纯整数截断（零 `Formatter` 分配）。
  - 种类上限从 54 格页面解耦为 `StorageRules.MAX_KINDS = 540`（10 页 × 54 格），`WorldlyContainer` / `IItemHandler` 自动化窗口仍保持 54 槽；`PacketStorageState` 只发送当前页实际可见格（0..54），超页内容不再被截断。
  - 掉落改为**潜影盒同款**机制：`weapon_crate` 物品单堆叠（`stacksTo(1)`）且 `canFitInsideContainerItems() = false` 防嵌套；BE 经 `collectImplicitComponents`（1.21+ `BLOCK_ENTITY_DATA`）或 `saveAdditional`（1.18.2 / 1.20.1）暴露手写 `Entries`；方块破坏走战利品表（1.21+/26.x `loot_table/blocks/weapon_crate.json` 用 `copy_components` 复制 `block_entity_data`，1.18.2 / 1.20.1 `loot_tables/blocks/weapon_crate.json` 用 `copy_name` + `copy_nbt` 把 `Entries` 写入 `BlockEntityTag.Entries`），创造模式 `playerWillDestroy` 显式补发带内容物的箱子，拆块只掉 1 个物品实体。
- **Jade 库存存储组件提示（7 个有 Jade 的平台）**：`v1_21_1` / `v26_1_2` / `v26_2` / `forge_1_20_1` / `forge_1_18_2` / `fabric_1_21_1` / `fabric_26_1_2` 各新增 `WeaponCrateBlockProvider` + `WeaponCrateDataProvider`（在 `CsgoBoxJadePlugin` 注册），悬停显示 10 格存储进度条与 `已存储 / MAX_TOTAL` 读数（新 lang 键 `jade.csgobox.weapon_crate.progress`）；`forge_26_1_2` / `forge_26_2` 上游无 Jade 构建，不包含。
- **终端机渲染缓存（九平台）**：mcshared 新增 `TerminalText` 无参数翻译缓存（按 `Language.getInstance()` 失效，上限 256 条，覆盖五件套区域）；`TerminalOfferItems` 缓存每回合展示名并在语言切换时重建；`TerminalChatRegion` 缓存按 `(Font, text, width, maxLines)` 键控的换行结果（资源包重载换 `Font` 自动失效）；`TerminalOfferRegion` 缓存当前报价的磨损值格式化文本。
- **开箱概率与计数减负（common）**：`OddsCalculator.pickGrade` / `pickGradeWithPity` 去掉累计表/档位表分配与切片复制，保留与旧 `Precomputed` 路径逐位一致的 RNG 抽样序列（新增 2000 次保底序列一致性单测）；`StorageCountFormat` 同步去掉 `Locale`/`String.format` 路径（新增随机数属性测试）。
- **石斧级采集要求（九平台）**：`WeaponCrateBlock` 全部补 `.requiresCorrectToolForDrops()`（`ArmoryRecyclerBlock` 原本已有）；库存存储组件与武库拆解台均挂 `minecraft:mineable/axe` + `minecraft:needs_stone_tool` 双标签——common 单数 `data/minecraft/tags/block/*.json`，`forge_1_18_2` / `forge_1_20_1` 另补复数 `data/minecraft/tags/blocks/*.json` 时代副本并在 `processResources` 排除 common 单数目录。任意斧可加速挖掘，但只有石斧及以上才正常掉落（空手 / 木斧 / 镐无掉落）。
- **武库拆解台补齐方块战利品表（九平台）**：此前缺少独立掉落表导致挖掉不掉落；新增 common 单数 `data/csgobox/loot_table/blocks/armory_recycler.json` 与 `forge_1_18_2` / `forge_1_20_1` 的复数 `loot_tables/blocks/armory_recycler.json` 时代副本。

### 开发侧

- **死代码清零批（15 文件 −162 行）**：只读扫描（类引用图 + 入口点/mixin/GameTest 白名单 + 资源/lang 键拼接感知复核）确认类级与 lang 键级零死代码后，删除 24 处未使用私有成员：`CsLookItemScreen.hasEnchantments` ×9 平台、`previewPixelX` ×6、`BoxOpenExecutor.AIR_ID` ×2、`forge` 两线 `GradeGroup.MAX_ITEMS` ×2、`fabric_26_1_2` GameTest `STRUCTURE_ID`/`TIMEOUT_TICKS`、`forge_1_18_2` `AnimRenderOps` 三个 TACZ 草稿字段；锚点断言脚本逐成员删除（大括号差值断言 + 删后名称归零校验），preflight 11 道（漂移门禁 333 对零漂移）+ 九平台 `compileJava` 9/9 验证通过。
- **本地完整测试管线**：新增 `scripts/local-test-pipeline.sh`（L1 静态门禁 + common 单测 → L2 九平台编译/产物门禁 → L3 六平台 GameTest；全程串行、`--max-workers=2`、启动前并发探测与机器负载门，支持 `--dry-run` / `--layer` / `--module` / `--release` / `--rerun`）。`scripts/preflight.sh` 保持 11 道静态门禁，`--with-gradle` 的 `GRADLE_USER_HOME` 不再硬编码 `E:/Gradle/.gradle`（仅 Windows 且目录存在时回退）。
- **构建仓库作用域**：`settings.gradle` / `build.gradle` / `v1_21_1/build.gradle` 给 NeoForged 与 NeoGradle 的 `NeoForm Maven` 加 `content` 限定（仅 `net.neoforged*`，`v1_21_1` 另含 `cpw.mods` / `net.minecraftforge`），避免不可达仓库拖垮无关依赖解析；`fabric_1_21_1` 补 `libraries.minecraft.net` 以取得 macOS 版 lwjgl-freetype natives。
- **测试与文档**：common 达 60 测试类 / 70 XML suite / 574 用例（`StorageRulesTest` 9、`StorageRulesPropertyTest` 3、`BoxJsonSchemaValidatorTest` 68）；`forge_1_20_1` GameTest 扩至 15 个，storage 用例新增 55 种跨页 / 按需快照 / SWAP 消耗与返还 / 第 56 种 / 非创造 CLONE 拒绝 / 单物品掉落携带 `Entries` 等断言；同步刷新架构、测试、平台矩阵与 Agent 知识库文档（含九平台 / 四平台 AnimRenderOps 漂移门禁 / Jade 5 文件 / CI 17 个必需 check 口径）。

## [2.1.1] - 2026-12-23

> 工程收口 + 玩法批次（Trade Up / 掉落源 / 事件扩充）；第九平台 `fabric_26_1_2` 随本版首发。

### 新增（检视/预览）

- **检视页 CS2 描述文字块（九平台）**：检视/浏览页模型下方新增**左对齐文字区**（CS2 检视页描述段落形态，原居中 lore 区下线）——由独立命名空间 **`config/csbox/text/*.json`** 驱动，CSS 式设计：`styles` 段定义样式类一次、行内 `"style"` 引用（v1 属性 = `color` / `bold` / `italic` / `scale`；内置 white / blue / orange 三类可直接用且可覆写），`when` 结构化匹配器 **items / boxes / grades 三维全可选**（支持原版 `#tag`；不限定 boxes 的块在无来源箱的右键检视同样命中），多文件**级联合并**（priority → 文件名字典序，后者覆盖同名样式类、命中块按序拼接）；物品的原版 lore 行作为白色风味行并入块尾。行超宽样式感知自动折行；超出可用高度时**滚轮滚动**（指针在文字区内滚文字，区外滚轮不响应）+右缘发丝滚动条；文字块存在时模型方块下沿钳制让出阅读带。`/csbox reload` 与文件 watcher 热重载文字，服务端权威经新同步包下发（专用服客户端无需配置文件夹）。裸串条目=白行（宽容先例）；未知字段警告忽略，形状错误整文件拒绝并记入 `/csbox info error`。

- **检视页快捷键（九平台）**：检视/浏览页新增 **F 键检视**——武装第一人称检视的武器（TACZ 四平台）按 F 直接关屏播第一人称检视动画（与手套钮同路，动画结束回到原浏览位置），其余物品按 F 回到物品 3D 预览（人物 / EF 检视开着时先退出它们）；浏览模式下 **← / → 方向键**逐件翻看（首尾循环，与屏上箭头同语义）。

- **开箱揭晓定格效果（九平台）**：开卷轴金线停格瞬间——金线**染中奖品档位色**（约半秒内完成过渡），并沿停格线**晕开同色柔光**（线上下两段渐变光带，核心 + 外晕两层随定格进度淡入）——CS2 揭晓时刻的仪式感收尾；Esc 跳过卷轴直接定格时同样生效。

- **检视音频自动播放（九平台）**：检视页打开（或浏览翻页切到）带检视音频的物品时**自动播放一次**，关闭检视页或翻走即停——第三方检视音频（代码 SPI / JSON 声明）与原版唱片走同一 jukebox 播放管线（RECORDS 音源，唱片机音量滑条生效），CS2 检视音效语义。原「检视钮播放/停止开关」随检视钮绑死物品页签而下线，平台侧播放器改名 `InspectAudio`（播放控制面仍不属公开 API），接口文档同步改版。

- **检视屏 CS2 检视氛围批（九平台）**：背景在压暗之上叠加**聚光渐晕**——上下两条 + 左右两侧的软黑渐变带向四周退暗（左右带经四分之一转姿态复用垂直渐变绘制），模型居中如被灯打亮的展台；3D 模型新增 **idle 缓慢自转**——静置约 2.5 秒后开始微速旋转（约 37 秒一圈），拖拽、生物动画检视、唱片检视时自动暂停接管；检视/浏览页打开时播一声**轻入场音**（复用终端 UI 开屏音，低音量；浏览翻件不重播）。

- **检视屏人物模型大画幅展示（九平台）**：实体类物品（刷怪蛋、生物容器、盔甲穿戴、女仆手办/坐垫、载具、同 id 实体约定与声明式实体预览等）在检视页用工具栏检视钮进入「生物动画检视」时，模型从物品格小画幅放大为 **CS2 探员检视同款全身大画幅**——约占屏高 73%（封顶屏宽 50%）、锚定在页面中部 52% 高度居中，拖拽旋转、行走/攻击/小动作与拖拽判定矩形同步跟随；再次点击检视钮回到物品尺寸。

- **检视屏人物手持检视（九平台）**：工具栏新增**人形按钮**（复用预留的 model.png 图标；实体类物品不点亮——生物展示归检视钮，二者互斥），点开即 **CS2 探员检视同款「你自己」**：以观者自己的皮肤生成人物载体，**完整复刻本体**——当前穿戴的盔甲、副手物一并复制，主手换成检视中的物品，按标准第三人称手持姿态握持；姿态为**站桩+头身随鼠标**（原版背包同款：身体偏航随光标横移、头部俯仰随光标纵移），画幅同人物大画幅取景；切档/关页即退出（再次点击人形按钮保持人物页——按钮选择页面而非切换，见探员下拉框条目）。盔甲/饰品检视的共享预览玩家机制完全复用，26.x 走 PIP 提交管线、1.18.2/1.20.1/1.21 系走调度器直渲染，两条线各自的降级兜底（渲染失败回平贴图）保持不变。

- **检视屏 CS2 标题区重排 + 出货等级条（九平台）**：检视/浏览页标题块改 CS2 形态——大标题下新增**副标题**「来源箱名 · 档位名」（浏览模式直接带箱名，右键检视按来源箱 id 反查；无来源箱只显示档位名），标题与副标题间距放宽至约一行（等级条随之下移让位），其下原居中短色条升级为**全宽出货等级条**（CS2 检视页稀有度下划线形态：**单一色条**——整条只用当前物品档位的品质色填充，军规级物品就是一根军规蓝条；无档位时为浅灰素条）；1.21.1/fabric 两线的检视屏标题从遗留的左锚形态归一为 CS2 居中形态。

- **检视工具栏 CS2 化（九平台）**：底边工具栏按钮改 CS2 检视页同款视觉语言——**未选中态不再画常驻方框**，只留纯白裸图标（悬停时图标提亮并在身后铺一层微弱白色罩）；**选中态 = 纯白方块 + 图标反色（深色）**，特殊检视模式（生物动画/EF 战斗检视/唱片音乐）的绿色标记改为亮在白方块底缘的 2px 绿边；按钮间距放宽至约四成钮宽（CS2 同款疏朗排布）；检视钮从「恒亮」改为**模式语义**——进入人物手持检视时白方块移交给人物钮（与 CS2 探员页一致），点击检视钮即收回。另将 `inspect.png` / `info.png` 两张按旧版方框按钮绘制的「实心底＋图案镂空」反相贴图重编码为正常「透明底＋白色字形」（手枪字形放大至声明内容框居中；info 由圆盘竖缝重组为标准「i」字形），修复选中反色后图标呈「深色方块＋白色镂空」倒置形态的问题。

- **低分辨率标题自适应（九平台）**：箱屏 / 终端启动页 / 检视屏三处标题块的比例间距与固定字号不再打架——标题块全部按屏高百分比排布，字号却是固定倍率，窗口逻辑高度低于约 300px 时（典型如 854×460 @ GUI 缩放 2：7.1%H 间距 ≈16px 装不下 18px 的 2F 标题）副标题被压进标题里。现标题字号随逻辑高度平滑收缩（`min(2F/1.6F, 间距%H − 3px 最小间隙) ÷ 字行高`），标题底沿与副标题（箱名 / 来源箱 · 档位名）始终保留最小间隙；较高窗口**逐字节保持原形态**（低于阈值才生效）。检视屏出货等级条同步加低窗让位——`max(14%H, 副标题底沿 + 4px)`，不再贴住副标题。

- **史诗战斗检视入口挂接人物检视钮（forge_1_20_1 / v1_21_1）**：EF 战斗检视（观者自己皮肤的角色以 EF 战斗姿态持检视武器）从检视钮的模式循环中迁出，挂到**人物检视钮**——EF 可检视的武器点人物钮即开战斗检视（角色在检视区做 EF 连段挥砍），其余物品人物钮保持原版人物检视不变；**白方块语义随迁**：EF 激活时白方块与绿边都亮在人物钮上（检视钮绿边只保留生物动画 / 拔刀连段 / 唱片音乐），再点一次人物钮即关。

- **检视钮绑死物品 3D 模型（九平台）**：第一个按钮改为 CS2 物品页签语义——点击只回到物品 3D 拖拽预览（人物检视 / EF 战斗检视开着时退出它们），不再循环进入任何特殊检视模式。随入口移除：生物类物品的**大画幅动画检视切换**（默认 3D 预览仍渲染其实体模型，仅失去大画幅切换）、拔刀剑**架刀姿态 / 连段检视**、TACZ **原生第一人称检视**（1.20.1 / 1.21.1）与检视屏**唱片音乐开关**——这些模式的专属入口此前只有检视钮，现保留代码但不再可达。

- **第一人称检视动画按钮（forge_1_20_1 / v1_21_1 / fabric_1_21_1 / forge_1_18_2）**：工具栏新增 TACZ 原生第一人称检视的专属入口——位于物品页签与人物检视之间（对应 CS2 检视页手套位），图标用美术预留的 `gloves.png` 字形，悬停提示「**第一人称检视动画**」。按钮**恒显示**（维护者拍板：所有物品都占住手套位，工具栏行恒定不随物品类型跳变）；TACZ 可检视武器点击 / F 键关屏由 TACZ 播原生第一人称检视动画（透明锁输入屏，播完或 Esc 自动回到检视页；EF 战斗态照旧挂起 / 恢复），其余物品点击 / F 键进入**自研第一人称手上检视**（无需 TACZ 或任何前置模组）：关屏进入透明锁输入屏，检视物品**抬升至视线高度偏右、缓入升起，约 4.5°/tick 慢速转台展示，3.5 秒后缓出回落**并自动回到检视页（点击 / Esc 提前结束）；期间玩家的**右臂与检视物品同轴耦合抬升**（Forge / NeoForge 走 `RenderHandEvent` 取消后自绘：右臂逐常量复刻原版第一人称手臂静息装配、皮肤绑定走原版管线——CustomSkinLoader / Skin Layers 照常生效，物品与手臂绕同一手臂锚点刚性抬升永不分家；fabric 无对应事件走 `ItemInHandRenderer` mixin），**纯渲染、零物品栏写入**，EF 战斗模式照旧挂起 / 恢复，启动失败回落物品 3D 预览（与物品页签同语义，不空转）。人物 / 磨损 / 贴纸 / 更多槽位恒定后移一格，物品页签的悬停提示词同步精简为「检视」。

- **人物检视探员下拉框（九平台）**：点击人物检视钮进入人物模式后，工具栏按钮右侧同行新增 CS2 探员行——「·<当前角色名>」标签 + 下拉箭头（`chevron.png` 字形，展开时上下翻转）；点箭头向上弹出角色面板（圆角深卡，与磨损 / 详情卡同一视觉语言），两个条目（维护者拍板收敛）：**自己**（观者自己的皮肤，默认）/ **默认皮肤**（原版默认角色），悬停行白色高亮、当前角色带「·」标记与白色文字；点选即切换预览角色的皮肤，且**跨屏保持**（与 CS2 的探员选择一致）。皮肤切换按时代分两族：1.21.1 / 26.x 六线覆写 `AbstractClientPlayer.getSkin()`（`PlayerSkin` record 一并带走纹理 / 瘦臂 / 披风 / 鞘翅），1.18.2 / 1.20.1 两线覆写 `getSkinTextureLocation()` + `getModelName()` + `getCloakTextureLocation()`（该两代无 PlayerSkin；默认皮肤无披风，选中「默认皮肤」时观者自己的披风暂不渲染——CS2 探员同样无披风）；切换靠固定 UUID 命中 `DefaultPlayerSkin` 的默认皮肤槽（`floorMod(hashCode, 18)` 映射自 1.18.2 起全代通用，javap 逐代实证）。面板打开期间整屏点击先归面板（点外即收），Esc 先收面板再关屏；离开人物模式（物品页签 / 手套回落 / F 键 / EF 接管 / 翻件 / 关屏）展开态一并复位。EF 战斗检视接管人物钮期间探员行不显示（EF 战斗人形无探员变体）；26.x 五线无手套位，探员行锚在「更多」钮右侧。**服务器模式追加在线玩家条目**：连服时面板在两个固定条目下方按名字典序列出服务器其他在线玩家（自己除外，「自己」条目已覆盖），点选即加载该玩家的皮肤（纹理 / 瘦臂 / 披风按其真实外观整体切换）；选择**跨屏保持**，皮肤**逐帧实时读**（随源更新，自动跟随 CustomSkinLoader 等皮肤模组的异步换肤与玩家重登换肤），退服后回落到**最后一次所见外观**的本地快照（名字同样保持显示）；单人世界无其他玩家时面板保持两行。条目多时面板行数按工具栏上方空间钳制，滚轮在面板内滚动翻页（展开期间面板独占滚轮）。**皮肤模组兼容**：CustomSkinLoader（其劫持点 `SkinManager.registerSkins` 的解析结果回流 `PlayerInfo`，实时读天然吃到 CSL 皮肤）与 Skin Layers 3D（模型级换件，预览载体经原版 `EntityRenderDispatcher`→玩家渲染器管线渲染，3D 皮肤层自动随预览生效）均免适配直接可用。**排版对齐 CS2**：人物模式开启时探员行不再静态挂在整排按钮右侧，而是从人物钮旁**向右撑开**（约 130ms 缓动）——「·<角色名>」标签先就位，下拉箭头与细竖分隔线随撑开滑动，把右侧磨损 ⓘ / 贴纸 / 更多钮**向右挤开**（渲染 / 悬停 / 点击 / 面板锚点走同一套几何，动画全程可点）；退出人物模式（含 EF 接管）反向收拢复原。**按钮选择页面而非切换（CS2 语义）**：再次点击已所在页的按钮不再回退到物品检视——人物模式期间再点人物钮保持人物页，EF 战斗检视接管期间再点同理不再关闭，退回物品检视改由点物品页签钮（或 Esc / 关屏）完成；磨损 ⓘ 与详情卡是浮层面板开关（再点收起），不属页面切换。

- **CS2 对齐打磨批次（九平台）**：整屏背景压暗至 CS2 容器页暗度（主题灰背板 30%→**55%**——世界仍在但明显退后，1.21.1/26.x 线叠加既有菜单模糊、1.20.1/1.18.2 无模糊线靠压暗保证文字可读）；开箱屏打开期间**屏蔽原版方块选中框**（准星所指箱子方块的白色线框不再透过背景穿进 UI；1.18.2 事件不可取消、fabric 无对应事件，两线靠压暗兜底）；网格物品名改**品质色**（与格底色条同色，无档位物品保持浅灰），金色特殊格标签染金色；「金色」格叫法换 CS2 官方「**★ 罕见的特殊物品 ★**」（★ Rare Special Item ★），标题**居中于金格**（箱屏网格与终端启动页两处）；开启按钮带**价格**——箱子 JSON 配置了 `open_cost` 时按钮显示「开启 · N 点数」（与 `OPEN · N AP`，数据与服务端扣费同源，未配置保持纯「开启」）。

- **CS2 对齐界面批次（九平台）**：箱子预览页与终端启动页的物品网格单元改 CS2 形态——品质色条从左侧竖条改为**底边 3px 横条**（特殊金格同形）；网格悬浮反馈：悬停格高亮 + 轻量 tick 音（进入新格子触发，复用开卷轴音效降音升调）；列表分隔线改 CS2 仪式感形态——「开启并获得以下之一」居中骑线（两端分段线），保底提示右对齐到页码左侧，终端启动页「物品：」同样居中骑线；检视页新增 **lore 风味文本区**（物品的 lore 逐行居中显示在底部分隔线上方、随入场淡入，上限 6 行，26.x/1.21.1 线走 `DataComponents.LORE` styledLines 保留原样式、1.20.1/1.18.2 走 NBT `display.Lore` JSON 解析失败回退裸串）；检视页「更多」面板（原附魔名卡片）扩为**详情卡**——从箱子预览页右键检视进入时附带来源箱 id，面板末行显示该物品的**逐物品出现概率**（与 JEI/服务端 roll 同源 `BoxOdds`，`hide_odds` 配置或来源箱未知时省略；仅附魔或仅概率也弹卡，「更多」按钮相应点亮）；箱子预览页分隔行右端新增 CS2 同款**「检视物品」文字入口**（悬停亮白 + 下划线，点击打开 **CS2 同款浏览检视**：从头逐件翻看全箱内容，走同一检视屏并带来源箱 id）——浏览检视从箱内**第一件**开始检视，两侧贴边**「<」「>」箭头**切上一件/下一件（悬停亮白；**首尾循环**——第一件向左到末件、末件向右回第一件），顶部居中头行「**正在检视 <箱名> i/n**」，箭头旁显示**邻件预览**（按循环取邻件：邻件名 + 品质色点，档位色优先走来源箱配置色）；切换时逐件重建懒状态（lore / 附魔行 / 概率行重算、详情卡收起、停唱片音乐）并伴轻量 tick 音；档位名换 CS2 官方中文叫法（消费级/工业级/军规级/受限级/保密级，与终端机既有 rarity 文案对齐，自定义档位仍走「等级 %s」）。全部改动经锚点断言镜像脚本同步八平台，逐平台真编译绿。

- **检视页附魔名面板（九平台）**：检视页渲染附魔物品时，工具栏「更多」按钮弹出附魔名卡片——逐行显示每条附魔的完整名称（名称 + 等级，与物品 tooltip 同源 `getFullname`，诅咒附魔保持红色样式），卡片锚定在「更多」按钮上方、与磨损 ⓘ 面板同一卡片视觉语言（1.21.1 线带开合缓动动画，1.20.1/1.18.2/forge 26.x 沿用各自既有的静态面板形态），按钮激活时亮下划线；附魔卡片与磨损卡片互斥（开一张关另一张）；无附魔物品时按钮保持惰性（「更多」此前全线无点击分支，属死钮复活）。附魔读取按时代分线：1.18.2/1.20.1 走 `EnchantmentHelper.getEnchantments`（带附魔书分支，存储附魔同源可见）、1.21.1/fabric/26.x 走 `getEnchantmentsForCrafting` + `DataComponents.STORED_ENCHANTMENTS` 双组件合并（附魔书的附魔存于独立组件，仅读 crafting 源会漏书）+ 静态 `Enchantment.getFullname(Holder, level)`（javap 逐代实证）。

### 新增（玩法）

- **Trade Up 升级合成（RP-01，九平台）**：CS:GO「N 换 1」——N 件同档盖章物品合成 1 件高一档物品，产出从来源箱的目标档物品池按权重掷取（保底不参与），磨损/随机附魔照常掷取，产出携带档位与来源箱印记（`csgobox:grade` / `csgobox:box_id`，开箱、批量、终端购买三路奖励现已盖来源箱章）。原版合成格交付：3x3 满格 9 件（数量可配 5 或 9，受合成格上限约束）；专属配方序列化器按四代 API 各自实现（26.x 的 `RecipeSerializer` 是 `(codec, streamCodec)` record、1.18.2 用 `SimpleRecipeSerializer`）。规则文件 `config/csbox/_tradeups.json`（可选，缺省 = 全档开启、目标 +1、同箱池内、数量 9；支持逐档开关/目标覆盖/跨箱开关），随 `/csbox reload` 热重载。loot_table 占位条目不进升级池（合成上下文无 Level，掷到即重掷）。合成预览独立掷骰、确认时服务端权威重掷。
- **掉落源扩展：钓鱼（RP-04 第一部分，九平台）**：箱子 JSON 新增可选 `fishing_rate`（0.0–1.0，缺省/0 = 不启用，向后兼容）——收竿时按箱独立掷骰，中奖箱子直接加入本次渔获；掷骰复用实体掉落线的 CSPRNG 静态随机源与全服掉率倍率。钩子逐平台实现：NeoForge 1.21.1/26.x 与 Forge 1.18.2/1.20.1/26.x 走各自的 `ItemFishedEvent`（追加 `getDrops()`），Fabric 无对应事件，经 `FishingHook.retrieve` 内 `LootTable.getRandomItems` 的 `@Redirect` 包裹追加（项目第二个 mixin）。逐箱 `BoxFishedEvent`（可取消 / 可改率）在掷骰前触发。结构/宝箱战利品源（RP-04 第二部分）随后落地，见下条。
- **掉落源扩展：宝箱/结构战利品（RP-04 第二部分，九平台）**：箱子 JSON 新增可选 `chest_rate`（0.0–1.0，缺省/0 = 不启用，向后兼容）——右键点击**尚未开启过**的原版随机容器（地牢/村庄箱子、木桶、发射器等）时逐箱掷骰，中奖箱子以掉落物形式生成在容器方块处；容器真被打开（原版填充并清空战利品表）后不再触发，即天然防刷闸（潜行右键同样跳过）。掷骰复用实体掉落线的 CSPRNG 静态随机源与全服掉率倍率。钩子逐平台实现：NeoForge/Forge 各线走 `PlayerInteractEvent.RightClickBlock`（1.18.2 线 `getWorld()` 且 `getEntity()` 返回 `Entity` 需收窄），Fabric 走 `UseBlockCallback`（恒 PASS）。首开守卫按时代分线：26.x / 1.21.1 / fabric 用 `RandomizableContainer.getLootTable() != null` 接口判定；1.18.2 / 1.20.1 无公开 getter，改查持久化 NBT——`RandomizableContainerBlockEntity.saveWithoutMetadata().contains("LootTable")`（javap 实证 `saveWithoutMetadata` → `saveAdditional` 虚分派 → `trySaveLootTable` 写标记，箱子 / 木桶 / 发射器全覆盖）。逐箱 `BoxChestEvent`（可取消 / 可改率）在掷骰前触发。网站编辑器：基本信息卡同步新增「宝箱掉率（chest_rate）」字段与范围校验（版本耦合，随本版本上线）。
- **库存存储组件 `csgobox:weapon_crate`（九平台）**：新增「库存存储组件」方块与物品（创造栏可见，拆块掉落内容物；2026-12-19 维护者指示建模并接入游戏，是「不新增方块」决议的唯一例外）——**只存箱子与终端机**，全格合计上限 1000 件，同种条目无限叠加；终端按所属箱定义归一（uid / 所有者剥离）后同叠。大箱子 54 格分页（通用 54 型）、箱名搜索（大小写不敏感子串）、页码箭头 + 滚轮翻页、容量读数、缩写自缩放计数（`<1000` 原样，k/w/m 保留一位小数）与每格「已存储：N 个」tooltip。**服务端权威**：计数快照走 `PacketStorageState`（突破原版 99 槽同步上限）、视图操作走 `PacketStorageView`，格子点击由服务端整形，计数经 NBT / ValueOutput 手写持久化。规则内核在 `common/storage/`（`StorageRules` / `StorageCountFormat` + 单测），`forge_1_20_1` 有 GameTest 覆盖（同种合并 / 终端归一 / 上限 / 搜索 / 包往返 / 点击 / 拆块掉落）。

- **KubeJS 事件扩充（RP-05，九平台四套总线形态）**：`GradeRolledEvent`（档位落定通知，单开 + 批量逐件）、`PityTriggerEvent`（保底到期强制掷骰的离散时刻：单开保底 + 批量 first_open；批量中途连击算术不触发）、`DropRateEvent`（每次实体死亡掉落评估的全局倍率钩，缺省 = 配置值零行为变化，`setRate(0)` 即全局关闭；逐箱 `BoxEntityDropEvent` 覆盖槽保持叠加）、`TradeUpAttemptEvent`（升级合成服务端否决钩，配方无玩家上下文已注明）。`docs/KUBEJS-EVENTS.md` 事件表与脚本示例同步。

- **箱子 / 价格的存档·服务器生效范围（九平台）**：箱子 JSON（终端机同用）新增可选顶层字段 `scope`——`"only"` 白名单、`"except"` 黑名单，不写即全局生效，**旧配置无需任何改动**。当前存档 / 服务器的标识 = 可选的 `config/csbox/_server.json` 显式 `id`（样例 `docs/examples/_server.json`）+ 自动识别（世界文件夹名，单人另加存档显示名），`/csbox scope`（权限同 `info`）打印全部标识供照抄。带 `scope` 且不在此范围的箱子在读取阶段直接跳过：不注册、不进解析缓存、不产生缺模组 / 未定价噪音，`/csbox validate` 提示「本服不在生效范围」；写坏的 `scope`（`only` 与 `except` 并存、空列表、空串、非字符串）按校验错误拒载，不会被放宽成全局。`_prices.json` 新增**多档价 / 限域价**：同一物品可写多条价格，`{"price": 120, "scope": {"only": ["skyblock-1"]}}` 只在命中的存档 / 服务器生效，不带 `scope` 的档是其余情况的默认价（首个命中 > 默认 > 未定价）；两个数字的数组仍是范围价，旧写法的解析结果与哈希不变。联机**进服自动落盘**：进入专用服务器时客户端把服务器生效的箱子文件与价格表存进本地 `config/csbox/`——箱子副本与拉取来的价格条目全部标记为仅该服生效（回到单机不生效），本地同名文件永不覆盖、本地已有的价格键不改动、只追加本地缺失的键，确有写入时聊天栏提示一行。网站编辑器：基本信息卡新增「生效范围」，价格页每行新增「多档/限域」高级 JSON 编辑框（带新写法的文件导入后原样往返）；`scripts/check-ids.py` 与 `scripts/merge-prices.py` 认新形态。**老版本模组不认识这些写法**（`scope` 报未知字段并按全局生效、多档价当非法条目丢弃），带新写法的配置请勿交给老版本读取。说明见 `docs/CONFIGURATION.md` §3.9。

### 修复

- **无 TACZ 环境开拆解台崩溃（v1_21_1 / forge_1_20_1 / fabric_1_21_1）**：2.1.0 起 `AnimRenderOps` 与 `ItemPreviewStrategies` 直接持有 `com.tacz.*` 类型签名（`BedrockModel` / `BedrockGunModel` / `GunDisplayInstance` 等），JVM 在类验证阶段就解析 `BedrockAmmoModel`→`BedrockModel` 等跨类型可赋值性，未装 TACZ 的客户端一碰`AnimRenderOps`（含 `ArmoryRecyclerScreen.renderBg` 的 `blitTextured`）即 `NoClassDefFoundError: com/tacz/guns/client/model/bedrock/BedrockModel` 崩溃。修法：TACZ 预览代码整体移入 `utils/TaczPreviewImpl`（唯一含 `com.tacz` 引用的类），`utils/TaczPreview` 中立门面按 `ModList`/`FabricLoader` 闸门延迟加载；`AnimRenderOps` / `ItemPreviewStrategies` 的字节码现为 0 个 `com/tacz` 引用。（源码曾声称「TACZ 引用都在 gate 之后」，但类验证期的可赋值性解析发生在方法执行之前，旧 gate 无效。）

- **Curios 类型从热类 `AnimRenderOps` 中隔离（v1_21_1 / forge_1_20_1）**：全平台可选依赖审计（九平台 compileOnly/modCompileOnly × import + 全量引用扫描 + javap 字节码参数位扫描 + JVM 验证器形状实验）确认：除 TACZ 外，唯一挂在热类签名上的可选模组类型是 Curios——`AnimRenderOps` 的 Curios 穿戴预览直接持有 `CuriosApi`/`CuriosRendererRegistry`/`ISlotType`/`ICuriosItemHandler`/`ICurioStacksHandler`/`IDynamicStackHandler` 六个类型。它目前不会崩（全部是可验证期安全形状：缺失 owner 调用、同类型 receiver、泛型擦除；2.1.0 崩溃 jar 的 javap 显示 Curios 方法排在触发 TACZ 崩溃的方法之前、已先通过类验证），但违反「热类不得带可选模组类型」的纪律。现按 TACZ 同款模式整体移入 `utils/CuriosPreviewImpl`（唯一含 `top.theillusivec4` 引用的类），经中立门面 `utils/CuriosPreview` 的 `ModList.isLoaded("curios")` 闸门调用；`AnimRenderOps` / `ItemPreviewStrategies` / `CuriosPreview` 的编译产物现为 0 个 `top/theillusivec4` 常量池引用（javap 验证，两平台各 60 个引用全部落在 `CuriosPreviewImpl`）。armor/person-held 两条玩家载体路径经 `CuriosPreview.playerCarrier` 共享载体（无 Curios 时照常建载体、仅跳过 Curios 槽装配），槽位清理经 `CuriosPreview.clearWearables`（无 Curios 时空操作），行为与改前逐字等价。

- **检视状态泄漏两处（检视批）**：浏览翻页不再遗留 EF 战斗检视——EF 检视组件绑定开页时的武器，翻页切件后旧武器姿态残留在检视区，现翻页即停战斗检视（forge_1_20_1 / v1_21_1）；TACZ 第一人称检视动画结束后回到检视页**原浏览位置**——第一人称会话携带检视页快照（浏览列表 / 序号 / 来源箱 id），动画结束按快照复原，不再退回第一件（forge_1_20_1 / v1_21_1 / fabric_1_21_1 / forge_1_18_2）。

- **多钥匙 any-of 客户端门禁七平台补齐（2.1.0 遗留镜像债）**：同步包 `PacketSyncBoxItems` 在七平台补携带 `acceptedKeys` 全列表（wire 上限 `MAX_KEYS+1`），开箱屏门禁/钥匙计数、批量总览计数改按全列表——此前七平台客户端只认主钥匙，只持 any-of 备用钥匙时显示「未找到钥匙」拒绝发包（服务端本会接受）。legacy 批量总览屏顺带补齐盔甲槽位键计数（1.20.1/1.18.2 原本漏扫，双计防护已按段位规避）。
- **箱子 tooltip 钥匙行（九平台）**：需要钥匙的箱子在 tooltip 新增钥匙行（单钥匙 `Key: %s`、多钥匙 any-of `Key (any of): %s`），中英双语。
- **组件时代 `BoxItemCodec` 接入 `RegistryOps`（1.21.1 / fabric / 26.x 六平台）**：`decodeComponents`、legacy `tag` 转组件以及 `serializeItemStack`（`/csbox nbt hand` / `nbt look`）在服务端已就绪时改用 `server.registryAccess().createSerializationContext(JsonOps/NbtOps)`（启动前及无头单测回退裸 `JsonOps`/`NbtOps`），修复 `minecraft:enchantments` / `minecraft:stored_enchantments` 等动态注册表组件在箱子 JSON 解析与导出时报 `Can't access registry` 被静默丢弃的问题；`BoxJsonCore` 同步新增 `clearCache()`，六个平台在 `onServerStarting` / `onServerStopping` 清空解析缓存，避免单人切换世界时跨 `RegistryAccess` 复用旧 `Holder` 导致同步崩溃。
- **裸串文本宽容化（九平台 + NBT 两线）**：`custom_name` / `item_name` / `lore` 的值若是裸字符串（非 JSON 文档形态）自动包层为 `{"text": ...}`——原版 FLAT codec 语义要求文档形态，裸串此前靠解码器宽松碰巧存活；NBT 时代对 `display.Name` / `display.Lore` 字符串做同语义包层。文档形输入逐字节原样放行（common `TextComponentTolerance` 单点判定 + 14 用例）。
- **开箱统计归位原版统计页（九平台，2026-12-13 决议）**：开箱 / 终端购买计数只经既有的原版自定义统计展示——`stat.csgobox.opened_boxes`（「开启的 CS 箱子数」）与 `stat.csgobox.terminal_buys`（「终端机购买次数」）在 Minecraft 统计页「自定义」分类可见，随原版玩家数据持久化；不提供独立统计命令，也不维护第二套统计存储（开发期曾实现的 `/csbox stats` / `/csbox top` / 排行榜持久化内核已整体移除，未随任何发布版本交付）。

### 修复（经济）

- **拆解台变体定价（九平台）**：回收台输入定价接入 `_prices.json` 的 `id#变体` 子键——4 个 TACZ 平台的堆栈侧变体读取补 `AttachmentId`（GunId → AmmoId → AttachmentId → VariantId 优先级，对齐定价内核）；26.x 四平台此前恒按裸物品 id 计价，现读取 `custom_data` 变体标记。终端机与拆解台对同一件变体物品的定价口径一致。

### 工程

- **测试管线加固（静态门禁批）**：新增 `scripts/preflight.sh` 一键门禁（默认 11 道，
  秒级；`--with-gradle` 追加单测与架构约束）与五个新门禁——
  ① **热类可选模组引用**（`check-hot-class-refs.py`：源码白名单 + 字节码常量池
  斜杠形态；固化 2.1.0「未装 TACZ 开拆解台崩溃」类，反射字符串显式放行）；
  ② **语言键集与占位符**（`check-lang-parity.py`：缺键/重复键/`%s` 数量漂移）；
  ③ **时代副本**（`check-era-resources.py`：common 单数 / 旧 Forge 复数 /
  26.x 五平台裸串，固化武器箱「四份副本」要求）；
  ④ **发布 jar 内容与陈旧**（`check-jar-contents.py`：元数据/版本注入/关键资源/
  jar 旧于源码，固化 2026-12-23 fabric 陈旧 jar 缺资源事故）；
  ⑤ **物品模型定义与贴图引用**（`check-item-definitions.py`：26.x 五平台
  `assets/<ns>/items/` 集合一致、模型与贴图引用必须解析，固化「紫黑图标」类）。
  配套 `scripts/check-gates-selftest.py` 负向自测（23 用例：每道门禁必须拒绝
  它的坏夹具），并接入 CI（`common-test` 五道 + `build` 矩阵 assemble 后
  jar 内容与字节码热类检查）。common 单测补 4 例（计数缩写截断/负数/容量边界/
  搜索空值）。LiveCheck 武器箱 E2E 扩为短 soak（默认 3 轮存取 + 5 次开关屏，
  `CSBOX_SOAK_ROUNDS` / `CSBOX_SOAK_REOPENS` 可调）。

- **26.x 配方裸串副本补齐（五平台，2026-12-23 CI 实证）**：CI GameTest 日志发现
  `v26_1_2` / `v26_2` 的 GameTest 服务器与 `forge_26_1_2` / `forge_26_2` 客户端对
  `data/csgobox/recipe/` 的 8 份 vanilla 配方全部报 `Couldn't parse data file`
  （`{"item": ...}` 对象形态在 26.x vanilla Ingredient codec 上解析失败；此前只有
  `fabric_26_1_2` 有裸串副本）→ 四个 26.x 模块各补 8 份与 fabric 逐字节一致的裸串
  副本（`trade_up` 走自家 codec 不拷）；`check-era-resources.py` 扩展为五平台全查
  （含 smithing 的 template/base/addition 槽位），`check-gates-selftest.py` 新增
  2 条负向用例（25/25 通过）。

- **Forge 26.x pack.mcmeta 修复（2026-12-23 Forge livecheck 实证）**：`forge_26_1_2` /
  `forge_26_2` 的 `pack.mcmeta` 误用 `min_format`/`max_format`（合计 6 字段），而 26.x
  资源包格式 <82 只承认 `pack_format` + `supported_formats`——Forge 26.x 资源重载于是
  中途失败，进世界后第一次战利品/方块掉落报 `Can not retrieve LootModifierManager
  until resources have loaded once` 崩溃（NeoForge 容忍该字段，故 CI/GameTest 未暴露）。
  两平台改为与 `v26_1_2` 相同的 `supported_formats: [80,80]` / `[81,81]`；
  `check-era-resources.py` 新增五平台 26.x `pack.mcmeta` 门禁（缺 `supported_formats` /
  含 min_format/max_format / pack_format 与 gradle.properties 不一致均判失败），
  `check-gates-selftest.py` 新增 1 条负向用例（26/26 PASS）。修后 Forge 26.x dev
  livecheck：forge_26_1_2 9/9、forge_26_2 8/8 全过（此前分别 0/8、1/8）。
  修复后用 `--quickPlaySingleplayer` 另做 probe：`forge_26_2` 进世界 20s 稳定无崩溃，
  确认根因是 pack.mcmeta 而非 quick-play；livecheck harness 仍改走菜单导航（稳妥），
  forge_26_1_2 默认排除第三方 dev 不兼容的 `rechiseled` / `movingelevators`，
  universal LiveBridge 补 `pack.mcmeta`。

- **`/csbox give` 客户端不刷新修复（fabric_1_21_1）**：`CsboxCommandCore.giveBox` 只做
  `inventory.add()` 没有广播当前容器菜单，Fabric 单机（集成服）下服务端已发但客户端
  物品栏直到重登才显示（livecheck 八平台矩阵唯一 FAIL）。现按 vanilla `/give` 的做法在
  发放后调用 `player.containerMenu.broadcastChanges()`；fabric_1_21_1 livecheck 复跑
  该断言 PASS（8/8）。

- **测试管线第二批（运行时探针 + 缓存自检）**：`forge_1_20_1` GameTest 增
  **gt15 存储包负向边界**（超长 query 解码拒绝 / 负页号拒绝 / 55 格页在分配前
  拒绝 / 54 格与 >99 计数往返保真，**15/15 绿**）；common 增**属性测试**
  （概率内核 1000 轮、存储上限 5000 轮随机输入，固定种子）；LiveCheck sync 增
  **`S13 perf`**（服务端 MSPT/TPS、客户端 FPS、桥接读取延迟、武器箱开屏耗时）
  与 **`S15 视觉截图`**（真机帧缓冲抓图，存在 `scripts/livecheck/baselines/`
  基线时做像素差分；GDI `PrintWindow` 对 GL 窗口只返回白帧已实测排除，改由
  bridge 新增 `screenshot` 动作调用原版 `Screenshot.grab` 取真实帧）；新增
  `scripts/check-dev-cache.py`（launch classpath / mavenizer 仓库逐 zip 条目
  CRC 自检）——上线当天即抓出 `forge-1.20.1-47.4.22.jar` 的
  `DropperBlockEntity.class` CRC 损坏（GameTest 崩在 vanilla
  `FireBlock.bootStrap` 的假象根因），按 sources jar 重编译该类修复后
  GameTest 恢复全绿。顺带修复 `run_all_versions.py` 的 `--skip-1.21.1`
  argparse dest 拼写 bug（脚本此前一启动就 `AttributeError`，九平台矩阵
  实际上从未跑通）。gt13 补**旧/敌对存档 NBT 容错**断言（无 `Entries` 键、
  count≤0 / 缺 Stack / 非可存物品、超上限 count 夹到 1000、重复 kind 合并），
  GameTest 15/15 保持绿。

- **发布产物默认瘦身 + `fabric_26_1_2` 构建步补齐**：`publish-stores.yml` 的全部 assemble 步骤接上既有的 `-Pslim` 开关（编译期剥离 LocalVariableTable，保留行号与源文件，崩溃堆栈可读性不变），实测同源码 A/B −9.7%~−10.2%/平台；同时修复一个既有缺陷——`fabric_26_1_2` 有两条 Modrinth/CurseForge 上传步骤、也出现在产物清单与计划打印里，但**从未被 assemble 过、也不在产物校验循环内**，发布时会因文件缺失失败，现补上构建步并把校验清单从八个改成九个。另记录 Loom 的一处例外：TinyRemapper 处理 record 类时会重建类定义并还原 LocalVariableTable（fabric_1_21_1 的 101 个 record 保留 LVT），收益仍完整。

- **终端机物品模型重制（九平台，2026-12-22）**：以 CS2「Dead Hand Terminal」官方图标为基准重做 `assets/csgobox/models/item/terminal.json` 与 `textures/item/terminal_palette.png`——七部件薄卡片结构（底盘 + 蓝面板上盖 + 深靛后侧导航带 + 左侧导轨 + 卡扣 + 黄铜铰链 + 琥珀色芯片），256×256 图集（16 texel/单位），新手绘内容：官方比例手印圆徽（40×54 像素稿）、两组刻线、右下芯片凹框、奶油色侧壁 + 蓝色饰条 + 深色端口槽，以及官方「平视斜俯」GUI 姿态（`display.gui` = `[40, 327, 0]`，露出上/南/东三面）。模型从 863 元素 / 1696 面 / 165 KB 压到 **7 元素 / 32 面 / 2.9 KB**（索引调色板图集 160 色 3.5 KB，合计 6.4 KB；2026-12-22 再压缩：JSON 去元素名/credit/默认 display 字段并把 `particle` 引用改成 `#0`、面纹理键用裸 `0`、UV 整数端点输出为整数；图集 160 色 MAXCOVERAGE+kmeans 量化，通道误差 ≤2/255），零重叠、零隐藏面、零浮点噪音。新增 `scripts/terminal-model/` 工具链（`spec.py` 单一几何来源、`paint_atlas.py` 图集绘制、`check_model.py` 校验、`render_preview.py` 软件渲染预览，纯 Python 无 MC 依赖）；旧的体素消隐脚本 `scripts/optimize-terminal-model.py` 与 `scripts/slim-trim-model-precision.py` 仅作历史留存，不再用于本模型。
- **终端机物品模型消隐合并（九平台，无损）**：`assets/csgobox/models/item/terminal.json` 是 Bedrock 体素几何机械转换的产物——1021 个元素、6126 个面，其中 **3302 个面（54%）被相邻体素完全遮住**，永远不可见。新增 `scripts/optimize-terminal-model.py` 从同一体素网格重建模型：按面邻接做消隐、沿三轴贪心合并同色同暴露状态的相邻长方体，元素 1021→863、面 6126→1696（27%）、JSON 434KB→165KB（jar 内压缩后 18.6KB→10.4KB）；结果 5372 个可见单位面与调色板取样**逐面完全一致**（脚本内置四边形集校验，另配独立实现的交叉验证器与三个负向测试）。调色板贴图无需改动——所有面只采样 30×30 纯色块，拉伸无色差。渲染侧同时减少约 4400 个面的提交量。同批 PNG 无损重编码（`scripts/slim-optimize-png.py`）再省 11.1 KB。

- **`scripts/test-scope-l4.sh` 生效范围 L4 自动化（八→九平台批次收尾）**：此前手搭的运行时验证固化为一条命令——dev 专用服（RCON 断言：标识键、外域箱过滤、零诊断噪音、validate）+ dev 客户端四腿实弹（`--quickPlay` 自动进服：首落盘日志计数与文件内容、重复进服零写入、服务器改配置 + `/csbox reload` 后刷新、单人存档拉取件惰性）；夹具随 `scripts/l4/fixtures/` 入库（含 `_server.json`、限域价格表、客户端预置件），脚本内置 dev 直连偶发握手冻结的重试策略与 trap 保护的现场还原（mods / 配置 / server.properties 暂存-还原）。测试期间抓到并修复 `WorldIdentity` 的 `.` 末段 bug（自动标识键恒失效，九平台同步）。

- **下架不可达检视模式代码（九平台）**：检视钮模式循环入口移除（见上文「检视钮绑死物品 3D 模型」）后的孤儿管线清理——生物大画幅切换字段与工具栏 `specialInspect` 恒假绿边管线（九平台）、拔刀连段检视类与策略分支 / AnimRenderOps 连段预览块（v1_21_1 / forge_1_20_1，架子预览保留）、唱片开关循环（八平台，播放半区转为上文「检视音频自动播放」）；净删约 2000 行。AnimRenderOps 内的生物预览动画驱动内核（约 380 行，自含休眠）暂保留，如需彻底删除另立批次。

- **三个零引用孤儿类删除（2026-12-13）**：`forge_1_18_2/emi/BoxEmiReload`（1.18.2 无 EMI 构建，`BoxEmiPlugin` 不存在故 `setRefresher` 永不被调用，而 `PacketSyncBoxDefinitions` 每个同步包仍会算一次全注册表 hashCode）、`forge_1_18_2/create/CreatePlatformItems`（1.18.2 的 Create 0.5.1 deployer API 与 6.x 不兼容，消费者 `DeployerBoxOpen` 未移植）、`fabric_1_21_1/create/CreatePlatformItems`（Create 无 Fabric 1.21.1 构建）——共 355 行，全仓零调用点，删除不改变任何行为。同批核验并**确认保留**的两处易误判件：`v1_21_1/block/entity/RecyclerAutomation`（`@EventBusSubscriber` 自动注册）、`AnimRenderOps` 生物预览动画内核（2026-12-05 拍板保留的休眠地基，`docs/AGENT-KNOWLEDGE/KEY-FILES.md` 有明文禁令）。

- **`forge_1_20_1` `checkDistSafety` 隐式依赖声明**：`merge-source-sets` 使探针路径与 `processResources` 输出目录重叠，Gradle 9 严格校验下两者同调用即失败——显式 `dependsOn` 后合并调用可用（CI 分步调用不受影响）。
- **`scripts/test-forge-1201.sh` 门禁脚本**：1.20.1 基线平台的 L0–L3 一键回归（clean 编译 / checkDistSafety / renameJar + SRG 字节码抽查 / 版本四同步 / AnimRenderOps 漂移 / 冒烟），形态对齐 2612/262 门禁脚本。
- **发布自动化（RP-10）**：`publish-stores.yml` 手动触发的 Modrinth / CurseForge 八产物上传工作流——默认 `dry_run=true` 只构建并打印计划；逐 jar 独立上传步保证 game-version 精确；changelog 自动抽取 CHANGELOG 对应段。需仓库预配 `MODRINTH_TOKEN` / `CURSEFORGE_TOKEN` secrets 与项目 id/slug variables。
- **平台漂移门禁增强**：`check-platform-drift.py` 归一化折叠家族包名（`v26_1_2|v26_2|forge_26_1_2|forge_26_2` → 占位符）——家族内以全限定名引用自身包（如 packet 里的 `BoxDefinition.MAX_KEYS`）不再计为漂移；同批清理 `v26_1_2` `BoxDefinition` 三份重复的 negotiation clamp 历史冗余。

## [2.1.0] - 2026-11-26

> 检视与预览大版本：模组预览管线重构（策略链统一 + 实体预览泛化 + 预览/检视音频两个开放接口）、Epic Fight / 拔刀剑 / TACZ 检视扩展、终端机 UI 优化批次（气泡真换行 / 滚动裁剪 / 交互修复）、`/csbox nbt look` 三类目标、Box JSON 解析内核下沉 common（净删约 4,968 行）、批量收编 20+ 模组数据包（森罗家族 / 七热门模组 / Point Blank / Daffa's Arsenal / Prefab 等）、村民矿物收购池随机化。配置格式向后兼容。

### 新增（检视/预览）

- **模组预览策略链统一（`v1_21_1` / `forge_1_20_1` / `fabric_1_21_1`）**：模组专属预览从 if 链下沉为 `utils/ItemPreviewStrategies` 策略链（package-private 接口，首匹配即接管；渲染方法体仍留 `AnimRenderOps` 包私有，era 管线单一归属地）；链序与原 if 链逐位对应，新模组适配今后 = 链上加策略类。SBP 精妙背包改壳策略（「正面朝外」yaw180 经 restPose 参数传入，门控随策略走）。附带拖拽姿态修复：共享模型骨骼残留态致首个包络 walk 偏心（TACZ fabric 枪械中心偏移，walk 前 `cleanAnimationTransform`）与 GUI y-flip 导致的枪械握把朝上（取消翻转对 + 镜像共轭拖拽）。
- **实体预览泛化（八平台）**：①同 id 实体约定——物品模型是平面生成贴图且物品 id 命中实体注册表（非食物）即按实体预览（原版白得矿车×6 / 盔甲架 / 末影水晶 / 画 / 三叉戟等）；②通用召唤容器策略——任何物品 `block_entity_data` 带可解析 `EntityType` 即实体预览（SBW 载具召唤箱约定，附属用自有命名空间自动覆盖；SBW 专属策略保留「实体 3D → 载具图标 → 箱 3D → 平面图标」降级链）；③方块背书平面贴图回退——放置后才有 3D 形态的模组食物（盘子/托盘/提篮类）按方块模型预览（整型属性拉满取满盘状态，唯 `bites` 计「已吃口数」归 0；底面足迹长方体规则 + 倚墙/悬出双条件守卫）；④BEWLR 物品 FIXED 重路由——`builtin/entity` 物品 3D 获得自动取景与居中；⑤平面贴图探测改整模 Z 板片判定（`ItemModelGenerator` 挤出体侧面毒化旧判定的二连败修复）；⑥探针 sink 双 buffer 免疫（先驱者蛋 Duplicate delegates 崩溃）；⑦拖拽枢轴三分支定版——方块背书=底面足迹长方体中心、平面雪碧图=格子中心、真 3D=raw 顶点包络盒中心（顶点中位数被装饰面片密度拽偏 2-5px 的方案退役）；⑧NeoForge 21.x 独有 `right_rotation` 第四步补齐（`v1_21_1` gui 矩阵链，漏掉则带非零 right_rotation 的模型枢轴全偏）。
- **检视页方块特效（`forge_1_20_1` + `v1_21_1`）**：检视页方块类掉落播放方块实体动画 + 粒子特效——假 Level 捕获 `addParticle`、反射 `makeParticle`（SRG 形状匹配免疫）、BER 探针并入取景包络；粒子寿命 `getLifetime` 自计拍，抛异常 BE 自动拉黑。
- **Epic Fight 战斗检视（`forge_1_20_1` + `v1_21_1`）**：装 Epic Fight 时检视钮借 EF 自家数据包编辑器预览器（`ModelPreviewer`，全程反射零编译期引用）渲染 biped 玩家模型（检视者自己皮肤）播放武器动画；命名空间门放开——不再只认 `epicfight:` 物品，任何带 EF WeaponCapability 的物品都命中（EF 默认数据包按 id 关键词给原版与模组武器发 capability，剑/斧/镐/铲/锄/三叉戟/弓/弩/盾全覆盖，工具走 `dig` 挖掘动画；弓/弩/盾与工具的动画 id 修正为 EF 注册名（此前误用 animmodels 子文件路径导致 EF 检视对弓静默不启动，2026-12-06 修复））；可检视分类 15 类（FIST 是模组「别按武器播动作」豁免声明，剔除——否则拔刀剑等被抢检视后人物对刀播空手连拳）；摆动扫描取景——独立 AnimationPlayer 预跑 + common `PreviewCameraFit` 按偏航逐项透视取景，显示区放大到工具栏以上且人物不超过旧版大小；**TACZ 检视挂起 EF 战斗态**——EF 非 vanilla 模式自绘第一人称手会挡住 TACZ 原生检视，现检视期间 `toVanillaMode(true)`、结束 `toEpicFightMode(true)`（仍处 EF 模式则拒绝启动）。
- **拔刀剑 Resharped 检视（`forge_1_20_1` + `v1_21_1`）**：出货态挂架形态预览（TEISR FIXED + `BladeStandEntity`，检视钮挂式/立式切换）+ **自家 MMD 连段检视**——检视钮三态循环（挂式/立式切换 → 连段播放 → 停止），只写刀状态（`comboSeq` / `lastActionTime`）+ 转发它自家的 `BladeMotionEvent`，不走会触发攻击逻辑的 `progressCombo`；刀身动作由拔刀剑渲染层读载体主手刀驱动、全身动作经 playerAnimator 库叠加；起手点击按它自家连段表注入 `L_CLICK` 输入指令。`v1_21_1` 侧刀状态走数据组件、输入指令走实体附件、连段注册表走 vanilla Registry。
- **TACZ 弹药/附件预览泛化 + staging 骨骼剪枝（`v1_21_1` / `forge_1_20_1` / `fabric_1_21_1`）**：非 IGun 的 TACZ 物品（弹药/附件）此前掉默认 BEWLR 重路由被全局 bufferSource 绕过探针 = 原尺度渲染，终端机弹药大图溢出预览框（卡片同病）——策略泛化匹配枪/弹药/附件三类，弹药/附件走 bedrock 模型直渲（`ClientAmmoIndex` / `ClientAttachmentIndex`）；枪包作者把动画 park 副本藏模型外（mg338 弹链挂 24 格外）污染 walk 包络把机枪缩成 ~1.5% 小点——父子骨骼变换后枢轴距离 >4 格剪全子树并渲染侧同步隐藏（57 枪中 43 把受益，正常枪零变化）；bedrock geo 语义坑：JSON pivot 是绝对模型坐标。
- **盔甲与 Curios 穿戴饰品预览（`forge_1_20_1` + `v1_21_1`）**：盔甲 = 共享 RemotePlayer 玩家载体 + `ArmorItem.getEquipmentSlot` 装槽（模组盔甲注册在 PlayerRenderer 的 layer 随之命中；载体失败降级平图标；动物盔甲未覆盖）；Curios 穿戴饰品三重门控（ICurio capability 在场 + 槽位标签接受 + 身体渲染器在册）经玩家载体穿戴渲染；两策略互清装备/curios 槽。
- **检视音频接口 v1 + 唱片检视音乐（八平台）**：检视页音乐开关对唱片类物品播放唱片音乐；第三方让任意物品接入检视音乐——代码 SPI（mcshared `api/audio`：`CsboxInspectAudioAPI.register` + `CsboxInspectAudioProvider`，priority 大者先）或零代码 JSON 声明（第三方 jar/资源包 `assets/<modid>/csgobox_inspect_audio/*.json`）；解析序 = provider → JSON 声明 → 内置 RecordItem。唱片类物品点检视钮即播/再点即停；第三方 provider/声明包装上即生效。
- **预览适配接口 v1（mcshared `api/preview`；三策略链平台全部接线）**：第三方两条接入通道——零代码 JSON 声明层（`assets/<modid>/csgobox_preview/*.json`：items / mode / entity / spawn_data / block / rest_pose / fit_boost / priority，F3+T 重扫）与代码 SPI（`CsboxPreviewAPI.register`，entity/block/raw 三形态）；解析序 = 代码 SPI → 内置策略链 → JSON 声明 → 默认路径；`rest_pose` 经 common Quat 合成进拖拽旋转、`fit_boost` 只乘 auto-fit 不动居中；5 个不接线平台 build.gradle 排除编译面。
- **TLM 车万女仆（`v1_21_1` + `forge_1_20_1`）**：魂符随机女仆 3D 实体预览（model_id 双时代键）、手办/坐垫存储件预览、扫把零代码同 id 命中；女仆探针枢轴改顶点中位数（不对称尾巴把 AABB 中点拉偏 19% 的修正）。
- **Create 蓝图结构预览（`v1_21_1` + `forge_1_20_1`）**：反射 Create 自己的 `SchematicItem.loadSchematic` + `SchematicRenderer` 管线渲染结构（零 Create 编译期引用；组件文件名必须带 `.nbt` 后缀否则静默空结构；>32768 方块 / 文件缺失降级平面图标并各带一次性日志）。

### 新增（命令与玩法）

- **`/csbox nbt look`（八平台）**：准星指向目标直接生成 items 条目 JSON——生物快照（剥 Pos / Motion / Rotation / UUID 回填 id）、方块实体、普通方块三者竞速最近者胜；`/csbox nbt` 手持物品 NBT 导出同批落地。
- **村民经济扩展（八平台）**：矿物收购池随机化（26.x 各 +2 条件/价格 provider、legacy 四平台各 +1）+ 箱子/终端机售卖池改注册表驱动。
- **变体定价钩子（common）**：`VariantId` 通用变体 id 解析（`id#变体` 子键泛化，覆盖 TACZ `id#GunId|AmmoId` 等形态）+ Point Blank / Daffa's Arsenal 附件 id 定价内核（`PriceTable` 单点）。

### 新增（联动数据包）

- **森罗家族（Kaleidoscope Cookery）10 件套**：10 附属双线 jar 考古，双版本共有 id 才入包。
- **七热门模组包（+413 价键）**：灾变 / Alex's Mobs+Caves / 暮色森林 / SimplySwords / 斯巴达武器盾 / Artifacts / Cobblemon——id 全部经发布 jar `models/item` × zh_cn lang 交叉实测；KFF 系两包 dev 不可联测、数据照常交付。
- **Point Blank（147 价键）+ Daffa's Arsenal（81 价键）**：PB 零代码判定（separate_transforms 同构 SBW）；`requires` 写错整箱跳过的教训写入 README。
- **Prefab / 拔刀剑 Resharped / Create（含 aeronautics）/ Immersive Aircraft / Modular Golems / Kaleidoscope Cookery** 各 1-2 包；`scripts/merge-prices.py`（价格片段幂等合并、既有键优先）与 `scripts/check-ids.py` 补 tag 对象形式（forge 1.20.1 JSON NBT 写法）。

### 重构

- **Box JSON 解析内核下沉 common（八平台）**：目录扫描 / SHA-256 解析缓存 / LoadError 诊断 / 价格表装载 / v2.x 全字段解析 / 档位与 pity 校验 / validate 回滚收进 `common/box/loader/BoxJsonCore`（纯 Java 零 MC import，14 用例直测）；八平台 `BoxJsonLoader` 变薄壳（era 钩子接线 + `ParsedBox`→Builder 映射）；外部公开面不变；净删约 4,968 行。
- **检视屏拆组件（`forge_1_20_1`，`v1_21_1` 随连段检视镜像）**：`CsLookItemScreen` 拆 LookLayout / LookSceneryRig / LookToolbar / LookWearCard + common `PreviewCameraFit`（透视取景，单测覆盖）。

### 修复

- **多钥匙 any-of 客户端全盲（`v1_21_1` 先行，镜像待做）**：`keys` 多钥匙只做完了服务端——物品预览同步包只携带主钥匙，开箱屏门禁、钥匙计数、批量总览计数全只认主钥匙 id，玩家只持有 any-of 备用钥匙时客户端显示「未找到钥匙」拒绝发包（服务端本会接受）。修法 = 同步包 `BoxData` 增带 acceptedKeys 全列表（主钥匙在首，wire 上限 `MAX_KEYS+1`），开箱屏门禁/计数、批量总览计数改按全列表；任何 accepted id 命中即放行，槽位覆盖（背包+盔甲+副手）与「箱子不是钥匙」排除与服务端 `tryConsumeKeys` 语义一致。
- **多人箱子定义同步名字掉色（`forge_1_20_1` / `forge_1_18_2`）**：1.20.1/1.18.2 的 `TextColor` 组件 JSON 解码拒收 ARGB hex（`>#FFFFFF`），彩色箱子名经 `PacketSyncBoxDefinitions` 同步到客户端后颜色被静默剥掉（专用服下 tooltip/概率页名称无色）——同步包在组件旁携带原始 ARGB int、读回时 `withColor` 还原；由新增的 GameTest 同步往返用例实测抓出。
- **金色格虚拟格叠画（八平台）**：grade5 金格恰满页时叠画到最后一格物品上——renderableCount 预留格位 + goldLabel 条件守卫，页码骑到标题头；工具栏两布局图标内容盒各归各位（7 平台镜像）。
- **终端机 UI 优化批次（八平台）**：聊天气泡真换行（≤3 行、宽 82%、省略号收尾）、系统消息 ≤2 行、垂直间距拉大；报价卡片 2D 图标按缩略格短边取景（不再压住卡片边框与稀有度条）；滚动聊天区 scissor 裁剪（滚动时图标穿透图层修复）；检视胶囊悬停高亮与点击同矩形、3D 拖拽改圆形命中（只在光晕附近生效）、关闭钮点击区对齐、ESC 先关批量上限下拉、`drawSpacedText` 每帧矩阵分配减负（单次 pose push，语义逐位保留）。
- **终端机 3D 拖拽轴映射（八平台）**：拖拽方向与视觉旋转轴一致。
- **检视/风景屏期间取消整个 GUI（forge 1.20.1 / 1.18.2）**：第一人称手等 HUD 元素不再叠画在检视屏上。
- **检视钮归并 + 2D 图标深度（八平台）**：全部检视收进按钮 0（EF→mob→刀架→TACZ FP 优先级，每物品实为专属开关）、工具栏 6→4；2D 网格图标深度排序与 26.x clearDepth 深度遮挡修复（26.x PIP no-op 保留）。
- **终端机报价名称牌镜像漂移（`v1_21_1` / `fabric_1_21_1`）**：漏换 `nameFor` 的镜像漂移修正，皮名池死码清除。
- **box-editor**：草稿按玩家自定义箱名标注、跨页签存储回声渲染不再调度保存、窄窗 priced 徽章折行修复、SNBT 字段编辑支持（含 186 用例测试）、schema-drift 覆盖门禁（新运行时字段必须补 probe）、CI 随 compat-packs 变更重部署 + 冒烟。

### 开发侧

- GameTest 集成测试 10→11 用例（六套件）：新增 `PacketSyncBoxDefinitions` 全注册表 wire 往返（`ofAll()` 服务端编码 → 客户端解码逐定义显式比较 + 报价上限保真；广播触发归 L4 双客户端运行时项）；编写须知补 equals 坑——`ItemStack` 全时代无 `equals`（走 `matches`）、`PityPolicy`/1.18.2 `MutableComponent` 无 `equals`，断言用套件内 `definitionsEqual` 显式比较器。
- 第三方 jar 重映射统一管线（`scripts/remap-1201.sh` 清单驱动 + 增量 tsrg 合并 + 工具指纹 stamp 缓存 + 官方映射门禁，模组专属字节码补丁管线内自动回补）；fabric dev 第三方模组部署套件（loader 0.19.5）；CI Curios 引导修复两笔；forge_1_18_2 dynamic eventbus 钉 5.0.7；KFF 系（create_jetpack / SimplySwords / Cobblemon）以「!」休眠件标记只构建不部署；Contributor Covenant 行为准则。

## [2.0.4] - 2026-11-08

> 平台扩张 + 玩法扩展批次：**新增 Fabric 1.21.1 与 Forge 1.18.2 两个平台**（多端总数 6 → 8，随本版首发），「卓越前线」（Superb Warfare）开箱级联动；**档位结构可配置**（顶层 `grades` 数组）并新增一批可选玩法字段（多钥匙 / 磨损区间 / 单开奖励 / 全服播报 / 时间窗 / 开箱费用 / 首开保底 / 终端谈判参数 / `/csbox upgrade` / 自定义音效）；五平台 GameTest 集成测试接入 CI 门禁；修复 1.18.2 / 1.20.1 共享数据包资源静默失效与一批军火商经济问题。配置格式向后兼容（新字段全部可选，缺省 = 旧行为）。

### 新增（平台）

- **`fabric_1_21_1`（Fabric 1.21.1，Loom 1.17.21 + Fabric Loader 0.16.14，Java 21）**：以 `v1_21_1` 为基准整模块移植（`scripts/port-fabric-1211.py` 机械转换 + 手工适配），覆盖开箱 / 批量开箱 / 终端机 / 拆解台 / 村民交易 / `/csbox` 全子命令；JEI / REI / EMI / Jade / WTHIT / Cloth Config / Mod Menu 均有 Fabric 构建并接入；TACZ 检视与 3D 枪械渲染经非官方移植 TaCZ: Refabricated 接入（`modCompileOnly` 由 Loom 重映射，运行时经 `FabricLoader.isModLoaded` 检测）。已知限制：dev 环境 Fabric Loader 钉 0.16.14 与 Refabricated 要求的 ≥0.17.2 冲突（生产环境不受影响）；1.21.1 Fabric 无 Create/TOP，对应功能不移植。详见 `docs/PORTING-fabric.md`。
- **`forge_1_18_2`（Forge 1.18.2-40.3.0，Java 17，ForgeGradle 7.0.31 + SRG renamer）**：以 `forge_1_20_1` 为基准回移；1.18.2 无 GuiGraphics，全部 GUI 为 PoseStack 重写（`AnimRenderOps` 吸收渲染原语）；JEI 10.x / REI 8.x / Jade 5.x / Cloth 6.x 接入，EMI/WTHIT/TOP 无 1.18.2 构建不移植；TACZ 为数据级联动（物品校验，编译期对包内签名桩 jar）。详见 `docs/PORTING-forge-1182.md`。
- 两个新平台接入 CI 矩阵（`build.yml` 8 平台全量编译 + 冒烟测试），并补齐 `v1_21_1` / `v26_2` 缺失的 `PlatformSmokeTest`（八平台齐备）。

### 新增（联动）

- **Superb Warfare（卓越前线）3D 预览（零依赖）**：`v1_21_1` / `forge_1_20_1` / `fabric_1_21_1` 的 `AnimRenderOps.renderItem3D` 新增命名空间门控分支（不引用任何 SBW 类），对其枪械改用 `ItemDisplayContext.FIXED`（展示框上下文）渲染真实 3D 模型（SBW 的 separate-transforms 模型在 GUI 透视只出 2D 图标），异常降级 2D。配套 `compat-packs/superb-warfare-pack/` 示范箱（物品 id 取自 0.8.9.2 发布 jar 实测）与 dev 测试环境脚本 `scripts/download-sbw-dev.sh`（SBW + Kotlin for Forge 5.12.0；5.8.0 与 NeoForge 21.1.248 的 FML 4.0.43 不兼容）。

### 新增（玩法）

- **可配置档位（顶层 `grades` 数组，八平台）**：箱子配置新增可选顶层 `"grades"` 数组（低→高），整体替代 `random` + `grade1..5` 五档结构——每档 `{id, name?, color?, weight?, items, stock?}`，1..`MAX_GRADES` 档自由定义；档位等级按位置推导（`BoxGrades.levelAt`：`size - index`，内部列表高→低），协议零改动（`GradeGroup` 逐档同步 id/name/color/weight，tooltip 概率行、开箱动画与 JEI/REI/EMI 概率分类自动跟随自定义档位）；自定义档位 `stock` 走新增的 `TierStockManager`（内存态限量，重启回满）；缺省 = 默认 5 档，legacy 行为不变；`saveToFile`（forge 线）对非 legacy 形态的箱子回写 `grades` 格式。`docs/box-schema/box.schema.json`、JSON Schema 校验器与 box-editor（schema/示例/版本元数据经 `scripts/sync-box-editor-data.py` 重生成进 `data.js`）同步支持。
- **玩法字段一批（全部可选、缺省 = 旧行为，八平台）**：`hide_odds`（隐藏概率行）/ `allow_bulk`（批量开箱门禁）/ `keys`（多钥匙 any-of，列表内任一钥匙匹配即可开箱）/ `wear:[min,max]`（掉落耐久物品按磨损区间扣损）/ `bonus{chance, mode:double|box}`（单开奖励：按几率双倍掉落或额外发放一个箱子）/ `announce_above`（开出达到指定档位的物品时全服播报）/ `available_from` / `available_until`（ISO-8601 时间窗，窗外拒绝开箱）/ `open_cost`（开箱额外扣除武库点数）/ `pity.first_open`（首开保底，内存态）/ `negotiation{rounds, timeout_minutes, price_bias}`（终端机谈判轮数 / 超时 / 价格偏置，服务端权威、零 wire 改动，`NegotiationModel.setParams` 按箱注入）/ `upgrade{target, consume}`（`/csbox upgrade` 把手中的箱子升档为 `target` 箱，消耗背包中手持箱的 `consume` 个副本——手持那份不计；全员可用）/ `sound`（自定义开箱音效，未知 id 播放时回退默认音）。JEI/REI/EMI 分类展示约束 / 折扣 / 保底 / 逐物品价格；`/csbox info` 展示新字段；lang 键（`grade_n`、播报、时间窗 / 开箱费用、upgrade 提示）中英双语。世界钟换算下沉 `mcshared/util/WorldClock`（game ticks × 50 → ms 唯一换算点，谈判倒计时 / 终端状态域专用）；NeoForge 26.x 开箱执行接缝 `OpenService.openSingle` 抽取（行为保持，`handleSingleOpen` 只剩传输层）。
- **展示页「更改检视时的风景」虚拟相机 + 主菜单式全景背景（八平台）**：打开展示页即把渲染相机（客户端本地 `minecraft:marker` 实体作相机载具，永不渲染、无 AI，原版旁观模式 `Minecraft.setCameraEntity` 机制，零 mixin）停到玩家脸前方（沿视线前移 0.5 格，`SCENERY_MOUNT_FORWARD` 可调，不再坐在头模型内部；挂载期间隐藏本地玩家模型并整体取消其实体渲染——原版隐形只挡身体模型、手持物与盔甲 layer 照画（会悬浮在全景画面，2026-11-15 L4 实测），取消经 `RenderLivingEvent.Pre`：26.x 渲染状态无实体引用、以插值位置精确匹配识别本地玩家，forge 26.x 以 boolean 返回值取消（新事件总线契约），fabric 无对应事件、为项目首个自研 mixin `PanoramaHideLocalPlayerMixin`（相机机制本身仍零 mixin），全景只展示世界、关屏恢复，已隐身状态如药水不受影响），背景像原版主菜单全景一样持续缓慢旋转——只转 yaw、位置零移动，速率对齐原版 `PanoramaRenderer`（`deltaTicks × 全景速度 × 0.1`，默认 100% 速度下 2°/秒 ≈ 180 秒一圈，反编译实证；`SCENERY_SPIN_DEG_PER_TICK` 可调）；工具栏图片按钮 = 相机从当前位置 60 tick easeOutCubic 缓动飞往随机取景点（玩家周围 8-20 格、按地表高度图 +2 格悬停，yaw 走最短弧、pitch 地平线 ±30° 内随机），到点后全景旋转继续。玩家自身视角与模型零改动、零 rotation 包，多人下其他玩家看不到你动；关屏（Esc / 返回 / 死亡 / 跳转第一人称检视）在 `removed()` 归还相机并丢弃载具。逐 tick 驱动 + 原版逐帧插值保证丝滑。平台差异：1.20.1 / 1.18.2 经 `addFreshEntity` 注册载具（`addEntity` 为 private），26.x 用 `create(level, EntitySpawnReason.COMMAND)`（26.2 常量位于 `EntityTypes`）、`getMinY` 与 `setPos` / `setYRot` / `setXRot`。
- **展示页「检视」生物动画（八平台）**：出货渲染为生物实体时（刷怪蛋 / 同 id 约定 / 召唤容器类掉落中的生物；盔甲架与载具除外——前者要保持装备展示姿势、后者非 LivingEntity），展示页工具栏「检视」按钮点击切换生物的行走进位 + 环顾动画：逐 client tick 直接驱动原版渲染器消费的动画字段——步幅沿 `WalkAnimationState.update` 同款 0.4 缓动（26.x 为三参 `update(target, 0.4, baby?3:1)`，1.18.2 无该类、走 `animationSpeed` / `animationPosition` 公有字段同公式）、头身以 `yHeadRot` / `yBodyRot` 双正弦叠加游走（±35° 主摆 + 12° 二次谐波、俯仰 ±12°，围绕实例自身 `yBodyRot` 保持中立位）、`tickCount++` 供呼吸 / 待机推进（GeckoLib 等按 tickCount 计时的模组待机动画随之播放）；实体本体永不 tick——AI / 粒子 / 音效零泄漏，拖拽旋转仍可用。26.x 经逐帧 `extractEntity` 渲染状态管线自动拾取，其余平台走原版逐帧插值。按钮仅在掉落真正走生物实体预览路径时生效（实体预览路径每次渲染打标记 `markPreviewMob`、开屏清除，防上一屏的生物误武装本屏按钮）；非生物掉落点击无效果。关屏 `removed()` 归位（停步、头回中立位），下次打开仍是冻结雕像。26.x 的「检视」按钮此前无任何点击接线（该系无 TACZ 集成），本次为其首个功能并在动画开启时补 active 下划线反馈；其余平台按钮语义不变。首版 L4 报告无动画，两根因均反编译实锤并修复：①刷怪蛋路径每帧重放 `entity.load`，而原版 `Entity.load` 每次调用按 tag 的 Rotation 重置 `yHeadRot` / `yBodyRot`（刷怪蛋 tag 无 Rotation = 每帧归零）——改为按类型记录上次应用的物品数据、`ItemStack.matches` 相同即跳过重放（同一帧内两个不同变体仍逐次应用，跨变体正确性不变）；②共享实例缓存 `ENTITY_PREVIEW_INSTANCES` 是 WeakHashMap 且 key 为每次新建的注册表 id 字符串（除弱引用外无人持有）——每次 GC 整条目被收走、下一帧静默重建全新实体（默认姿势 = 静止），动画驱动器驱动的是已不被渲染的旧实例，改强引用 HashMap（条目数按预览过的类型数有界、换世界后旧 level 条目在首次使用时替换）；另加两条一次性 INFO 诊断（`[csgobox] preview mob armed` / `preview mob anim`）供运行时验证。动画内容升级为**攻击/行走随机轮换**：3-7 秒变长片段交替「行走（步态 + 头部环顾）」与「攻击（站定面向观察者、镜像原版 `LivingEntity.tick` 挥击状态机——`swinging` / `swingTime` / `oAttackAnim` / `attackAnim` 公有字段 1.18.2~26.2 全线同名，挥击时长 6 tick 为新鲜实体恒定值（`getCurrentSwingDuration()` 在 1.18.2/1.20.1 为 private 故取常量），按每片段哈希节奏重新触发、`attackAnim` 0→5/6→0 斜坡即原版挥臂姿势与手持物 layer 的消费源）」；片段长度与挥击节奏经黄金比种子 + xorshift 整数混合从实体自身 tickCount 无状态推导——不存调度状态、GC 无关、确定性可复现；人形族模型播原版挥臂姿势，四足模型原版无挥臂姿势、以与挥击同步的低头前扑为可见攻击动作；关屏归位同步清挥击状态。**专属动作池再扩四位（维护者点名）**：羊低头吃草（驱动私有 `Sheep.eatAnimationTick`，`SheepModel`/`SheepFurModel` 经 `getHeadEatPositionScale` 下沉头部，40→36 渐入、保持、渐出——原版 `EatGrassGoal` 数值）、苦力怕膨胀闪白（驱动私有 `swell`/`oldSwell` 对，`CreeperRenderer` 经 `getSwelling` 泵缩放 + 白 overlay，升-保持-降永不引信、无爆炸）、末影人瞪视（public `setTarget(player)` 置同步 creepy 标记、null 清除，`EndermanRenderer` 拷入 `model.creepy`，无 tick 故无尖啸声）、唤魔者施法（public `setIsCastingSpell(FANGS/NONE)` 驱动同步数据 → `IllagerArmPose.SPELLCASTING` 举臂）；片段池按哈希选型（有专属动作的生物 30% 行走 / 30% 攻击 / 40% 专属，无则 50/50），专属片段同样站定面向观察者、头部中立（羊由模型下沉头部、苦力怕由渲染器泵体型）；`eatAnimationTick`/`swell`/`oldSwell` 为私有字段、反射一次性解析缓存（解析失败该动作静默降级为站立）；`IllagerSpell` 枚举在 NeoGradle 时代（1.21.1 + 26.x NeoForge）为 protected——施法调用反射按形状解析 `setIsCastingSpell` + 按名取 `FANGS`/`NONE`，Forge 时代（1.18.2/1.20.1/26.x Forge）枚举 public 直调；瞪视/施法的标记在窗口外逐 tick 幂等清除，关屏归位全清（含私有字段）。**主流动画库库级适配（加载模组即生效）**：GeckoLib/AzureLib 生物的攻击动画是 triggerAnim 触发型——攻击段对这两库实例改调 public `swing(MAIN_HAND)`（模组在 swing() 重写里 triggerAnim 自己的命名攻击动画，零逐模组代码，vanilla 生物保持纯字段驱动）；行走/待机无需任何桥——`GeoEntity.getTick` 直读 `Entity.tickCount`（动画时钟）、`GeoEntityRenderer` 经 `walkAnimation` 构造 `AnimationState.isMoving`（geckolib-neoforge-4.7.5 字节码实锤），本驱动的 tickCount 推进与步幅即天然覆盖；两库标记类 `Class.forName` 静默解析，库缺失自动降级为纯字段驱动。L4 二次复测报「点击检视不触发」，点击级 INFO 诊断一次复测即定位真断点：`preview mob armed` 在场而按钮 0 的 `inspect click` 零行——维护者点的是工具栏「检视人物模型」钮（全平台死钮），动画此前误接在从未被点的「检视武器模型」钮上。按维护者拍板收敛：动画开关只接在「检视人物模型」钮（index 2，两族新增分支）——生物掉落屏上该钮复活为切换钮，开启时下划线转绿（点击级 INFO 诊断仅为 L4 排障临时脚手架，断点定位后已拆除，随包发布的是两条一次性运营日志 `preview mob armed` / `preview mob anim`）；按钮 0（武器模型=默认 3D 拖拽预览，恒白下划线）与按钮 1（第一人称检视动画，无 TACZ 时无操作）行为保持原样；非生物物品该钮仍为死钮。

### 新增（测试）

- **五平台 GameTest 集成测试 + CI 门禁**：同一套 6 用例（config→registry 加载、单开 E2E 发放 / 消耗 / GRADE 印记 / 防连点、缺钥匙拒开、`pity.first_open` 保底、`max_per_player`、终端拒绝）跑在 v1_21_1 / v26_1_2 / v26_2 / forge_1_18_2 / forge_1_20_1，统一入口 `./gradlew :<module>:gameTestServer`（ForgeGradle 别名 → `runGameTestServer`，Loom → `runGametest`；exit 码 = 失败用例数）；CI 新增 `gametest.yml` 五平台矩阵门禁。三代注册机制分别适配：NeoForge 21.1 / Forge legacy 用 `@GameTestHolder` 注解扫描（per-loader 系统属性 `neoforge.*` vs `forge.enabledGameTestNamespaces`）；NeoForge 26.x 无注解扫描——`RegisterGameTestsEvent` + TEST_FUNCTION 注册表（`RegisterEvent`）+ 每用例独立 environment（= batch）；fabric 走 `fabric-gametest` entrypoint（套件已就位，dev 运行被上游 Loom officialMojangMappings 半重映射 bug 阻断——与 runServer 同因，暂不入 CI）。分时代结构模板（gzip，DataVersion 2975/3465/3955/4790/4903；1.18.2/1.20.1 复数 `structures/`，1.21.1/26.x 单数 `structure/`）；fixture 定价经 `ensureFixturePrices` 合并（规避 dev 价格表已存在时 `writeIfAbsent` 静默丢弃）。分层测试流程（L1 单测 → L5 渠道 soak）与编写须知见 `docs/TESTING-PIPELINE.md`。已知无覆盖：forge_26_1_2 / forge_26_2（上游 26.x 无 GameTest 注册路径）。

### 变更（移除）

- **本地教程系统整体移除（改纯在线版）**：包内不再内置教程文件，`config/csbox/` 不再生成 `_tutorial_v<版本>.md` / `_tutorial_v<版本>_zh_cn.md`（`writeTutorialIfMissing` / `refreshTutorials` 安装器删除；历史落盘的教程文件不清理，可手动删除）。教程内容只保留 Gitee 在线版（`docs/tutorials/`），由 `/csbox help` 的「在线教程」链接与模组详情页 Website（地球）按钮打开——运行时保持零网络外联（打开链接的是玩家浏览器，模组自身不做任何请求）。`/csbox reload tutorial` 子命令与死字段 `MODVERSION` 同步移除。
- **`/csbox tacz` 注册表浏览器移除**：`/csbox tacz list guns|ammo|attachments [...]` 子树与 `TaczList` 收集器整体删除（v2.0.1 引入；26.x 四平台从未包含，本版起八平台命令树完全一致）。TACZ 物品 / 变体 id 的发现改走 `/csbox editor` 内嵌的服务端注册表（装 TACZ 即含全部 `tacz:*` 条目进网页编辑器自动补全）与编辑器 TACZ 变体字段；`BoxItemCodec.validateTacz` 物品校验保留。净删约 2,200 行（4 平台 × CsboxCommand ~230 行 + TaczList ~330 行 + v1_21_1 的 `TaczListFormatTest` + 17 条 lang 键）。已知损失：headless 服务端控制台不再能枚举 TACZ id。
- **`/csbox help` 行清单补全**：新增 `validate` / `upgrade` 两行（`upgrade` 为本版新命令，此前帮助从未列出），移除 `tacz` 行。

### 修复

- **1.18.2 / 1.20.1 共享数据包资源静默失效（目录时代映射）**：1.21（24w21a）起数据包目录改单数（`recipe/` / `advancement/` / `loot_table/` / `structure/`），1.18.2 与 1.20.1 只读复数名——common 单源的配方、成就、战利品表与小屋结构 NBT 在这两平台全部静默失效。现两平台 `processResources` 生成时代映射副本：13 个成就（1.18.2 含终端机成交 / 破产触发器，`CriteriaTriggers` 注册补齐）、7 个配方（`icon`/`result` 的 `id`→`item` 字段翻译；1.18.2 `csgo_key3` 用旧 `minecraft:smithing` 格式，无 template 项）、军火商小屋战利品表与 6 个结构 NBT（1.20.1 小屋结构自此真正可生成；1.18.2 无数据包结构放置机制，维持降级说明）；同时排除 common 的死单数目录与 1.19+ 版式 worldgen JSON——1.18.2 此前 `structure_set` unbound 值会中断整个数据包加载（`Unbound values in registry worldgen/configured_structure_feature`）、村庄 `template_pool` 覆盖污染每次正常启动的注册表解析。common 保持单源，改共享配方后必须同步重生成两平台副本。
- **`#tag` 标签解析修复（八平台）**：不再复用携带错误的 `#tag` 解析结果（错误不再跨条目扩散）；裸 `#` 选择器按 NBT 字符串语义守卫。物品校验与实际掉落口径一致。
- **终端机报价/聊天气泡文本钳制 + 3D 预览自适应（八平台 GUI）**：超长报价与对话文本按布局钳制显示（不再溢出）；报价物品的 3D 预览按物品尺寸自动适配（过大/过小不再顶出或缩成一团）。
- **`en_us.json` 双重编码字符串修复 + 缺失 zh 键补齐（八平台）**：部分英文界面文本此前经双重转义显示为乱码转义序列，已修复；补齐缺失的中文键。
- **`parseWeights` 显式 0 被回填默认值（八平台）**：档位权重列表中显式写 `0` 的档位被静默回填默认权重（`[100,0,0,0,0]` 实际按 `[100,125,25,6,4]` 滚动）——想砍掉的档位照样出货。现在显式 `0` 保持为 `0`（该档永不出现）。
- **`Outcome.giveItem()` 在 packet 族平台恒返回空（八平台）**：`Inventory.add` 具消费语义（成功即吞栈），现先授予副本再 add——依赖其返回值的路径（Create 机械手开箱产出、GameTest prize 断言）不再拿到空物品。
- **CI 修复（开发侧）**：`local-repo` 的 ~610 个 maven 元数据文件（pom/module）此前被提交入库，Gradle「首仓库含该模块元数据即钉死其 artifact 来源」的解析语义使冷缓存的 Build Matrix 自 11-05 起全 9 job 断粮——已取消追踪并 gitignore 整目录（下载脚本拉取时自会重写所需 pom，本地行为零变化）；fabric CI job 改用 `remapJar`（Loom `jar` 只产出 devlibs 的 dev 映射 jar，`build/libs` 的 intermediary 分发 jar 须 `remapJar` 产出）。Build Matrix 恢复 9/9 全绿。
- **Forge 1.20.1 / 1.18.2 网络包方向校验缺失（安全）**：13 个包此前全部以 5 参 `registerMessage` 注册（不声明 `NetworkDirection`），而 Forge 对未声明方向的包**不校验到达方向**（`NetworkHooks.validatePacketDirection` 的 `orElse(packetDirection)` 兜底）——恶意客户端可向服务端发送 clientbound 包（含「箱子注册表全量同步」），服务端执行后注册表被整包替换（任意物品发放路径）。现 13 处注册全部补显式方向（`PLAY_TO_SERVER` / `PLAY_TO_CLIENT`）。
- **`PacketSyncBoxDefinitions` 写侧跳过定义不回退写指针（八平台）**：超限（128 KiB/箱）或超预算（896 KiB 总额）的定义被跳过时，已编码进 scratch 缓冲的字节未回退——客户端把跳过的字节当后续定义解码（整包错位、尾部定义丢失），且预算失真可使真实载荷突破 1 MiB clientbound 上限踢掉所有客户端。两处跳过分支现回退 `writerIndex(start)`；读侧同时补 count 上限（512 定义 / 256 报价档——forge 1.20.1 / 1.18.2 原有，其余六平台补齐）。
- **批量开箱混合钥匙销毁（八平台）**：可用量按多钥匙并集统计、消费却按主钥匙单 id 且**边扫边扣**——持 1 主 + 3 副开 4 箱会把主钥匙扣光后失败，箱子退款但已扣钥匙永久丢失。新增 `tryConsumeKeysExact`（对全部 accepted ids 先计数、总量不足分毫不动、同线程两趟无交错）接入批量 finalize；同时补齐多钥匙 any-of 在 v26_1_2 / v26_2 / forge_1_20_1 / forge_1_18_2 **单开**路径的半落地（`547b9489` 此前只覆盖了计数侧与 forge 26.x 消费侧）。
- **单开扣点顺序（八平台）**：配置 `open_cost` 的箱子先扣点后查钥匙，钥匙不在手（切槽位 / 延迟）时点数白扣无退款——重排为「时间窗 → 点数**预检**（只查不扣）→ 扣钥匙 → 扣点数」：余额不足在**任何资源移动之前**拒绝；预检与扣点同处一个主线程任务、无可插队窗口，预检后的扣点不会失败——两种失败方向（有钥无点 / 有点无钥）都不再损失任何资源。
- **超过 5 档的箱子预览挂死修复（八平台）**：自定义档位最多 64 档，但预览包的档位权重 wire 上限仍钉在 5——第 6 档及以上的箱子右键预览时构造器必抛异常（客户端一直转圈到超时）。上限改与 `MAX_GRADES` 对齐（客户端不逐项消费该列表，放大无越界面）。
- **注册表同步解码上限与编码预算对齐（八平台）**：编码侧按 896 KiB 预算放行任意数量的定义，解码侧却钉死 512——513+ 个小定义的合法注册表会让玩家进服即被踢线（forge 1.20.1 / 1.18.2 既有，本日其余六平台复制后统一修正）。解码上限只保留防巨量预分配职责，放宽到 16384（远超预算可产生的规模）。
- **自定义 6+ 档物品档位身份修复（八平台）**：开箱滚动条与批量结果此前的档位值被硬钳到 1..5——第 6 档及以上的物品开出来后 GRADE 印记错标为第 5 档，拆解台档位门控、`announce_above` 播报与档位成就全部按错档处理。现整条链（滚动条生成 → 服务端 roll → 三个结果包的编解码 → 物品 GRADE 印记）携带真实档位（上限 `MAX_GRADES`=64）；`resolveGrade` 回退同步放宽。客户端显示面按设计降级：预览网格只列 1..5 档 + 尾页金框（既有行为），第 6+ 档的开箱动画框色改用 CS2「稀有特例」金（此前为全透明不可见），揭示界面档位文案走 `grade_n` 参数化键（原有逻辑）。
- **forge 1.20.1 / 1.18.2 预览包 256 截断补齐**：与 forge 26.x 同病——预览请求处理器对 >256 物品的箱不做截断（构造器抛异常 → 客户端预览挂死）；补齐与基准一致的截断 + 告警日志。
- **终端机购买 `def` 空指针（八平台）**：`/csbox reload` / 热重载移除终端定义后会话仍存活，此时购买在 tier-stock 循环 NPE（且全局 stock 已先行扣减）——补空判：def 为空即视为无 tier stock，购买安全拒绝。
- **批量退款保栈级组件（八平台）**：批量开箱钥匙消费失败退款时用「新通用箱 + box_id」重建，丢失被消费栈的栈级组件（铁砧改名等）——现退还模板栈副本（空模板回退通用箱）。
- **forge 26.1.2 / 26.2 预览包 256 截断补齐**：两 forge 平台的预览请求处理器此前对 >256 物品的箱不做截断（构造器抛异常 → 客户端预览挂死 10 秒）——补齐与 NeoForge 基准一致的截断 + 告警日志。
- **`ItemCsgoBox` tooltip 缓存永不命中（八平台）**：缓存键比较误用 `!=`（每帧新建 record 引用必不相等）——改 `equals()`，tooltip 恢复按定义实例缓存（v2.0.2 的既定行为）。
- **拆解台 `insertItem` 空槽超额复制（v1_21_1 / forge 三平台）**：空槽分支整栈复制入槽而返回值只报 `move` 个——自动化管道传超大来源栈时会复制出多余物品；现只插入 `move` 个。
- **`TerminalBuyEvent` 改发授予物品的副本（八平台）**：事件此前携带已入包的同一实例，监听器修改即改到玩家已拿到的物品——现传 `copy()`。
- **批量结果屏「收下」按钮点击区对齐（八平台）**：show-all 模式下按钮渲染在 84% 高度、点击判定却在 86%（基准系）/ 92%（forge 系）——点击区统一对齐渲染行。
- **EMI 进服全量资源重载跳过（四个 EMI 平台）**：定义同步包每次玩家进服都触发，EMI 的唯一刷新路径是整包资源重载（客户端数秒卡顿）——`BoxEmiReload` 加内容指纹，注册表未变的同步直接跳过；首次同步与真实变更仍刷新。
- **价格表超大数值溢出（common）**：`_prices.json` / 遗留迁移写超过 int 上限的价钱此前经 `(int)` 回绕成负价——现按非法条目报错跳过（价格表）或保留原位（遗留迁移）。
- **杂项清理**：NeoForge 26.x 批量路径权限门盲转强改 instanceof 守卫（GameTest mock 不再 CCE）；14 个文件的重复 import 删除；4 处 "six platform" 陈旧注释改 eight；forge_1_18_2 GameTest 头注命令行版本笔误（forge-1.20.1 → forge-1.18.2）；`scripts/drift-baseline.json` 基线随本轮同步修复刷新（姊妹文件改动集逐字节一致，度量噪声）。
- **死亡/断线致 HUD 永久隐藏（`v1_21_1` / `fabric_1_21_1` 镜像漏同步）**：开箱动画屏与检视屏渲染期间置 `options.hideGui = true`，此前只靠 `onClose()` 恢复；但死亡/重生或任何外部 `setScreen` 替换屏幕只调 `Screen.removed()` 不调 `onClose()`，残留为 true 的 hideGui 会让血条/热键栏/准星在重生后永久消失。其余 5 个使用 hideGui 的平台早有 `removed()` 恢复（其注释原话即此 bug 模式），`v26_2` / `forge_26_2` 走 `HudVisibility` 不受影响——本次给两平台的 `CsboxProgressScreen` / `CsLookItemScreen` 补齐同款防护（`CsboxBulkResultScreen` 两平台本就有），八平台口径一致。
- **Superb Warfare 3D 预览缩放溢出（`v1_21_1` / `forge_1_20_1` / `fabric_1_21_1`）**：SBW 枪械改走 FIXED 透视渲染真实 3D 模型时未做尺寸适配——GeckoLib 自定义渲染器没有 BakedQuads 可测（vanilla 路径的 quad 自动适配量不到任何几何），IGLA/RPG 等长枪（模型长轴 3.8-4.4 格、fixed 变换还带 1.2-1.65 倍缩放）按调用尺度原样渲染，在终端机报价大图/检视屏直接溢出预览框数倍（L4 截图实测）。现按模型探测真实渲染几何：离线 probe（吞掉全部顶点的空 `MultiBufferSource`+`VertexConsumer`）以恒等栈跑一次 FIXED 渲染，记录顶点包络（块单位、含 fixed transform 与骨骼链变换），按最大轴自动缩放至预览框 82% 并绕渲染中心旋转——与 vanilla 物品/TACZ 枪械分支同口径；结果按 BakedModel 缓存（资源重载自动失效），探测失败或无顶点回退原行为。

### 优化与内部

- **Cloth 配置屏注入式下沉（八平台去重）**：八平台各 ~105 行的 `CsboxClothConfigScreen` 同文副本下沉为 `mcshared/gui/config/SharedClothConfigScreen` 唯一实现，平台壳缩为 ~25 行并保留类名与 `create(Screen)` 签名（`ClothConfigHook` / Mod Menu 注册点零改动，专用服务器加载隔离不变）。注入三点：本平台 `CsgoBox.CONFIG`（新实现 common 接口 `CsboxConfigAccess`，既有 getter/`set*` 逐一匹配、零新增成员）、文案工厂（1.18.2 传 `TranslatableComponent::new`，其余 `Component::translatable`）与保存回调（spec `save()` / Fabric `saveConfig()`）；`ErrorChatAudience` 枚举自平台嵌套定义上移 common（`LoadErrorAnnouncer` 同步切换），新增守卫测试防 `JSON_ERROR_AUDIENCE` 常量名漂移。八平台串行 clean 矩阵 + 冒烟测试全绿，漂移门禁 181 对镜像基线内。
- **热路径分配削减（八平台）**：注册表快照缓存、`BoxOdds` 零分配化、`GradeMap` 累积权重池、REI 输出缓存与静态 `AIR` id——满配大箱子的开箱/悬停路径减少每帧分配。
- **packet 编排重构收尾**：`service/BoxOpenExecutor` 抽取（packet 族开箱编排，服务端权威路径不变）+ 死代码清扫与并发/生命周期加固。
- **网页配置工具跟进**：box-editor 站点版本清单补 `fabric-1.21.1` / `forge-1.18.2`；compat-pack 模板、触屏 tooltip、schema 漂移测试。
- **构建引导与瘦身**：共享挂件 `gradle/bootstrap-local-deps.gradle`——全新克隆首次构建自动补齐未入库的 compileOnly 依赖（TACZ/Create，经 `scripts/bootstrap-dev.sh`，产物齐全时零开销跳过）；`-Pslim` 编译期瘦身扩展到剩余三平台（八平台支持）。
- **`forge_1_18_2` 武库商小屋降级明确化（清理死资源）**：1.18.2 没有数据包驱动的结构放置（无 `structure_set` / `configured_structure_feature` 数据注册表，`template_pool` 与村庄 houses 池也不可数据包注入），首建时机械移植遗留的 8 个小屋资源文件（不匹配任何版本 codec 的结构 JSON、biome tag、6 个结构 NBT）从未生效且无代码消费者，已删除；玩家获取军火商不受影响——合成军火拆解台放置后村民照常转职（动态定价与全部交易照常）。限制说明与未来补全路径见 `docs/PORTING-forge-1182.md`。
- **武库商小屋群系白名单清理与覆盖策略落档**：白名单删除冗余的 `minecraft:grove`（经 `#minecraft:is_forest` 覆盖，1.20.1 / 1.21.1 / 26.1.2 / 26.2 原版标签已逐一核对；26.x 新增的 pale_garden 同样经该标签自动纳入，行为不变）；`docs/BIOME-INTEGRATION.md` 修正「野外据点 = 沙漠小屋」的错误示例（沙漠小屋只经村庄通道出现），并补齐白名单覆盖策略（刻意排除沙漠 / 高山山峰 / 沼泽 / 红树林；cherry_grove 与 meadow 系从 `#minecraft:is_mountain` 单独捞入以避开山峰）。
- **军火商铁收购价与 key0 锚点结构性挂钩（防印钞）**：矿物→点数收购价随价格表浮动，但 key0 售价是固定锚点（默认 9 点），此前「3 铁 = 9 点 = 1 key0」的无套利关系只在默认表价下偶然成立——把铁定价到 500 会让 1 铁兑 30 点（3 铁兑 10 把 key0），村民变成印钞机。现在铁的收购价额外钉在 `min(表价 × buy_rate × 波动, floor(key0_price / 3))`：任何价格表下「卖铁换点 → 买 key0」都不会超过直接用 3 铁合成（上限生效时恰好零利润；默认表价下数值不变，铁仍 3 点）。金 / 钻不受影响——key1 / key2 售价与收购价同表浮动，无固定锚点可套利。同时在配置文档补充村民收购（6% 兜底、收未盖章散矿）、拆解台（90%、收盖章物品）与直接合成三者的定位层级说明。
- **军火商价格表设定修正（八平台）**：(1) 静态回退值与动态默认对齐——铁 / 绿宝石收购 2→3 点、金 4→3 点（此前开关动态定价会让三种收购交易跳价 ±25%~50%，且与配置文档「复现旧经济」的声明不符）；(2) 绿宝石基价优先读取 `_prices.json` 中 `minecraft:emerald` 的直接定价（此前直接定价被忽略，只认 `emerald_block ÷ 9`，服主改价不生效）；(3) 配置文档补齐钥匙锚价口径说明（合成成本全额计价，默认表下高于静态回退价约 2.5~3 倍，切换动态定价开关会改变钥匙性价比，属预期行为）、波动幅度受整数舍入限制（铁 / 金 / key0 在默认参数下实际不波动）与找零向上取整的说明，并修正防套利注释（3 铁 = 9 点 = 1 key0，恰好零利差，而非「低于」）。
- **军火商 key1 动态定价死交易（八平台）**：key1 的合成成本锚价（3×金表价，默认约 150 点）超过军火点单组 64 上限——1.18.2 / 1.20.1 / 1.21.1（NeoForge 与 Fabric）把该计数直接放进单输入报价，交易永远无法成交；26.x 四平台则被静默钳到 64，锚价失真（key1 反而比设计价便宜约 2.3 倍）。现 key1 与 key2 同构，拆为「≤64 点 + 整金锭找零」双输入报价（模型层新增 `key1Points` / `key1Gold`，找零为 0 时按 1 计，保证双输入报价永不消失）；静态回退统一为「24 点 + 1 金锭」（与 key2 的「45 点 + 1 钻」同构）；legacy 四平台的买入/卖出点数同步补 64 上限钳制，与 26.x number provider 口径一致。
- **`forge_1_18_2` 无法从全新克隆编译**：TACZ 签名桩 jar（`com.tacz:tacz:1.1.8-api-1182`）此前只存在于被 gitignore 的 local-repo 且源码未提交。现桩源码入库（`scripts/tacz-stub-1182-src/`，10 类签名与原 jar javap 逐一比对一致）并由 Gradle 任务在构建内编译接入（`taczStubJar` → `compileJava` classpath），本地与 CI 均零额外准备。
- **终端机物品模型重制（v2.4）**：旧模型正面仅采样调色板背景渐变；新四元素 kiosk（基座 / 机体 / 凸出屏 / 徽标）采样 GENESIS 渲染图真实素材区（屏幕 UI 裁剪与面宽高比精确一致、纯色徽标与底盘补丁），体积较 v2.3 缩减 49%，展示框满幅比例按新尺寸重算，展示框内过小与底面贴图拖影一并修复。

## [2.0.3] - 2026-10-18

> 2.0.2 后续收口批次：**跨平台一致性补齐**（批量开箱结果分片容量与单包物品数护栏在三个平台口径不一），
> 连同拆解台事件取消面统一、终端机开场淡入、档位卡片绘制去重与死代码清理；另有 box-editor 与 `/csbox editor`
> 的编辑工作流增强（导入冲突对话框、工作区分享、EV 面板、应用到游戏、本地配置统计行）。不涉及配置文件格式。

### 新增

- **`/csbox editor` 打开网页时自动导入当前 config/csbox 配置**：六平台命令现在把服务端（单机即本机）`config/csbox/*.json` 箱子配置与 `_prices.json` 经 `common/box/EditorPack`（Gson 清单 → zlib deflate → base64url）内嵌进链接 fragment（`#pack=`），网站端解压后把每个箱子文件导入为独立工作区草稿、价格表合并进各草稿的物品价格（无箱子文件时合并进当前草稿）；**实例注册表随链接同步**——六平台命令把物品与生物注册表 id（换行连接、排序去重，`items`/`entities` 字段）一并装入链接，网站将其保存在浏览器本地并合并进物品/生物自动补全（箱子物品与价格键输入共用），在浏览器编辑箱子物品时无需在游戏内逐个抄 id / 取 NBT（无任何配置的目录也可仅携带注册表成包）。**损坏的 JSON 单文件不再跳过**：原文随清单 `broken` 字段（≤10 万字符）逐字节携带，网站端在导入对话框中预填原文供玩家就地修正，修好后以原文件名存为新草稿（队列自动逐个推进；`applyImportText` 返回解析类型并在解析失败时保持对话框与文本不丢失），修好前的箱子仍由网站校验器给出逐项问题与点击定位。fragment 不会发往任何服务器，配置只在玩家游戏与浏览器之间流转；编码后超过 20 万字符即先丢弃注册表列表（两段回退，配置仍随包），仍超限、单文件超过 512KB 或任何读取失败即静默回退纯链接/跳过该文件。`common` 新增 `EditorPackTest`（往返/回退/超限/坏文件/注册表清单用例），box-editor Playwright 冒烟补 pack 导入链路、坏文件修正链路与注册表清单同步/持久化链路（`DecompressionStream` 解压 + 双草稿 + 价格合并 + 导入框修正 + 补全合并断言）；`scripts/drift-baseline.json` 中两族 `command/EditorCommand.java` 的镜像差异 0→1 定点刷新（差异恰为各平台版本键一行，系本功能唯一有意的配对差异）。
- **网页配置工具增强：注册表未知 id 校验、导入冲突对话框、草稿徽标、工作区分享、EV 定价面板与「应用到游戏」**：`validator.js` 新增物品/生物/价格键对照游戏注册表镜像（由 `#pack=` 链接同步保存）的警告，未知 id 在问题列表点名（`v.unknownItem` / `v.unknownEntity` / `v.unknownPriceKey`，价格键 `id#变体` 剥 `#` 只查 base）；`#pack=` 导入遇到同名但内容不同的既有草稿时逐个弹出冲突对话框（覆盖 / 保留 / 跳过，队列串行推进，Escape 等同跳过；覆盖写入延迟到状态落盘之后应用，避免被 `saveState` 的 flush 反向覆盖）；文件栏草稿项新增 `.file-tag` 徽标（目标版本 + 相对时间，tooltip 带源文件名 `files.slotTitle`）；新增 `#workspace=` 整工作区分享链接（zlib + base64url 压缩全部草稿与价格表，导入端对无 slot 的手工草稿合成「文件名 + FNV-1a 指纹」保证幂等，fragment 读毕即 `window.history.replaceState` 摘除）；价格页新增 EV 面板（`model.js` `boxEconomy`：逐档物品概率 / 开箱期望值 / 拆解回收期望——拆解按逐物品 `ceil(中值 × 90%)` 计，未定价物品计数与警告分级：全箱未定价只报总警告、部分未定价逐档点名、有档位但物品为空报空档位）；新增「应用到游戏」按钮经 File System Access API 把工作区草稿与价格表写回游戏目录 `config/csbox/*.json` + `_prices.json`（`showDirectoryPicker` 不可用的浏览器自动隐藏入口）。测试：`model.test.mjs` 65 用例（含 `boxEconomy` / `applyManifest` / 注册表校验新增段）、Playwright 冒烟 152 项全过（新增冲突对话框四连、工作区分享往返幂等、EV 面板数值、注册表未知 id 警告与镜像重载存活断言）。
- **`/csbox editor` 追加本地配置统计行（六平台）**：命令在输出链接前调用 `common/box/EditorPackStats.summarize(config/csbox)`，聊天栏多一行「箱子数 / 物品条目数 / 未定价 id 数」（lang 键 `commands.csgobox.editor.stats` 中英双语；`_` 前缀文件跳过、坏 JSON 容错跳过、`id#变体` 价格键按 base id 计入已定价、`#tag`/`loot_table` 不计入已定价；目录缺失或无可统计内容静默跳过）。`common` 新增 `EditorPackStatsTest`（6 用例：计数、变体键、下划线帮助文件忽略、坏文件跳过、目录缺失、价格表缺失）。

### 修复（跨平台一致性）

- **网页端 `#pack=` 导入幂等（消除刷新重建草稿的循环）**：内嵌链接此前从不清除 fragment，同一条游戏链接每次导航/每次手动刷新都会把 `config/csbox` 的箱子**再导入一批新草稿**（2→3→4→…），停留页面越长越卡。现两路修复：`loadHashPack` 一进来就用 `window.history.replaceState` 立即摘掉 `#pack`（注意必须 `window.history`——`app.js` 里 `const history` 是撤销管理器，直接 `history.replaceState` 会打到撤销对象上被静默吞掉）；`importPack` 为每个箱子按源文件名 + `JSON.stringify` 内容 FNV-1a 指纹记 `slot`（`saveState` 重建 payload 时保留 slot），再次打开同一链接时逐文件跳过已导入项并提示「已导入过」，损坏文件修复流程同按姓名防重开；刷新/重开不再复制任何草稿。Playwright 冒烟补三条断言（导入后 fragment 清空 / 纯重载草稿数不变 / 重开同一链接不重复导入），33 项联测 129/129。
- **专用服务器启动崩溃：Cloth Config 注册的 lambda 被事件总线扫描到客户端专属类**（issue #2，影响 `v1_21_1` / `v26_1_2` / `v26_2`，2.0.1 起随 Cloth 配置屏引入）：Cloth 的 `registerExtensionPoint` 调用虽然包在 `Dist.CLIENT` 守卫里，但 lambda 会被 javac 编进平台入口主类，成为签名带 `net.minecraft.client.gui.screens.Screen` 的合成方法；入口随后 `EVENT_BUS.register(this)` 时总线反射扫描主类全部方法并解析参数类型，专用服务器上即触发 `Attempted to load class Screen for invalid dist DEDICATED_SERVER` 崩溃。现注册整体挪入各平台新增的 `config/ClothConfigHook` 持有类（仅在装有 Cloth 的客户端加载），主类只留一行无参调用——守卫防得住执行防不住签名扫描，隔离类才是正解。三平台 `clean compileJava` 验证通过，编译产物 `CsgoBox.class` 常量池 `Screen` 引用 5 处降为 0 处。Forge 三平台无 `EVENT_BUS.register(this)` 模式，不受影响。
- **Forge 三平台同款 Cloth lambda 潜伏引用一并隔离（六平台收口）**：`forge_1_20_1` / `forge_26_1_2` / `forge_26_2` 主类的 Cloth 注册 lambda 虽因主类从不被事件总线反射注册而暂未触发崩溃，但与 NeoForge 三平台是同一缺陷模式。现同样挪入各平台 `config/ClothConfigHook`（Forge 用 `ConfigScreenHandler.ConfigScreenFactory`），六平台模式统一。
- **新增 `checkDistSafety` 构建门禁（六平台，防 issue #2 复发）**：各平台 `build.gradle` 注册 verification 任务并挂上 `check`（`compileJava` 后自动可跑），扫描平台入口类 `CsgoBox.class` 编译产物常量池是否引用 `net/minecraft/client`——源码 import 不会进字节码，只有产物级扫描能拦住 lambda 合成方法这类隐藏引用。命中即构建失败并提示迁移到 `ClothConfigHook` 持有类模式。已做正反向验证：修复后六平台全过；向 `v1_21_1` 主类故意注入一个签名带 `Screen` 的 lambda 后任务精确命中并失败。布局差异（NeoGradle `build/classes/java/main` / ForgeGradle `build/sourceSets/main`）自动探测。
- **Create 拆解机联动监听器无 Create 环境启动崩溃（`v1_21_1` / `forge_1_20_1`，与 issue #2 同族，专用服务器端到端测试中实测复现后修复）**：`DeployerBoxOpenRecipeSearch` 挂着 `@EventBusSubscriber` 且 import Create 类型，FML/Forge 自动注册会对注解类无差别 `Class.forName`——未装 Create 的专用服务器上抛 `NoClassDefFoundError: DeployerFakePlayer`、mod 构造失败。改为去掉注解、入口 `commonSetup` 里 `ModList.isLoaded("create")` 守卫下手动注册（TACZ 隔离层同思路），无 Create 环境该类永不加载。对照实验：还原旧代码时 dev 专用服务器实测崩溃（`docs/reports/issue2-crash-reproduced-2026-10-17.log`），修复后同一环境启动到 `Done (4.548s)`（`docs/reports/issue2-fixed-server-started-2026-10-17.log`）。同包 `DeployerBoxOpen` / `CreatePlatformItems` 审计确认签名无 Create 类型，安全。
- **批量开箱结果分片容量漏同步两个平台**：`MAX_PENDING_BULK`（客户端待处理分片上限）提升为 256 的修复只落到 `v26_1_2` / `v26_2` / `forge_26_1_2` / `forge_26_2`，`v1_21_1` 与 `forge_1_20_1` 仍为 64。上限 64 时，整批 6400 箱（200 个 32 条分片）会从队首裁掉最旧约 4.4k 条结果，合并弹窗静默丢数据；两平台本次补齐为 256。六平台现已一致。
- **单包物品数护栏在三个 Forge 平台仍为 1024**：`forge_26_1_2` / `forge_26_2` / `forge_1_20_1` 的 `MAX_BULK_RESULTS = 1024` 未随 `v26_1_2` / `v26_2`（已收紧为 `BULK_PER_PACKET = 32`）同步——构造校验与解码护栏比 NeoForge 侧松 32 倍。现六平台统一为 `BULK_PER_PACKET`、删除死常量；同时把 `requireSameSize` / `requireMaxSize` 的诊断名统一为 `"bulk items"`——此前五个平台在同一文件里一个调用报 `"items"`、另一个报 `"bulk items"`，日志无法区分批量包与 `PacketSyncBoxItems`（后者仍为 `"items"`，保持不变）。
- **`MAX_PENDING_BULK` 注释前提有误**：原注释称「bulkOpenCount caps at 6400」，但 `bulkOpenCount` 默认值即 `0 = 无上限` 且定义为 `NO_UPPER_BOUND`；6400 实为 `/csbox give` 的 count 参数上限。六平台注释改为准确表述（结论不变：64 对最大合法批次偏小）。

### 变更

- **新增 `common/src/main/mcshared/` 跨时代共享源码根，六平台去重 5 个文件**：`BulkOpenResult` / `PacketValidation` / `TerminalOfferItems` / `TerminalRoundData` 与 wthit `RecyclerBlockProvider` 的六平台副本本就逐字节一致（仅包名不同），下沉为共享源码由各平台 `srcDir` 直编，后续改动不再需要六路手工同步（`PacketValidation` 随共享包化由包私有改为 public，行为不变；`TerminalRoundData` javadoc 的 `{@link TerminalSession}` 改 `{@code}`）。`CsboxClothConfigScreen` 与 wthit `CsgoBoxWthitPlugin` 因引用平台类型（`CsgoBox.CONFIG` / 方块类）暂不下沉，需注入式重构。`scripts/drift-baseline.json` 随之 deliberate refresh——此前基线已落后 HEAD 存量 22 处历史漂移（干净 HEAD worktree 复核确认与本次无关），刷新后门禁 174 个镜像文件 0 回归。
- **拆解台事件取消面统一（六平台）**：`ArmoryRecycleEvent` 的 `setCanceled` / `isCanceled` 在 `v26_1_2` 改由 `ICancellableEvent` 默认方法提供（删除手写 `canceled` 字段与两个方法）；Forge 四平台的 `MutableEvent` 无对应接口，保留手写状态，六平台对外方法签名保持一致。
- **终端机开场淡入（`v26_1_2`）**：`TerminalScreen` 新增 10 tick 黑色遮罩淡出（`Easing.smoothstep` + `ColorTools.withAlpha`），与 `v26_2` 的行为对齐。
- **档位卡片绘制去重（`v26_2`）**：`IconListTools` 抽出 `renderProgressFrame`，`renderItemProgress` 与 `renderItemProgressFocus` 不再各写一份相同的档位卡片绘制（逐参数等价，视觉不变）。
- **`TerminalOfferItems.priceFor` 注释纠偏（`v26_2`）**：由「按物品价 / 档位默认价」改为「服务端每次报价采样一次的价格表区间价」，与实现一致。

### 清理

- `v26_1_2` 的 `CsgoBox` 删除 7 个失效 import（`ItemTerminal` / `DataComponents` / `BuiltInRegistries` / `ItemStack` / `IOException` / `DirectoryStream` / `Files`，为物品动态注册时期残留）。
- `v26_1_2` 删除无任何引用的 `ButtonPalette.DISABLED` 样式常量，并随本发行把 `forge_26_1_2` / `forge_26_2` / `forge_1_20_1` 的同款残留一并删除（`v26_2` 目录本就无此常量，`v1_21_1` 未采用该辅助类）——六平台零残留（维护者决定）。

## [2.0.2] - 2026-09-17

> 全项目体检修复批次：批量开箱约束、拆解台大额产出两大功能性缺陷修复，**移除终端机补货设定**（`restock_minutes`，六平台同步），
> 以及四项优化——同步包容量护栏、保底进度 UI 可见化、未知字段警告 + format_version、tooltip 缓存与行数上限，
> 连同 2.0.1 之后堆积的 Unreleased 批次（村民动态定价、报价上限动态档位、Create 机械手官方 API 等）一并发行。
> 玩家向更新说明见 `docs/archive/player-changelogs/PLAYER-CHANGELOG-2.0.2.md`（已归档）。

### 移除（破坏性配置变更，六平台）

- **终端机补货设定 `restock_minutes` 整体移除**（维护者决定，该设定从未被需求方提出）：`BoxDefinition` 删字段（含网络流序列化）、`TerminalStockManager` 删除补货计时逻辑（`tick`/`nextRestockMs`/计时器启动条件全部移除，`remaining`/`available`/`consume` 回退两参签名）、六平台 `ModEvents` 删除补货 tick 钩子、`BoxJsonLoader` 停止解析该字段、`/csbox info` 的库存行改为单参文案（lang 两语言同步）、schema（`docs/box-schema/box.schema.json` + 校验器）与 box-editor 表单/模型/校验/i18n 同步删除。**配置了 `restock_minutes` 的旧箱子 JSON 会被 schema 校验器报错**（与其它未知字段一致），删掉该字段即可。保留行为：`stock` 库存限量不变（内存态，售罄即止、重启恢复满库存）。

### 修复（体检批次，六平台）

- **箱子 tooltip 每帧全量重建且行数无上限（优化批次）**：悬停期间 vanilla 每帧重调 `appendHoverText`，原实现每次都遍历全部档位全部物品逐个构建组件（F3+H 下还要逐物品算加权概率），满配大箱子悬停即产生每帧数百次组件分配；且清单不截断，百件物品的箱子 tooltip 直接顶出屏幕。现按「定义实例 + 高级提示开关」缓存已构建行（reload 时旧定义实例被替换即自然失效，渲染线程单槽），每档超过 8 行截断并显示「…等 N 件」（新 lang 键 `tooltips.csgobox.item.more` 中英双语）；完整清单仍可经 `/csbox info` 与 JEI/REI 概率表查询。
- **箱子定义同步包无容量护栏（优化批次）**：`PacketSyncBoxDefinitions` 把整份注册表编进一个自定义 payload，而 clientbound 自定义包上限为 1 MiB——超大注册表会直接踢掉每个加入的客户端。现编码前先写入临时缓冲逐箱测量：单箱超 128 KiB 的病态定义跳过、总量超 896 KiB 预算后余下丢弃，两者都以 ERROR 日志点名被略过的箱子与预算，客户端拿部分注册表而非被断线。六平台（1.20.1 走 FriendlyByteBuf、其余走 RegistryFriendlyByteBuf 的 scratch 方案）。
- **保底（pity）进度对玩家不可见（优化批次）**：保底计数只有服务端在记，客户端界面零展示——玩家感知不到承诺机制的存在。现 `PacketSyncBoxItems` 新增 `pityRemaining` 字段（服务端按 `PityPolicy.every - missStreak` 计算，未配置保底为 -1），箱子预览屏（CsboxScreen）在页码旁渲染「保底：还差 N 次」提示（新 lang 键 `gui.csgobox.pity_remaining` 中英双语）。六平台同步。
- **未知字段静默忽略（优化批次）**：手写 JSON 里的拼写错误会带着全默认值无声加载，几乎无法排查。common 校验器新增顶层与物品级未知键检查（键名 + "Unknown field — loaded with defaults" 提示），仅诊断不阻断加载；2.0.2 移除的 `restock_minutes` 列入已知键白名单，旧配置降级为无警告兼容。schema 新增可选 `format_version`（整数，标记配置版本，缺省视为旧版），运行时校验类型；同步删除 schema 中无运行时消费的 `tag_nbt` 属性。
- **批量开箱绕过 `max_per_player`**：批量路径只做布尔检查（还剩 ≥1 次额度即放行），批次大小 K 未裁剪到每玩家剩余额度，囤货后单次请求可整包清空配额。现按 `maxPerPlayer - openCount` 裁剪 K（六平台 `PacketCsgoBulkProgress`）；顺带修复 K≤0 的两条拒绝路径不发拒绝包导致客户端进度屏空等 10 秒的问题。
- **武库拆解台对高价值物品永久卡死**：产出必须一次性塞进单输出槽（≤64 点），表价 ≥ 约 72 点的物品（90% 回收价值超 64）进度条每 tick 归零、物品卡在输入槽。现改为「应付点数余额 `pendingPayout`」逐 tick 流入输出槽（每 tick 搬满剩余容量为止），任意价额物品均可正常拆解；`pendingPayout` 与事件否决标记 `refusedInput` 一并持久化（区块重载后否决不再变成循环事件）。六平台 `ArmoryRecyclerBlockEntity` 同步（1.20.1/1.21.1 走 CompoundTag、26.x 走 ValueOutput.store）。
- **终端购买扣款顺序矛盾**：先扣库存与点数、后 `BoxItemResolver.resolve`，空结果不退款——注释承诺 "must not charge the player" 但实现只是靠 resolve 路径不可达。现 resolve（纯函数，level + rng）前置到任何扣减之前，空结果直接拒绝、分文不扣，承诺成为真实实现。六平台同步。
- **批量开箱保底丢失更新**：`finishStreak` 用快照推算的绝对值整体写回，异步计算窗口（2 线程池可超过 10 tick 的开箱冷却）内的并发单开 `recordOpen` 会被覆盖，保底进度倒退。现 `PityTracker.applyStreakDelta` 按**净增量**写回（miss 增量与并发单开天然可加；命中场景 clamp ≥ 0，不再抹除并发进度）。六平台同步。
- **批量线程池队列满静默丢弃**：队列（64）溢出的批次任务被丢弃，客户端进度屏空等 10 秒。现捕获 `RejectedExecutionException` 显式发送拒绝包（零消耗，与其他拒绝路径一致）。六平台同步。

### 新增（2.0.1 之后堆积的 Unreleased 批次，随 2.0.2 一并发行）

- **军火商村民动态定价（1.20.1 / 1.21.1）**：村民交易价格不再写死，改为锚定 `config/csbox/_prices.json` 的通用模型——common 新增 `VillagerPricing`（纯计算：收购 = 表价 × `buy_rate`，key1/key2 = 合成成本 `3 × 矿物表价 × sell_markup`，key0 保持 9 点货币锚，box/terminal 由 key0 派生，每次刷新在 `±fluctuation` 内重采样）与 `VillagerPricingConfig`（`_villager_prices.json`，宽容解析 + 默认值 + 首启自动生成）。两个平台经 `VillagerTrades` 代码注册，每次 `ItemListing.apply` 现场报价；顺带补齐 forge_1_20_1 缺失的 L3 交易并把静态回退数值与 26.x datapack 对齐。`enabled=false` 时回退静态值。
- **26.x 村民动态定价接入 datapack 注册机制（v26_1_2 / v26_2 / forge_26_1_2 / forge_26_2）**：26.x 交易是 datapack `trade_set` / `villager_trade` 静态注册，无法运行时动态——现改为**纯 datapack + 自定义 loot NumberProvider**：`villager_trade` JSON 的价格字段全部引用新注册的 `csgobox:arms_dealer_price`（`loot_number_provider_type`，平台类 `ArmsDealerPriceProvider`，内部调 common `VillagerPricing.quote` + `LootContext` 随机源）；收购端（矿→点）因 `gives.count` 固定不可动态，改用 `minecraft:set_count` loot function 动态改写点数。无需 mixin / 自定义 trade codec / 迁回代码注册，保留 datapack 可服务端定制；村民生成 / 升级 / 数据包重载时重新采样。每 JSON 条目带 `quote_field` + `fallback`，`enabled=false` 或配置缺失时回退原静态数值（平台间对齐）；四个 26.x 模块 `commonSetup` 补写默认 `_villager_prices.json`。key2 钻石段 clamp ≥ 1，与 1.21.1 行为一致，避免双输入报价消失。四个模块 `compileJava` 通过。

### 修复（Unreleased 批次）

- **v1_21_1 无 TACZ 环境打开终端机崩溃（NoClassDefFoundError: com/tacz/guns/api/item/IGun）**：`AnimRenderOps.renderItem2D` / `renderItem3D` 直接执行 `instanceof IGun`，缺少 `ModList.isLoaded("tacz")` 前置门，未装永恒枪械工坊（TACZ）的客户端在渲染终端机槽位/3D 预览时触发类加载崩溃（2.0.1 报告复现）。已按 `forge_1_20_1` 同款门禁补上 optional-dependency gate，无 TACZ 时静默走普通物品渲染路径。

### 变更（Unreleased 批次）

- **终端机「报价上限」改为价格表动态档位（六平台）**：移除写死的 `30 / 64 / 200 / 400 / 800 / 无上限` 档位。服务端每次加载 / `/csbox reload` / 热重载 `_prices.json` 后，按表内最高价做**对数几何分档**，自动生成 4 个档位 + 无上限（空表或全 0 价仅剩「无上限」），随 `PacketSyncBoxDefinitions` 与箱子定义一并下发；客户端下拉菜单的行数/宽度随档位自适应，旧存档里的过期档位值自动归一化为「无上限」，服务端校验同样改为只接受当前档位集合。新增 common 纯函数 `QuoteCaps`（分档 / 白名单 / 归一化）与 `QuoteCapsTest` 单测。
- **空箱子可批量开箱（六平台修复）**：未绑定奖池/无有效物品/全零权重的箱子在批量开箱总览屏仍显示可开数量、开启按钮可点；服务端空池/全零权重旧实现只静默 `return`，客户端切到进度屏后收不到结算（体验为"点了没反应/卡住"，服务端代码不一致时甚至可能被真开）。现在服务端与单开路径一致显式发送拒绝包（进度屏正常退出、箱子与钥匙零消耗），客户端总览屏用 `ItemCsgoBox.getDefinition` + `BoxOdds.hasOpenableWeights` 判定空箱并禁用开启（显示「无法开启」，与单开 `boxEmpty` 门禁对齐）。六平台同步（v1_21_1 / v26_1_2 / v26_2 / forge_26_1_2 / forge_26_2 / forge_1_20_1）。
- **TACZ 弹药/附件 legacy tag 解析修复（v1_21_1）**：`BoxItemCodec.applyLegacyGunTag` 只迁移含 `GunId` 的旧版顶层 NBT；弹药 `{AmmoId:...}` 与附件 `{AttachmentId:...}` 被误当成 `DataComponentPatch` 解析（报 `NBT 'tag' components parse failed: No component with type: 'null'`），开出的弹药/附件丢失 id（裸弹药不能上膛、附件挂不上）。现迁移条件扩展为 `GunId` / `AmmoId` / `AttachmentId` / `Attachment<槽位>` 任一命中即整体迁入 `minecraft:custom_data`，并修正 `AttachmentId` 不再被误报为「遗留附件槽丢弃」警告；+2 单测（`parseItem_legacyAmmoTag_migratesIntoCustomData` / `parseItem_legacyAttachmentIdTag_migratesIntoCustomData`）。涉及 `v1_21_1`（1.21.1 TACZ 用 custom_data；`forge_1_20_1` 的 0.5.x 走顶层 NBT 无此问题）。
- **配方 key 格式修复（common 数据，全平台）**：`data/csgobox/recipe/*.json` 的合成配方 key 与锻造配方 ingredient 使用裸字符串（`"I": "minecraft:iron_ingot"`），自 1.21.1 起配方 Ingredient 不再接受裸字符串，7 个配方（铁/金/钻石/铜钥匙、下界合金钥匙锻造、武库点兑换、回收台）全部 `Parsing error` 失效。统一改为 `{"item": "..."}` 对象形式（1.20.1 亦兼容），`csgobox:csgo_key3_smithing` 的 `template/base/addition` 同步修正。
- **3D 模型拖拽上下/左右方向反转（forge_26_1_2 / forge_26_2 修复）**：开箱预览与批量开箱总览的 `mouseDragged` 把水平位移累加进 `rotX`（绕 X 轴上下翻转）、垂直位移累加进 `rotY`（绕 Y 轴左右旋转），与 1.21.1 / 26.x / 1.20.1 参考行为（水平拖 → 绕 Y 轴、垂直拖 → 绕 X 轴）完全相反。已在两个 Forge 26.x 平台的 `CsboxScreen` / `CsboxBulkOverviewScreen` 交换为 `renderRotAngleY(dragX, ...)` + `renderRotAngleX(dragY, ...)`，与 `forge_1_20_1` 及 `ItemDrag3D` 拖拽手感一致。
- **报价上限改为服务端价格表驱动（六平台完成迁移）**：终端机成交价上限下拉档位原为固定 `{30, 64, 200, 400, 800, 无限}`（`NegotiationModel.CAPS`），与服务器实际经济无关。现统一由 `config/csbox/_prices.json` 经 `QuoteCaps` 生成几何阶梯（`PriceTableRegistry` 发布 / `PacketSyncBoxDefinitions` 随箱子注册表广播给客户端）。六平台 `TerminalActionBar`（下拉菜单 + 点击命中几何）改读 `PriceTableRegistry.quoteCaps()`、`PacketTerminalClose` 服务端校验改走 `isAllowedQuoteCap`；v26_1_2 / v26_2 / forge_26_1_2 / forge_26_2 / forge_1_20_1 的箱定义同步包补齐 `quoteCaps` 字段（此前仅有 v1_21_1 携带）。修复 `NegotiationModel.CAPS` / `isValidCap` 删除后五个平台无法编译的中间态。
- **机械手（机械动力）开箱改用 Create 官方配方 API（v1_21_1）**：弃用 `RightClickBlock` 拦截 + 反射写 `TransportedItemStackHandlerBehaviour` 的实现，改走 Create 6.0.10 官方 `DeployerRecipeSearchEvent` + `ManualApplicationRecipe` 子类（`DeployerBoxOpenRecipe` / `DeployerBoxOpenRecipeSearch`，优先级 10000）：匹配「平台箱子 + 手持钥匙」后经 `enforceNextResult` 在 Create 真正装配时才执行 `BoxOpenExecutor` 掷骰（约束/冷却/权限/保底/成就一次完成，按部署器坐标隔离身份），钥匙消耗与平台物品替换交给 Create 自身管线；真玩家右键路径保留。构建侧：Create 6.0.10 的 jar-in-jar 内嵌依赖（ponder / flywheel / Registrate）提取进 `local-repo` 并加入 `compileOnly`（运行时由 NeoForge jarjar 自动加载）。**修复「装配成功但无物品产出」**：Create 的传送带/置物台装配走 `RecipeApplier.applyRecipeOn → rollResults(getRollableResults(), rng)`，按**声明输出列表**遍历、仅 index 0 消费 `enforceNextResult` 的强制结果；事件注入的配方声明输出为空列表时该槽位不存在，机械手会吃掉平台箱子却什么都不掉。现构造时补一个 `ProcessingOutput.EMPTY` 占位输出（真奖励仍由强制供应商注入，EMPTY 掷骰被 `isEmpty` 过滤），产出物品经 `convertToAndLeaveHeld` 放回平台原位置。**forge_1_20_1 同步适配（Create 6.0.8）**：新增同款 `create.DeployerBoxOpenRecipe` / `create.DeployerBoxOpenRecipeSearch`（1.20.1 事件直接携带 `Recipe`（无 `RecipeHolder`）、配方参数走 `ProcessingRecipeBuilder`（6.0.8 无 `ItemApplicationRecipeParams`）、`RecipeWrapper` 为 Forge 版、物品键查 `ForgeRegistries.ITEMS`），`BoxOpenExecutor` 加 `consumeKey` 重载，旧 `DeployerBoxOpen` 的机械手分支让路（真玩家右键路径保留）；构建侧：Create 6.0.8 及其 jar-in-jar（Ponder-Forge / flywheel-forge / Registrate / mixinextras-forge）提取进 `local-repo` 并加 `compileOnly`。

## [2.0.1] - 2026-09-13

> **正式版**，合并此前三个平面化名称的未发布批次：
> ① **2.0.1 联动批次 A**——开箱概率进 tooltip、武库商小屋群系接入、/csbox info 来源模组统计、
> compat-packs 官方联动示例、物品注册表与配置解耦（联机修复）；② **箱子配置优化**——档内物品权重、
> count 区间、#tag/战利品表引用、随机附魔、终端价格表、每箱 icon、库存/补货/折扣、
> 开箱约束（每人上限/冷却/权限）、/csbox validate 干跑、schema 校验、boxgen/check-ids 工具脚本；
> ③ **抽奖算法收尾**——显示层概率对齐档内权重、全零权重拒开、开箱保底（pity）；
> ④ **帮助与教程入口**——/csbox help 全员可用、可点击教程/配置目录链接、网页配置工具入口。六平台同步
> （v1_21_1 / v26_1_2 / v26_2 / forge_26_1_2 / forge_26_2 / forge_1_20_1）。
>
> 玩家向更新说明见 `docs/archive/player-changelogs/PLAYER-CHANGELOG-2.0.1.md`（已归档）。

> 抽奖算法收尾批次：显示层概率对齐档内权重、全零权重语义修正（拒开而非静默掉 1 档）、
> 开箱保底（pity）机制。六平台同步。

### 新增（帮助与教程入口，六平台）
- **`/csbox help` 全员可用**（不再要求 OP），文本中直接给出可点击链接——「打开教程
  文件夹」（点击后由系统文件管理器打开游戏目录下的 `config/csbox/`，内置教程
  `_tutorial_v<版本>.md` 就落在这里）与「在线教程」（浏览器打开 Gitee 教程目录）。
  `info` / `reload` / `validate` / `give` 子命令权限不变；新增 lang key（中英）。
- **网页配置工具入口并入帮助**：`/csbox help` 与 `/csbox editor` 共用同一 URL
  （原 `/csbox editor` 子命令保留兼容），全员可打开网页版配置编辑器。

### 变更

- **显示层概率对齐档内权重（修复）**：JEI/REI/EMI 的开箱概率面板此前始终按「档内均匀」
  显示单件概率，v2.0.1 引入 `weight` 后与实际抽取不一致；现在三种配方面板的单件概率
  与 F3+H 物品 tooltip、`/csbox info` 使用同一入口
  `BoxOdds.itemChance(gradeChance, itemWeight, itemCount, positiveItemWeightSum)`——
  全 `weight=1` 时保持均匀数值不变，加权配置时显示真实概率，
  `weight<=0`（已禁用条目）显示 0%。涉及 v1_21_1 / forge_1_20_1（JEI+REI+EMI）与
  v26_1_2 / v26_2（JEI+REI）共 10 个显示文件，+ common 单测。
- **全零权重 = 箱子不可开启**：`random` 五项全为 0/负（或缺失）时，单开与批量开箱
  在**掷骰前**拒绝请求且不消耗钥匙/箱子（旧行为是静默全部掉 1 档）。`/csbox validate`
  与 box-editor 同步提示「所有档位权重非正」。+ validator 单测。
- **开箱保底（pity）**：箱子 JSON 新增可选字段
  `"pity": { "grade": "classified", "every": 20 }`——连续 `every-1` 次开出低于目标档
  后，下一次强制从目标档及以上按档位权重抽取；命中（≥ 目标档）即重置计数。按
  「玩家 × 箱子」内存计数（与服务端约束同生命周期，重启清零），单开与批量均生效；
  批量批次内独立推进、发放成功后才写回计数（中途失败/被拒不推进）。新增
  `common/logic/PityPolicy`（纯策略）、`common/logic/PityTracker`（内存计数）、
  `OddsCalculator.pickGradeWithPity`（强制切片抽取，目标档无正权重时安全回退普通抽），
  + `PityPolicyTest`、`OddsCalculatorTest` 保底用例；`box.schema.json`、box-editor
  （透传+校验）与 `docs/CONFIGURATION.md` 同步。
- 工具/文档：`box.schema.json` 新增 `pity` 定义；box-editor 加载/保存不再丢弃 `pity`
  字段（白名单之外新增特例），校验器与双语提示同步。
- **KubeJS 适配扩展（v2.0.1）**：新增两个可监听事件（六平台同步）——
  `TerminalBuyAttemptEvent`（终端机购买前可取消：限购/黑名单/门槛，扣库存与扣点数之前触发）
  与 `BoxEntityDropEvent`（实体掉落箱子前可取消/调概率，RNG 之前触发）；
  文档补齐 `ArmoryRecycleEvent.setYield`（双倍回收）、`CsgoBox.PERMISSION_GATE`
  脚本接入示例与只读访问补充（PityTracker 保底计数 / 终端库存 / 价格表）。
- **机械动力（Create）机械手开箱（v2.0.1）**：机械手手持箱子对应钥匙、**侧面**
  指向传送带/置物台上的箱子物品即可直接开箱（产物替换台上物品可被传送带/机械臂运走；
  无钥匙箱子空手可开）；真玩家手持钥匙右键台上箱子同样开箱（产物进背包）。开箱走与
  手动开箱完全相同的服务端管线（`BoxOpenExecutor` 与 `PacketCsgoProgress` 共用核心：
  守卫/约束/权限/保底/钥匙消耗/事件全量一致），随机源仍为 CSPRNG 派生且不回传。
  不依赖 Create 编译产物（反射调用其稳定公开 API，无 Create 时装载零副作用）。
  平台范围：`v1_21_1` + `forge_1_20_1`（对应 Create 0.6.x / 0.5.x）；26.x 待 Create
  出对应构建。文档：`docs/CREATE-COMPAT.md`。
- **随机源加固（种子安全）**：`TerminalSession`（6 平台）会话随机与
  `ModEvents` 实体掉落判定、common `NegotiationModel` 全部从默认 `new Random()`
  （nanoTime 种子）改为 CSPRNG 种子派生（`new Random(SecureRandom.nextLong())`），
  与开箱路径同一安全随机源；开箱 `serverSeed` 处固化了「不得写日志/不得发客户端/
  不得经事件暴露」的代码约定（`Random(seed)` 是 48 位 LCG，持 seed 即可复现整条流）。
- **PityTracker 加固与 RNG 一致性（评审后追加）**：保底计数写入原子化（per-key compute），
  条目带时间戳自动清理（7 天 stale + 100k 上限 + 最旧批次逐出）；批量开箱种子统一为
  `SecureRandom`（与单开一致）；`BoxJsonLoader` 对「保底目标档及以上权重全零」加载告警
  （fix-E/C/F/A）。
- **保底口径修复（评审后追加）**：保底连败计数统一按**掷出的档位**（roll grade）推进，
  不再被物品池 fallback/`resolveGrade` 的解析结果拉低——强制 roll 落在目标档但兜底换了
  低档物品时，这次仍算命中（fix-B，单开与批量三路径口径一致，批量经 `BulkOpenResult.pityGrade`
  传递）；批量中空结果（无物品可发）不再推进计数，与发放后写回口径一致（fix-D）。
  校验器新增 `pity` 形状检查与「目标档及以上权重全零 → 保底永不触发」告警
  （fix-A），`BoxJsonSchemaValidatorTest` 新增 7 组用例。
- **box-editor 网站审查修复批次**（六平台共用同一编辑器，一处修复全平台受益）：
  - 「精简输出（省略默认值）」开关从摆设变为可用：取消勾选后输出完整 JSON
    （显式写入 `type`/`enabled`/物品 `count: 1`/`weight: 1`），勾选时保持省略；
  - 撤销体验修正：价格输入与其余输入框一致按 600ms 防抖合并撤销点（原先每键一个），
    undo 跳过与当前相同的快照（消除"空按"），载入示例/导入/新建后补快照使撤销可
    逐步回到"加载后 → 加载前"；打开分享链接时本地草稿保留为撤销栈首项，
    按 Ctrl+Z 即可撤回覆盖，toast 同步提示；
  - 分享链接编解码改 UTF-8 安全 base64（移除已废弃的 `escape/unescape`），打开时
    与本地载入同样做字段归一化（旧版/被篡改链接不再产生 undefined 字段）；
  - 复制/分享在无 `navigator.clipboard` 的环境（局域网 http 等）自动降级
    `execCommand` 选区复制；
  - i18n 补漏：掉落权重行档位名、校验信息档位名不再硬编码中文（跟随界面语言），
    附魔等级选项入字典；新增 `drop.entityDel`/`toast.saveFailed` 等键（zh/en 216 对全对称）；
  - 可访问性与健壮性：图标按钮补 `aria-label`；本地存储写入失败（配额/隐私模式）
    不再静默——toast 提示"刷新可能丢失更改"；新增 favicon 与 og 社交元数据；
  - 构建/CI 加固：`build.mjs` 的 schema 一致性检查从"顶层键集合"升级为键序无关的
    深度结构比较（捕捉枚举/嵌套字段漂移）；`box-editor-pages.yml` 在 schema 存在时
    sync 失败直接中断（不再带警告发布旧规则），发布前执行 `node --check` + 模型单测，
    缓存键改用 `package-lock.json`；`tests/model.test.mjs` 新增 verbose/compact
    序列化回归用例（11 通过）；README 补充 Firefox `file://` 不保存状态、
    compact 开关与分享链接撤回说明。
  - **box-editor 排版优化（纯 CSS 覆盖层，标记不变）**：
    - 超宽屏舒适化：`.layout` 限宽 1760px 居中，避免 21:9/4K 下表单区过度拉伸；
    - 顶栏窄屏紧凑排布：≤1080px 收紧控件间距与按钮内边距、控件左对齐（换行更
      整齐）；≤720px 隐藏副标题、缩小 logo，输入框字号提至 16px（规避 iOS
      Safari 聚焦自动放大）；
    - 物品行窄屏整齐折行：`<select>` 限宽、`.mini` 标签等宽分配、实体行可换行，
      折行后不再参差；
    - 价格表窄屏改为容器内横向滚动（表格保底 540px 不挤压列），页面本身无横向
      溢出（1600/1366/1024/480 + 价格表页逐视口实测为 0）；
    - 对话框限高（88vh）内滚，示例列表/导入文本框独立滚动，超长内容不再顶出
      视口；键盘 `focus-visible` 轮廓补齐（按钮/标签页/折叠头）；
    - 打印样式增强：白底无玻璃效果、卡片防拆分、JSON 预览取消最大高度；
    - 小屏 toast 贴底、页脚留白收紧。
  - **box-editor 顶部栏「高级」开关（自定义贴图收纳）**：默认关闭，开启后
    「基本信息」显示完整的「自定义贴图（图标）」配置——整数 CustomModelData
    （全平台 + 资源包）或 `ns:path` 物品模型 id（26.x 直接渲染）+ 12 个常用
    模型快捷选择；按当前所选版本显示兼容提示（1.21.1 / 1.20.1 会警告
    `ns:path` 不被支持并建议整数）。已配置图标的箱子在普通模式下显示黄色提示
    条而非静默隐藏，导入/导出不受开关影响。版本元数据新增 `itemModel` 能力位
    （sync 脚本权威生成）；校验器新增「模型 id 图标在非 26.x 上的兼容性告警」
    （warn 而非 error，与运行时"忽略 + 日志"一致）；i18n zh/en 新增 9 键；
    新增 `tests/i18n.test.mjs` 回归（字典对称、UI 引用键齐全、itemModel 标志
    完备），顺带修复既有缺键 `meta.requires`（此前界面直接显示原始 key）；
    smoke 新增 8 条高级开关断言（47/47）。
  - **box-editor 高级模式扩展（TACZ + 附魔收纳）**：顶部栏「高级」开关的管辖范围
    从自定义贴图扩展到「TACZ 专属字段」卡片（含三态变体开关与导入教程）与物品行
    的附魔配置（随机/指定附魔 + 等级区间）；原始 NBT（`tagRaw`）行同样收纳。
    普通模式下物品若已配置附魔 / TACZ 变体 / NBT，物品卡头部显示 `⚙ 附魔 / TACZ`
    徽章，点击一键开启高级模式（`toast.advancedOn` 提示）；价格表页的 `id#变体`
    键提示逻辑不受开关影响。i18n zh/en 新增 5 键；smoke 新增 TACZ/附魔收纳 +
    徽章交互断言（47 → 53）。
  - **修复既有渲染中断 bug（焦点恢复）**：`withFocusRestore` 对保持焦点的
    checkbox（如顶栏「高级」开关——它不被重渲染、焦点不丢失）调用
    `setSelectionRange` 会抛异常并中断 `rebuildGrades` 循环，导致第 2–5 档
    奖池渲染为空。现在仅对支持选区（text 类）的输入恢复光标，checkbox/radio/
    number/file 等跳过并加防御性 try/catch；已纳入 smoke 回归
    （53/53 全绿，含此前失败场景）。

> 箱子配置优化批次：档内物品权重、count 区间、物品标签 / 战利品表引用、随机附魔、
> 缺模组 id 区分、空档位告警、文件名校验、enabled/requires 门控、每箱 icon、终端
> 库存/补货/折扣、开箱约束（每人上限/冷却/权限）、/csbox validate 干跑、$schema
> 校验文件、boxgen/check-ids 工具脚本。六平台同步（v1_21_1 / v26_1_2 / v26_2 /
> forge_26_1_2 / forge_26_2 / forge_1_20_1）。

### 变更（终端价格统一管理）

- **全局价格表 `config/csbox/_prices.json`**：终端物品成交价（武库点数）不再写在
  箱子 JSON 的物品条目里，统一由一份全局价格表管理（物品 id → 固定非负整数或
  `[min, max]` 随机范围；`id#变体` 子键支持 NBT 变体定价，如 TACZ 枪/弹：
  `"tacz:modern_kinetic_gun#tacz:ak47"`）。
  查价顺序：表内 id（或变体）→ 未命中 = 没有价格——终端机不报价、拆解 0，且装载器
  对未定价的 id 物品**加载报错**（无任何默认价回退）；`loot_table` 条目是唯一例外
  （不参与终端机报价）。
- **范围价随机**：价格表值可写 `[min, max]`（闭区间、min≤max、与 `count` 区间同风格），
  每次终端机报价由服务端在区间内均匀随机取整（客户端显示与扣账用同一采样价），范围价
  同样参与箱子 `discount`；武库拆解台对范围价每次拆解独立采样一次再 ×90%。固定价
  仍是单个整数，`legacy` 迁移只产出固定价，零迁移成本。
- **破坏性变更**：`price` 字段从箱子 JSON 移除（`box.schema.json` 同步移除）；残留
  `price` 会被运行时校验器与 `/csbox validate` 报错（该物品视为未定价——终端机不售、拆解 0，直到迁移补价）。
  旧配置请把价格迁移进 `_prices.json`（迁移示例见 `docs/examples/_prices.json`、
  `compat-packs/tacz-pack/_prices.json`）。
- **旧版自动迁移**：`common/box/LegacyPriceMigration.java` 在每次 `loadAll` /
  `/csbox reload`（含热重载）前自动把残留的旧 `price` 转移进 `_prices.json`——同物
  不同价按**平均值（四舍五入）**迁移，表里已有价格优先，并把已迁移字段从箱子 JSON
  中移除（幂等）。`#tag` / `loot_table` / 非法价（负数/小数/非数字）保留原位报错；
  `_prices.json` 损坏时整体中止不写入（防丢价）。+ 8 个单测（含平均、已有价优先、
  损坏表中止、变体键、tag/loot 保留、幂等）。
- **缓存联立失效**：加载缓存按「箱子文件内容 + 价格表内容」双重 hash，
  `/csbox reload` 与热重载重读价格表，改价即时生效（箱子文件未改也会按新价重算）。
- `/csbox validate` 新增 `_prices.json` 校验（非法键/负值/小数/非数字/非法范围报错、
  其余条目照常生效）；`scripts/check-ids.py` 同步支持价格表核查（含 `[min, max]`
  范围值）并拒绝残留 `price`；
  `scripts/boxgen.py` 新增 `--price` / `--price-key` / `--prices`（合并写入
  `_prices.json`，箱子 JSON 不再产出 price）。
- **新增 `box-editor/` 可视化网页配置工具**（初始版）：纯前端零依赖、`file://`
  离线可用、中英双语、跟随六平台版本（控制 TACZ 变体键 / Data Components 可见性）、
  向导式建箱 + 实时 JSON 预览 + 轻量校验 + 内置示例 + 旧版内联 `price` 自动迁移
  （同物多价取平均、已有价优先，与 `LegacyPriceMigration` 规则一致）+
  一键下载 `箱名.json` / `_prices.json`，可整目录发布 GitHub Pages。价格表页支持
  **固定价或 `min-max` 范围价**（输入 `1500` 或 `1500-3000`，导出为 `[1500, 3000]`，
  拆解回收列显示范围折算）。
  `scripts/sync-box-editor-data.py` 从 `docs/box-schema` 与 `docs/examples` 生成
  内嵌数据（schema/示例/版本元数据），保证工具与实际文档不漂移。TACZ 变体 / 原始
  NBT 字段另设「TACZ 专属字段」开关（自动跟随版本，也可强制启用 / 禁用，本地保存）。
  所有输入框 / 下拉框支持悬浮教程（中英双语，鼠标悬停或键盘聚焦即显示）。
  编辑器体验批次：撤销/重做（按钮 + Ctrl+Z/Ctrl+Shift+Z/Ctrl+Y）、校验项点击
  定位高亮、物品复制/批量粘贴、价格批量导入、分享链接（`#state=...`）、奖池
  折叠状态记忆、功能区卡片折叠（标题点击，掉落实体/终端机参数默认收起，状态
  本地保存）；编辑器拆分为「箱子配置」与「价格表」两个独立页面（顶部导航切换，
  状态共享 + 跨标签同步）；内置「TACZ 导入教程」弹窗（中英双语，8 步含
  枪械/弹药变体、原始 NBT、id#变体 价格、26.x 回退、reload 说明）；批量粘贴
  可直接识别游戏内 `/csbox nbt hand` 聊天输出（标题/复制按钮行自动忽略，
  截断输出提示改用聊天复制按钮取完整 JSON）；原始 NBT tag 与 Data Components
  收进物品卡底部「高级数据」折叠区（默认收起避免普通玩家误读，有内容时自动
  展开并标注"已填写"）；页面背景为随仓库分发的封面图（`img/bg.jpg`，固定
  铺满），整体界面改为**奶白色毛玻璃**风格（半透明奶白组件 + `backdrop-filter`
  模糊，透出背景封面图，浅色文字/控件配色全套适配）；修复
  `field()` 渲染参数错位（基本信息/终端机卡片此前未渲染出
  控件）与文件名输入无效两个既有 bug；新增 Playwright 冒烟测试
  （`box-editor/tests/smoke.mjs`，CI 工作流 `box-editor-smoke.yml`）。六平台新增
  `EditorCommand` 注册 `/csbox editor` 子命令（**全员可用，无需 OP**，聊天栏输出可点击
  链接直达网页配置工具，悬浮显示用途提示）。
- **Create 自动化兼容**：武库拆解台向自动化模组开放标准物品处理 capability
  （Forge：`ForgeCapabilities.ITEM_HANDLER`；NeoForge 1.21.1：`Capabilities.ItemHandler.BLOCK`
  注册式）——输入槽只收盖过 grade 印记的箱货、输出槽只放武库点数，与 `WorldlyContainer`
  面规则一致；Create 机械臂/传送带/管道及任意按 item handler 工作的自动化可直接喂料取料。
  平台范围：`forge_1_20_1` / `forge_26_1_2` / `forge_26_2`（Forge 老 capability API）+
  `v1_21_1`（NeoForge 注册式，新增 `RecyclerAutomation`）；NeoForge 26.x 的方块能力已迁移
  到 transfer API 且 Create 尚无 26.x 构建，留待后续适配（`v26_1_2` / `v26_2` 未改动）。
- 新 schema：`docs/box-schema/prices.schema.json`（IDE 补全用）。
- `common/box/PriceTable.java`（纯函数解析/查价/变体键/hash/`recycleYield`）+ 单测；六平台
  `BoxJsonLoader` 统一接入。
- **拆解台对齐价格表（折价 90%）**：武库拆解台对盖章物品先按价格表计价——该物品 id
  （或 `id#变体`，TACZ 枪/弹）在 `_prices.json` 有价时，拆解回收 = 表价 × **90%**
  （向上取整，`PriceTable.recycleYield`，如表价 4500 → 4050、10 → 9）；表外回退原等级价
  表外未定价物品不可拆解（产出 0，无等级价回退）。拆解资格不变（只收开箱盖章带 `csgobox:grade` 的物品）；`ArmoryRecycleEvent`
  仍可否决/改价；新增 `common/box/PriceTableRegistry.java`（装载器每次 load/reload
  发布当前表，拆解台只读消费），六平台 `ArmoryRecyclerBlockEntity` 统一接入．

### 新增（配置表达力）
- **档内物品权重 `weight`**：`GradeGroup` 新增平行 `itemWeights` 列表（默认全 1 =
  原均匀行为），`GradeMap` 加权选取，tooltip / `/csbox info` / 终端采样全部按权重；
  权重 0 可临时禁用单个条目（不用删配置）。
- **`count` 支持 `[min,max]` 区间**：开箱/购买时在区间内随机，预览与 tooltip 显示下限。
- **物品标签引用 `"tag": "#minecraft:swords"`**：加载时展开为当前成员物品，自动跟随
  整合包增删；与旧 NBT `tag` 字符串（不带 `#`）向后兼容。
- **战利品表引用 `"loot_table": "minecraft:chests/..."`**：开箱时服务端掷指定表
  （预览显示桶占位 + `item_spec` 标记），支持任意模组战利品表联动。
- **随机附魔 `"enchant": true` / `{"id": "...", "level": [3,5]}`**：开箱时按物品可附魔
  性随机附魔。
- 新 lang 键 `tooltips.csgobox.item.item_chance`（加权概率行）。

### 新增（校验与排错）
- **缺模组 id 区分**：未知物品 id 现在提示「模组未装，请安装或移除」vs「模组已装，
  请检查拼写」（`CsgoBox.isModLoaded`）。
- **空档位告警**：某档 0 个有效物品时 `/csbox info error` 显示 warning（防静默降档）。
- **文件名校验**：`config/csbox/*.json` 文件名只允许 `[a-z0-9_./-]+`，非法名直接报错
  并说明合法示例。
- **`/csbox validate [box]`**：干跑校验（不注册、不进缓存），作者可循环「改→验→改」。
- **`docs/box-schema/box.schema.json`**：完整 JSON Schema（含全部新字段），IDE 补全用。

### 新增（箱子身份与门控）
- **`enabled` / `requires`**：`"enabled": false` 整箱跳过；`"requires": ["modid"]`
  依赖缺失时整箱跳过并报错（联动包不再出现半残箱子/紫黑块物品）。
- **每箱 `icon`**：整数 = CustomModelData（配资源包）；字符串 = item-model id
  （26.x 直接渲染，1.21.1/1.20.1 记警告跳过）。
- **损坏文件保留原位**：corrupt `terminal.json` 不再被移走——保留原文件让
  `/csbox info error` 持续报告，另存 `.corrupt-<时间戳>` 备份副本（行为变更 + 测试更新）。

### 新增（终端经济）
- **`discount`**：终端售价按 0..1 折扣（`def.discountedPrice`）。
- **`stock`**：终端全局库存（-1 无限），购买扣减（内存态，重启恢复满库存）；
  售罄时终端显示空态并拒绝购买。（同批引入的 `restock_minutes` 补货设定已于 2.0.2 整体移除。）
- 新 lang 键 `csgobox.terminal.sys.soldout`。

### 调整（终端磨损惩罚改为百分比加价）
- **无耐久条物品的磨损惩罚从「每 5% 磨损 +1 点」改为按基础价百分比加价**：
  `WearPenalty.surcharge(basePrice, wearVal)` = `ceil(基础价 × 20% × 磨损值)`，即每 1%
  磨损 +基础价的 0.2%，满磨损（战痕累累）最多 +20%（grade1=6 → +2、grade5=30 → +6）——
  惩罚随物品价格放大，贵物品同样磨损要付更多点数；签名由 `surcharge(wearVal)` 变为
  `surcharge(basePrice, wearVal)`（6 平台 12 处调用点同步：`PacketTerminalBuy` 服务端权威 +
  `TerminalOfferItems` 客户端显示同公式）。磨损按整百分比四舍五入后走整数运算，避免
  `10 点 × 50% 磨损` 这类边界被浮点 ulp 顶成 2 点；磨损 < 0.5% 不收费，>100% 钳到 20% 上限。
  有耐久条物品不受影响（仍走 `damageItemByWear` 扣耐久、不加价）。确认对话框「含磨损惩罚 +X」
  与实际差额一致（`price - basePrice`）。教程（内置 + `docs/tutorials/` 在线副本，中英）与
  `docs/ARCHITECTURE.md` / `docs/CONFIGURATION.md` 公式同步更新；`WearPenaltyTest` 重写为
  8 个用例（比例 / 满磨损 20% / 边界不漂移 / 量化下限 / 双参数单调性）。

### 新增（开箱约束）
- **`max_per_player` / `cooldown_seconds` / `permission`**：每人开箱上限、每箱冷却、
  权限节点（`CsgoBox.PERMISSION_GATE` 钩子，默认放行，整合包可接入 LuckPerms 等）。
  内存态追踪（`BoxConstraintTracker`），单次与批量开箱均生效，键在验证后才消耗。

### 调整（开箱概率 tooltip 门控）
- **箱子物品 tooltip 的概率行改为 F3+H 高级提示框激活后显示**：默认 tooltip 只列出各档
  物品名；按 **F3+H** 开启原版高级提示框后（`tooltipFlag.isAdvanced()`）才显示「第 N 档：
  XX.X%」与档内逐物品概率。六平台同步实现（v1_21_1 / v26_1_2 / v26_2 / forge_26_1_2 /
  forge_26_2 / forge_1_20_1）；JEI / REI / `/csbox info` 概率入口不受影响。

### 调整（TACZ 箱子配置容错，v1_21_1 / forge_1_20_1）
- **TACZ 校验降级为「告警保留」**：不再因缺 `GunId` 整条拒绝——条目保留为裸枪并在
  `/csbox info error` 告警（枪无法开火）；`GunFireMode` 大小写、`GunId` 两侧空白自动纠正。
- **小差异自动修复**：`GunCurrentAmmoCount` 等弹量/数字字段写成字符串自动转 int；
  `HasBulletInBarrel` / `OverHeated` 写成 `true`/`false` 或整数自动转 byte（TACZ 按
  Byte 读）；配件槽（`Attachment*`）结构有误只告警不杀枪，非对象配件槽自动丢弃。
- **1.20.1 `tag` 双格式**：兼容 SNBT 字符串与 JSON 对象两种写法（布尔/数字自动强转，
  附件内层 `tag` 接受 SNBT 字符串）；SNBT 字符串解析失败会自动按 JSON 再解释一次。

### 新增（终端机 TACZ 检视联动）
- **报价面板「检视」胶囊与 TACZ 检视对齐**（v1_21_1 / forge_1_20_1）：报价物品是 TACZ
  枪械时，点击右上「检视」胶囊直接进入 TACZ 原生第一人称检视动画——与开箱检视屏手套
  按钮同一调用链（`FirstPersonInspectHandler.start`），动画结束后回到终端机继续谈判。
  `FirstPersonInspectHandler` 新增 `start(player, item, grade, returnScreen)` 重载
  （结束时恢复指定屏；箱子流程不传，行为不变）。非 TACZ 物品/无 TACZ 环境保持原「切换
  3D 自动旋转」，其余四平台无 TACZ 不受影响。

### 修复（TACZ 枪索引告警误报）
- **纯客户端加载箱子配置时不再误报「TACZ gun ... is not loaded (missing gun pack?)」**：
  `validateTacz` 之前无条件用服务端索引 `TimelessAPI.getCommonGunIndex` 检查——客户端
  （创造栏构建/预览/客户端 reload）没有服务端索引数据，导致 1.20.1 上全部 54 把枪
  逐条误报（`uzi` 只是其中一条，枪 id 与枪包本身均正常）。现在仅在确有服务端
  （`ServerLifecycleHooks.getCurrentServer() != null`，集成本地/专用服务器）时做权威
  检查；纯客户端跳过，交给 TACZ 客户端渲染自行兜底。修复平台：forge_1_20_1 /
  v1_21_1（TACZ 双平台同构）。

### 工具脚本
- **`scripts/boxgen.py`**：CLI/交互式箱子配置生成器（权重/区间/标签/战利品表/附魔/
  门控/库存，输出前打印各档概率估算，`--dry-run`）。
- **`scripts/check-ids.py`**：扫描箱子配置的 id/tag/loot_table（语法 + 可选注册表
  比对 + 结构粗查），`--json` 机器输出，坏配置退出码 1；非 `#` 前缀的 `tag` 按
  legacy NBT（SNBT）做括号/引号配对校验，不再误报 1.20.1 TACZ `GunId` 写法。

### 工程
- `GradeMap` 支持加权池（`fromWeighted` / `Weighted<T>` / `empty()`），旧 `build`
  均匀语义不变；`BoxOdds` 新增 `weightedItemChance` / `positiveItemWeightSum`。
- 单测：GradeMap 加权、BoxOdds 加权、Schema 新字段、BoxDefaults 损坏保留。
- 网络同步：`item_spec` 标记只在非常规条目上存在（默认条目零开销）；GradeGroup
  平行 `item_weights` 走紧凑 int 列表。
- `/csbox reload tutorial` 文案去「下载」化：该命令实际是**从包内刷新**内置教程（离线，
  `BoxDefaults.refreshTutorials`），成功提示 / 英文帮助行 / Java 注释不再写「重新下载」，
  命令保留作离线恢复手段。
- `/csbox nbt hand` 新增独立可点击按钮行「[ 点击复制完整 JSON ]」（六平台）：一键复制
  完整序列化结果，不再依赖点击正文长文本；正文行保留原点击复制行为。
- `/csbox tacz list` 新增 TACZ 注册表浏览器（v1_21_1 / forge_1_20_1，仅装 TACZ 时注册）：
  枚举已加载枪械/弹药/附件（含类别、用弹、弹匣、槽位、反查用枪等元信息），支持命名空间
  前缀过滤、`--ammo/--gun/--slot` 过滤、`page n` 分页与 `json` 可复制输出（20000 字符截断 +
  完整复制按钮），为枪包作者查真实 ID 服务；`TaczList` 纯函数（排序/过滤/分页/JSON）带单测。
- **EMI 配方查看器接入（v1_21_1 / forge_1_20_1，可选）**：`emi/` 包补齐 JEI/REI/EMI 三件套
  最后一块——类别「开箱概率」、输出槽携带单件概率（`EmiStack.setChance`）、反查由 EMI 按
  outputs 自动完成；盒定义同步后装 EMI 才触发一次 `reloadResourcePacks()` 重跑插件（EMI
  无 JEI 式运行时配方接口，带重入守卫）；**与 JEI 并存时不注册原生 EMI 分类**，由 EMI 内置
  JemiPlugin 桥接既有 JEI 分类以防重复。26.x 无 EMI 构建，不接线。
- **Jade / WTHIT / The One Probe 准星信息（可选，纯客户端）**：掉落在地上的箱子物品被
  准星指向时直接显示掉落率 + 5 档概率（按 `grade.color()` 上色），`ArmoryRecyclerBlock`
  显示一行使用提示；三家各写薄适配器（`jade/`、`wthit/`、`top/` 包），不依赖服务端数据
  往返（复用已同步的客户端 `BoxRegistry` + `BoxOdds`）。平台覆盖：Jade/TOP 为 NeoForge
  三平台 + forge_1_20_1（26.x Forge 无构建），**WTHIT 六平台全接入**（是 26.x Forge 双平台
  唯一的信息显示集成，衔接 JEI/REI/EMI 在这些平台上无构建的缺口）。

> 联动批次 A：开箱信息可查性 + 世界生成/数据包生态接入。六平台同步（v1_21_1 / v26_1_2 / v26_2 / forge_26_1_2 / forge_26_2 / forge_1_20_1）。

### 新增（开箱概率进物品 tooltip）
- **箱子物品 tooltip 显示 5 档稀有度概率**：`ItemCsgoBox.appendHoverText` 在每档物品列表前
  追加「第 N 档：XX.X%」行（与服务端 `/csbox info`、JEI 同口径，数据源 `BoxOdds`）。
- `common` 新增 `BoxOdds.percent(double)` 纯函数（Locale.ROOT，六平台显示一致）+ 单测
  （`BoxOddsTest.percentFormats`）。
- 新 lang 键 `tooltips.csgobox.item.grade_chance`（en_us / zh_cn）。

### 新增（武库商小屋进模组群系）
- **`scripts/add-biome.py`**：向 `has_structure/*` 群系标签追加 biome id / 嵌套 tag
  （去重、幂等、`--dry-run`、`--replace` 慎用、`--tag` 可指向原版 village tag）。
- **`docs/BIOME-INTEGRATION.md`**：三种接法教程（野外据点 tag 追加 / 村庄 village tag /
  自建村庄类型）+ TerraBlender 说明 + 间距与群系气质风险。
- **`docs/examples/biome-datapack/`**：可用示例 datapack（虚构 `mythicmod` 演示两条通道）。
- README 文档导航新增 BIOME-INTEGRATION 条目。

### 新增（/csbox info 来源模组统计）
- `/csbox info` 概览末尾输出「物品来源模组」：把所有箱子的全部档位物品按注册表命名空间
  分组计数（v26 系用 `BuiltInRegistries`，forge_1_20_1 用 `ForgeRegistries`），联动数据包
  作者可一眼核对「开得出哪些模组的货」。
- 新 lang 键 `commands.csgobox.list.mod_summary_header` / `mod_summary_entry`。

### 新增（官方联动数据包示例）
- **`compat-packs/`**：`apotheosis-pack` / `irons-spells-pack` / `tacz-pack` 三个示例包
  （箱子 JSON + README，含平台限制与「物品 id 需核实」声明），演示跨模组内容联动。
  `tacz-pack/gun_crate.json` 升级为**真枪型**（`tacz:modern_kinetic_gun` + 顶层
  `tag` NBT `GunId`，弹药 `tacz:ammo` + `AmmoId`，并加 `requires: ["tacz"]` 门控：
  未装 TACZ 整箱跳过，不再出现紫黑块/裸枪）；新增 `tacz_terminal.json` 终端机示例
  （5 档 TACZ 枪械报价 + 弹药，每项 `price`）。

### 变更（设计决策固化）
- `docs/ARCHITECTURE.md` §3.4：明确「钥匙/箱子扣减范围为整个原版 `PlayerInventory`
  （主背包+护甲+副手），不支持 Curios / Trinkets 等模组扩展槽位」。

### 变更（箱子物品注册表与配置解耦 —— 联机修复，破坏性变更）
- **物品注册不再读取 `config/csbox/`**：2.0.1 及以前每个 `<名字>.json` 都会在注册阶段
  生成独立物品 `csgobox:<名字>`。物品注册表是**同步且启动期冻结**的，客户端与服务端
  配置一有差异（或 `requires` 门控的可选模组只装在一侧）两侧注册表就分叉，联机被
  拒绝并显示「Failed to synchronize registry data from server / 模组版本不匹配」——
  而两侧版本号显示完全相同，极易误判为版本问题。现在注册集合是**编译期常量**：
  随模组发布的 5 个默认箱子 id（`ammo_crate` / `attachment_crate` / `gun_crate` /
  `normal_crate` / `tacz_terminal`）固定注册，其余箱子一律使用通用物品 `csgo_box`
  （终端机类型用 `terminal`），身份走 NBT / 数据组件 `csgobox:box_id` + 服务端同步的
  `BoxRegistry`。
- **影响**：① 联机不再要求两侧 `config/csbox/` 一致，配置可自由增删并热重载；
  ② 自定义箱子不再有 `/give csgobox:<名字>`，改用新增的
  **`/csbox give <玩家> <箱子> [数量]`**；③ 旧存档中的默认箱子物品继续可用
  （无 `box_id` 时以物品注册 id 兜底为 boxId）；④ 用户自建箱子的旧物品 id 会失效
  （用 `/csbox give` 重新发放）。
- `ItemCsgoBox.openScreen` 改为**按箱子定义**分派 UI（终端机类型 → 终端界面），
  不再依赖物品类，使通用物品可以承载任意箱子类型。

### 工程
- **注册表解耦落地（六平台）**：删除 `CsgoBox#registerDynamicBoxItems` 及其监听注册，
  各平台 `ModItems` 新增 5 个固定箱子物品 + `itemForBox(...)`（创意标签页改用），
  新增 `/csbox give` 子命令与帮助行（lang 键 `commands.csgobox.help.line.give` /
  `commands.csgobox.give.success`，落在 `common`）。
- **26.x 物品模型定义补齐（4 个模块）**：`assets/csgobox/items/` 新增 5 个固定箱子 id 的
  模型定义（`ammo_crate` / `attachment_crate` / `gun_crate` / `normal_crate` →
  `csgobox:item/csgo_box`，`tacz_terminal` → `csgobox:item/terminal`）。26.x 的
  `ITEM_MODEL` 默认取物品自身 id，且 `/give`、创造栏、掉落都走注册原型而**不经过**
  `getDefaultInstance()`，所以只有随包提供该文件才会正确渲染（1.20.1 / 1.21.1 分别由
  模型重映射钩子覆盖，无需该文件；四个 26.x 模块统一采用"每 id 一个模型文件"的做法，
  不再使用 `DATA_COMPONENT_INITIALIZERS` 注册原型钩子）。
- **连带回归修复：按箱子 id 取物品的 13 处调用点改用 `itemForBox`**。删除动态物品后，
  `event/ModEvents`（实体掉落箱子路径）与 JEI / REI / EMI 配方仍按箱子 id 查注册表，
  自建箱子会拿到 AIR（掉落变空、配方图标消失）。现已改为
  `ModItems.itemForBox(def.id(), def.isTerminal())`（`ModEvents` 6 处 + JEI/REI/EMI 7 处，
  含各自的 `ModItems` 导入）；`keyItem` 查询不受影响（钥匙仍是静态物品）。
- **武库拆解台修复（六平台）**：①`ArmoryRecyclerBlockEntity` 补上缺失的持久化
  （`v1_21_1` / `v26_1_2` / `v26_2` / `forge_26_2` 原本没有
  `saveAdditional/loadAdditional`，区块重载后输入/输出槽物品直接消失；1.20.1 已有一并
  对齐），并新增 `refusedInput` 去重（被脚本否决的同一堆叠不再每 40 tick 重复触发事件，
  离开输入槽后重新询问）；②`ArmoryRecycleEvent` 新增 `setYield(int)`（0/负 = 不消耗，
  产量可在事件中重定价），BE 改用 `recycle.getYield()`，输出放不下时不消耗输入并钳制到
  物品最大堆叠；③单开箱路径补盖 `csgobox:grade`（`forge_1_20_1` / `forge_26_2` 原本缺失，
  NeoForge 三平台已有），普通右键开箱产物终于可以进拆解台。API 适配：1.20.1 用
  `CompoundTag` + `ItemStack.setGrade` / `isSameItemSameTags`；1.21.1 用
  `CompoundTag + HolderLookup.Provider`；26.x 用 `ValueOutput/ValueInput`；NeoForge 用
  `ICancellableEvent` + `NeoForge.EVENT_BUS`，Forge 用 `Event`/`MutableEvent` + `BUS.post`。
- **六平台编译验证**：`forge_1_20_1`（含 `renameJar` 产物与 `PlatformSmokeTest`）/
  `v1_21_1` / `v26_1_2` / `v26_2` / `forge_26_1_2` / `forge_26_2` 的 `compileJava` 全部通过。
- `:common:test` 通过（含新增用例）；lang JSON 校验通过；六平台 `ItemCsgoBox` /
  `CsboxCommand` 定点合入完成（`scripts/mirror.sh` 不适用于有适配差异的文件）。
- **forge_1_20_1 接入 `net.minecraftforge.renamer`（SRG reobf）**：新增 `renameJar`
  任务，发布产物改为 `csgobox-forge-1.20.1-<mod_version>-srg.jar`，修复生产 jar 在
  1.20.1 SRG 运行时 `NoSuchMethodError`（`CriteriaTriggers.register` → `m_10595_`）
  崩溃（2.0.0-beta 已受影响）；`docs/RELEASE.md` / `docs/TESTING-FORGE-1201.md` /
  `docs/DEVELOPMENT.md` / `README.md` / `AGENTS.md` 同步更新。
- **六平台 mods.toml 可选依赖版本区间语法修复**：jade / wthit / theoneprobe（及
  forge_26_x 的 wthit）的 `versionRange` 由非法写法 `[x.y,?)` 修正为合法 `[x.y,)`
  （Maven 版本区间不接受 `?` 结尾，Forge 1.20.1 在模组扫描阶段直接
  `InvalidVersionSpecificationException: Range defies version ordering` FATAL——
  v1_21_1 jade 区间笔误 `[1.15,?)` 一并改为实际版本线 `[15,)`）；forge_1_20_1
  `-srg.jar` 已重新构建验证。
- **The One Probe 软依赖修复（四平台）**：`commonSetup` 调用
  `CsgoBoxTopPlugin.registerIfLoaded()` 处补 `isModLoaded("theoneprobe")` 门卫——
  原实现仅插件类内部判断，但 JVM 加载/校验 `CsgoBoxTopPlugin` 时就会解析
  `BoxItemEntityProvider`（implements TOP API）导致未装 TOP 直接
  `NoClassDefFoundError: mcjty.theoneprobe.api.IProbeInfoEntityProvider`；
  Jade/WTHIT 走 `@WailaPlugin` 注解扫描不受影响。修复平台：forge_1_20_1 /
  v1_21_1 / v26_1_2 / v26_2。

### 工程（2.0.1 发布批次收尾）
- **玩家名日志移除（六平台，隐私）**：各平台 `CsgoBox.onClientSetup` 删除
  `'MINECRAFT NAME >>'` 日志（连带移除不再使用的 Minecraft import）——日志不再
  记录玩家名，减小隐私噪音。
- **批量开箱任务队列有界化（服务端稳健性）**：`BULK_COMPUTE_POOL` 改用
  `ThreadPoolExecutor`（64 有界队列 + 拒绝日志）——高并发批量开箱请求不再无界积压。
- **构建确定性**：ForgeGradle 按模块精确 pin（forge_26_1_2 / forge_26_2 → 7.0.34，
  forge_1_20_1 → 7.0.31，取代动态区间 `[7.0.17,8)`），`gradle.properties` 清理
  死属性/弃用项并补齐各模块构建脚本；jar 时间戳改用确定性来源，构建缓存可命中。
- **CI 六平台构建矩阵 + 平台漂移门禁**：`.github/workflows/build.yml` 扩为六平台
  矩阵；新增 `scripts/check-platform-drift.py` 与 `drift-baseline.json` 漂移门禁；
  box-editor schema 一致性断言接入 `box-editor-smoke.yml`。

### 新增（Shader 兼容：Iris / Oculus 降级，P6）
- 每平台 `AnimRenderOps` 新增私有 `isShaderModActive()`（检测 `iris`/`oculus`，
  NeoForge 用 `ModList.get().isLoaded`，Forge 26.x 用静态 `ModList.isLoaded`）。
- `supports3D()` 改为 `!isShaderModActive()`；`renderItem3D` 在 shader 激活时
  内部回退 `renderItem2D`（含 TACZ 枪械分支）——**公开 op 表面不变，drift 门禁通过**。
- `docs/SHADER-COMPAT.md`：行为矩阵 + 回归测试清单；并记录
  `fade_in_blur` 后处理资源当前**无 Java 引用**（未接线，留待审计）。

### 设计文档（P5 + 立项待办）
- **`docs/DESIGN-jade-wthit-integration.md`**（P5）：Jade/WTHIT 集成设计定稿——
  范围修正为方块/掉落物实体（手持物品已由 P1 tooltip 覆盖）；API 已从克隆源码核实
  （Jade `@WailaPlugin`+`registerClient`+`registerBlockComponent`；WTHIT
  `IWailaPlugin.register(IRegistrar)`）；给出可粘贴 provider 代码 + gradle/mods.toml
  接线模板。**因离线无 API jar 缓存，接线排到联网后**（`build.gradle` 未动，不破坏构建）。
- **`docs/DESIGN-rarity-mapping.md`**（RFC 草案）：`csgobox:rarity` 语义组件 +
  `rarity_map.json` 映射表 + Apotheosis 弱依赖，待评审。
- **`docs/DESIGN-terminal-protocol.md`**（设计草案）：终端机谈判泛化为通用 NPC
  交互协议的三阶段渐进路线 + 边界，未排期。

## [2.0.0] - 2026-09-09

> 基于 `2.0.0-beta` 的正式发布版本，6 平台同步发行（NeoForge v1_21_1 / v26_1_2 / v26_2 + Forge forge_26_1_2 / forge_26_2 / forge_1_20_1）。

### 更改（配置收窄）
- **移除全部玩家向 / 开发向配置项（不允许配置，行为硬编码为固定默认值）**：从 `csgobox.toml` 删除 `openSoundVolume` / `tickSoundVolume` / `finishSoundVolume`（音量固定 100/50/100）、`animationSpeed` / `animationSpeedMultiplier` / `totalAnimationTicks`（开箱动画固定 145 tick，顺带消解三旋钮重复配置）、`showItemNames`（预览固定显示物品名）、`backgroundStyle`（背景固定半透明主题灰）、`blurRadius`（开屏菜单模糊固定 8）、`enableDebugLogging`（调试日志固定关闭）。`CsboxConfig` 六平台由 17 字段收窄为 7 个服务端/服主向字段（`[general]` 的 `globalDropRatePercent` + `[advanced]` 的 `loadDefaultBoxes` / `enableAchievements` / `enableHotReload` / `bulkOpenCount` / `jsonErrorAudience` / `damageItemByWear`），`AnimationSpeed` / `BackgroundStyle` 枚举删除；`docs/CONFIGURATION.md` 同步更新（并修正 `jsonErrorAudience` 枚举文档 `ALL`→`EVERYONE`、`globalDropRatePercent` 范围「0-1000」→「0=关闭,无上限」、平台数四→六）。
- 六平台同步（v1_21_1 / v26_1_2 / v26_2 / forge_26_1_2 / forge_26_2 / forge_1_20_1）。

### 更改（Forge 箱子定义同步对齐）
- **Forge 三平台补上服务端全量箱子定义同步**（对齐 NeoForge）：新增 `PacketSyncBoxDefinitions`（forge_1_20_1 走 `SimpleChannel` + `FriendlyByteBuf`，forge_26_1_2 / forge_26_2 走 `CustomPayloadEvent` + `StreamCodec`），序列化整份 `BoxRegistry`（`BoxDefinition.encode/decode` / `BoxDefinition.STREAM_CODEC`）。
  - **玩家加入时**：`ModEvents.playerLoggedIn` 对每个 `ServerPlayer` 发送 `PacketSyncBoxDefinitions.ofAll()`；
  - **`/csbox reload` 后**：`CsboxCommand.reloadBoxes` 调用新增的 `CsgoBox.broadcastBoxDefinitions()` 全服广播；
  - **文件热重载后**：`BoxFileWatcher` 回调 `reloadPreserving()` 后经 `server.execute` 广播；
  - **客户端**：`clear()` + 逐个 `register()` 覆盖本地 `BoxRegistry`（forge_1_20_1 同时 `BoxJeiSync.onBoxRegistryChanged()` 刷新 JEI）。
  - 效果：专用服务器下客户端定义内容（权重/价格/物品清单/JEI 概率）不再依赖本地 JSON 是否一致，始终以服务端为准——与 NeoForge 架构一致（动态**物品注册**仍需本地 JSON，与 NeoForge 相同）。
- AGENTS.md 文件差异矩阵同步：`PacketSyncBoxDefinitions` 六平台 ✅，forge 文件数 +1（79/80/88）。

### 修复（终端机）
- **「检视」子屏返回后终端机屏幕失联**：右键报价物品进 `CsLookItemScreen` 再返回时，`TerminalScreen` 是同一实例被 `setScreen(previousScreen)` 重新显示，构造函数不会重跑——此前 `OPEN_INSTANCE` 保持 null、服务端 `OPEN_UID` 绑定也被隐式 close 清掉且没有重发 `PacketTerminalOpen`，导致返回后购买被 INVALID 拒绝、拒绝被静默忽略（本地与服务器状态分叉）。现在 `TerminalScreen` 在 `init()`（re-show 每次都会调用）恢复单例、重置 `closeSynced`/`stateReceived`、刷新 requestId 并重发 Open 包重挂绑定；同时右键检视在确认对话框打开（含「交易中」等待态）时不再响应，避免购买飞行中被顶开。
- **服务端 reject 后 typing 门限与客户端动画对齐**：`rejectForced` 推进下一轮时 `roundStartMs` 不再设为拒绝时刻，而是 `+ REJECT_BUSY_MS(450ms)`——服务端买/拒门限从「拒绝后 1100ms」延到与客户端「450ms busy + 1100ms typing」一致的 1550ms，堵住改包客户端提前 450ms 购买下一轮报价的口子。
- **PENDING 会话服务端重启恢复不再白等 1.1s**：`NegotiationModel.restore` 对 PENDING 快照把 `roundStartMs` 回拨一个 typing 窗口（`nowMs - TYPING_MS`），重开即可立即买/拒，与内存态 `syncClose` 的「PENDING 保留原 roundStart」语义一致。
- **禁用态胶囊不再触发按压**：`TerminalActionBar.mouseDown` 仅在 `status == PENDING` 时开始接受/拒绝蓄力，typing/busy/failed 的禁用胶囊按下去不再读条（此前只是视觉禁用、实际仍会触发按压，靠模型/服务端兜底）。
- 六平台同步（v1_21_1 / v26_1_2 / v26_2 / forge_26_1_2 / forge_26_2 / forge_1_20_1），`:common:test` 与六平台 `compileJava`、`PlatformSmokeTest`、`check-animops-drift.sh`、`check-version.sh` 全通过。

## [2.0.0-beta] - 2026-08-22

> 版本说明：此前内部开发的 1.0.7 / 1.0.8 线不再单独发行，以下全部功能合并为 **2.0.0-beta** 一次性发布。

### 概述

2.0.0 是本模组自 1.0.6 以来最大的一次功能跃迁：从「单纯的开箱动画」扩展为一条**完整的 CS 风格军备经济线**——

- **开箱核心**：恢复并加固批量开箱（服务端权威 + 异步预计算 + 流水揭晓），钥匙判定、创造模式消耗、扣减时机等边界全部收口；
- **终端机（本版本最大新增玩法）**：一台可谈判的「军火商终端」——用武库点数向军火商买货，5 轮报价逐轮讨价还价，服务端权威会话（重开续谈 / 转手锁死 / 超时·谈崩·成交三终态销毁物品 / 世界级持久化）；
- **世界生成与经济闭环**：军火商职业村民 + 武库商小屋（野外据点 + 原版村庄自然生成双通道），开箱 → 武库点数 → 拆解/终端购买 → 再开箱的循环成型；
- **可查、可扩展**：JEI 开箱概率查询（多人同步）+ KubeJS/Java 事件三件套，整条经济线对整合包作者脚本化开放；
- **平台与工程**：平台数增至 6（新增 MC 1.20.1 Forge），全部 26.x Forge 实验模块追平功能线；渲染统一收口到每平台唯一的 `AnimRenderOps` 门面（CI 漂移门禁守护），Blur 模组软适配 + `blurRadius` 背景模糊增强。

### ⭐ 重点更新

| 重点 | 内容 | 覆盖平台 |
|---|---|---|
| ⭐ **终端机谈判系统** | 武库点数购买 + 5 轮谈判 + 随机磨损报价（无耐久物品按磨损加罚价）+ 3 小时倒计时；服务端权威会话锁（重开续谈）、世界级持久化、转手锁死；成交 / 谈崩（5 轮全拒）/ 超时三种终态均销毁终端机物品 | NeoForge 4 平台 + forge_26_1_2 |
| ⭐ **武库商与军火商生态** | 军火商职业村民（防解雇/防消失加固）、武库商小屋野外据点（structure_set + 商店宝箱）、**接入原版 5 群系村庄道路自然生成**；手建版结构模板替换脚本版 | 全平台（纯数据驱动） |
| ⭐ **批量开箱恢复** | 1.0.6 屏蔽解除：Shift+右键总览屏 → 二次确认 → 服务端权威计数 + 异步线程池预计算 + 主线程扣减 + 底部上升流水揭晓屏；异步窗口越界缺陷已修 | NeoForge 3 平台 + forge_26_1_2 |
| ⭐ **JEI 开箱概率 + 多人同步** | 自定义「开箱概率」分类（服务端同口径概率）、任意掉落物反查来源箱、`PacketSyncBoxDefinitions` 全量同步盒定义（MP 客户端 JEI 完整可用） | v1_21_1 / v26_1_2 / v26_2 |
| ⭐ **KubeJS/Java 扩展三事件** | `BoxOpeningEvent`（可取消）/ `TerminalBuyEvent` / `ArmoryRecycleEvent`（可取消）——开箱前置校验、终端经济记账、拆解黑名单一站式脚本化，`docs/KUBEJS-EVENTS.md` 附示例 | NeoForge 3 + forge_26_1_2 |
| ⭐ **新平台：MC 1.20.1（Forge）** | 第 6 个平台模块 `forge_1_20_1`（MinecraftForge 47.4.22 / Java 17），全功能线回移；Networking/Capability/渲染三大重写，TACZ 检视完整保留 | forge_1_20_1 |
| ⭐ **TACZ 第一人称检视** | TACZ 枪械新增独立第一人称检视屏（真实枪械模型视口 + 检视动画），无 TACZ 环境静默降级 | v1_21_1 / forge_1_20_1 |
| ⭐ **渲染工程化** | `AnimRenderOps` 每平台唯一渲染门面（13 op，6 屏 + 3 助手全收口、零原始 draw 残留），`check-animops-drift.sh` CI 门禁；Blur 软适配 + `blurRadius` 配置 | 全平台 |

> **升级须知**：
> - **终端机出厂即空箱**：2.0.0 起不再自动生成 `terminal.json`——创造栏的终端机与默认箱一样全空，自建 `terminal.json`（声明 `"type": "terminal"`）后才绑定谈判奖池；已有的用户配置不受影响。
> - 旧版（v2.0.0 之前）`terminal.json` **自动迁移**（补 `"type": "terminal"`、删除遗留 `key`）；缺 `type` 的终端配置会被拒绝加载并报错——**杜绝静默退化成免钥匙免费开箱**，详见 `docs/CONFIGURATION.md`。
> - 教程文件随版本更名为 `_tutorial_v2.0.0-beta*.md`，首次启动自动下载新版并清理过期教程。
> - jar 产物名变为 `csgobox-<mc>-2.0.0-beta.jar`。

### 新增

#### 终端机（本版本核心玩法）

> 终端机是一条独立的「谈判式购买」玩法线：以武库点数向军火商购买开箱产物，5 轮报价可接受可拒绝；会话由服务端全权持有——重开续谈、转手锁死、持久化续算，成交 / 谈崩 / 超时三种终态都会销毁终端机物品本身。


- **终端机物品 `terminal`**：GLB 造型 3D 体素模型（2.5D 等距观感）+ 原创 4 面 PBR 贴图 + 创造标签注册

- **终端机屏幕 `TerminalScreen`（HTML 原型全量迁移）**：`design/terminal-chat.html`（1086 行）11 区域全部实现，三平台（1.21.1 / 26.1.2 / 26.2）同构；`common/terminal/` 新包承载纯 Java 状态机与时间轴（`NegotiationModel` 5 轮谈判状态机 IDLE/TYPING/PENDING/ACCEPT_BUSY/REJECT_BUSY/CLOSED/FAILED + 1100ms 打字锁 + 倒计时 2天23:57:45 每秒递减；`TerminalAnims` cubic-bezier/缓动/错峰翻牌/扫描/轮换纯函数；`WearBands` 五档磨损；`TerminalPalette` 调色板），JUnit 覆盖（谈判全流程/倒计时长跳/缓动/档位）；平台层拆 `gui/terminal/` 4 个渲染助手（ChatRegion / ActionBar / OfferRegion / BottomRow）只经 AnimRenderOps 原语渲染（门面 13 op 零新增，drift 检查保持 3 平台 OK）；10 个预烘焙 PNG 资产（圆角白膜/打字点/512px 点阵 tile/扫描带/径向光/马赛克头像/灰度水印/3 把武器 14° 斜置双色渐变）由 `scripts/gen-terminal-assets.py` 生成并经 `TerminalAssetsTest` 守护；交互：长按胶囊 700ms 确认、批量上限下拉、3D 检视自转拖拽、ESC/✕ 关闭恢复 HUD（26.2 走 `HudVisibility.show()`）；1.21.1 `AnimRenderOps` tint 变体内部补 `setShaderColor(1,1,1,1)` 复位（根治历史泄漏隐患）、`RenderFontTool` 补 `drawStringClamped` 双重载；lang 增补 26 键（对话 5 条/皮肤名/稀有度/计数/提示/系统消息，中英）；移除 `CsboxProgressScreen 2.java` 残留副本

- **终端机屏幕关闭逻辑修正**：移除两个终端屏 `onClose` 中无条件的 `hideGui = false`（v26_2 为 `HudVisibility.show()`，屏幕从未隐藏 HUD，此前会破坏玩家 F1 隐藏 HUD 状态）；新增 `removed()` 清理静态 `OPEN_INSTANCE` 单例（被 `setScreen` 顶替/死亡时 MC 只调 `removed()`，此前残留脏引用会命中迟到的购买回包）；长按「接受/拒绝」胶囊后拖出胶囊再松手不再触发（`TerminalActionBar.mouseUp` 校验释放点仍在胶囊内）。
- 以上四处修复四平台同步（v26_1_2 / v26_2 / v1_21_1 / forge_26_1_2），各平台 `clean compileJava` 通过，`:common:test` 与 v26_1_2 `PlatformSmokeTest` 通过，forge L0-L3 门禁 7/7 PASS。

- **终端机会话锁（重开续谈，未成交不重开）**：服务端按「玩家 UUID + 箱子 ID」持有每个终端机的谈判会话（新增 `TerminalSessionManager` / `TerminalSession`，common `NegotiationModel` 补 `Snapshot`/`restore`/`rejectForced`/`buyForced`/`syncClose`），开屏发 `PacketTerminalOpen` 取锁并下发全量快照 `PacketTerminalState`（轮次 / 状态 / 聊天历史 / 倒计时 / 报价上限 / 5 轮报价与物品 / 区域 10 槽位物品），关屏发 `PacketTerminalClose` 钉住当前轮与 TYPING/PENDING 状态——玩家未成交或未满 5 轮拒绝前重开终端机，对话、报价、物品与上次离开完全一致；5 轮全部拒绝（FAILED）或成交（CLOSED）后锁自动释放，下次开启为全新谈判、重新采样。拒绝改走 `PacketTerminalReject` 服务端强制推进（客户端只播本地动画，不依赖回包），购买 `PacketTerminalBuy` 按服务端当轮实际物品逐字段校验（消除伪造 `offerItem` 提级低买）。

- **终端机会话锁与计时器四平台同步**：`TerminalSessionManager` / `TerminalSession` / `TerminalRoundData` / 4 个新 packet（Open/State/Reject/Close）+ `TerminalOfferItems` / `TerminalOfferRegion` / `TerminalScreen` / `PacketTerminalBuy` / `ModEvents` tick 挂接全部同步 v26_1_2 / v26_2 / v1_21_1 / forge_26_1_2（forge 走 `Networking` 注册与 `CustomPayloadEvent` 适配）；各平台 `clean compileJava` 通过，`:common:test` 通过（NegotiationModel 新增快照恢复 / 强制推进 / 倒计时过期用例），v26_1_2 `PlatformSmokeTest` 与 forge L0-L3 门禁 7/7 PASS。

- **终端机会话持久化 + 转手锁死 + 购买销毁**：会话与「已销毁 uid 集合」落盘 `<world>/csgobox/terminal_state.bin`（`TerminalStateStore`，魔数 + VERSION=3，随服务端启停 bind/unbind，任何变更即时写盘；v3 起 SystemEntry 历史带可翻译参数）；超时未能在原主身上确认销毁（离线 / 放容器 / 已转手）的终端机，uid 进已销毁集合——该 uid 无论落到谁手里，下次打开当场销毁并清理过期 uid；已打开但未过期、且正被**他人**活跃会话持有的终端机转为锁死态，军火商发「去问问xx吧。」——物主名字盖在终端机物品组件 `terminal_owner` 上（服务端创建新会话时盖章，转手/重启/物主离线都可用），另优先用在线玩家名处理改名（新 lang key `csgobox.terminal.sys.locked`，FAILED 状态天然禁用接受/拒绝，服务端买/拒按发送者会话键校验，无法越权交易）；购买成功后终端机物品与 uid 一并销毁并释放会话锁（`PacketTerminalBuy` 成功路径 `removeByUid` + `setCount(0)`）。四平台同步，各平台 `clean compileJava` 通过，`:common:test` 与 forge L0-L3 门禁 7/7 PASS。

- **终端机计时器落实（服务端权威，原版 tick 驱动）**：倒计时改由服务端持有——四平台 `ModEvents.serverTick`（原版 `ServerTickEvent`）每秒驱动 `TerminalSessionManager.tickSessions`，按世界运行时间（世界游戏刻 × 50）推进每会话倒计时——世界暂停/服务端停机不计时，重启后精确续算；玩家打开终端机与军火商对话即开始计时，超时未成交的会话与 5 轮拒绝同样自毁（`FAILED` + 新系统消息「交易超时，军火商已离开。」，锁释放、下次重开全新谈判）。common `NegotiationModel` 新增 `tickServer`（只推进倒计时与过期，不碰轮次转换——打字/出价动画仍归客户端）与 `expire`；客户端屏同步自过期（倒计时归零原地翻转 FAILED 横幅），`PacketTerminalClose` 不再上报倒计时（服务端权威，杜绝客户端回填时间复活已过期会话），`PacketTerminalState` 增补 `boxId` 字段用于屏侧校验（顺带修复「快速切换两个终端机时迟到的旧会话快照误入新屏」竞态）。

- **终端机默认超时改为 3 小时 + 删除启动屏钥匙计数残留**：`NegotiationModel.COUNT_INITIAL_MS` 由遗留的调试值「2 天 23:57:45」改为 3 小时（common 单点，四平台共用）；`TerminalBootScreen` 移除 `boxKeyCount` / `keyRl` / `itemKey` 及钥匙图标与「需要钥匙」文案——终端机打开不消耗钥匙，启动屏不再误导玩家（四平台同步，各平台 `clean compileJava` 通过，`:common:test` 104 用例通过，forge L0-L3 门禁 7/7 PASS）。

- **终端机打开悬挂兜底**：服务端 `PacketTerminalOpen` 对「主手已非终端机」的提前 return 改为回 `PacketTerminalState.unreachable(...)` FAILED 快照（新增 `sys.unreachable` lang key「无法联系军火商，请重新打开终端机。」），不再静默不回复；客户端 `TerminalScreen` 新增 5 秒无有效回复超时——仍未收到匹配 `requestId` 的会话快照时发提示并关闭屏幕，杜绝「开屏瞬间切热栏 / 死亡 / 服务端异常」导致的永久空白等待（四平台同步，各平台 `clean compileJava` 通过，`:common:test` 通过，forge L0-L3 门禁 7/7 PASS）。

- **终端机谈崩自毁（5 轮拒绝销毁物品）**：谈判破裂与超时/成交一致，终端机**物品本身**消失——`PacketTerminalReject` 服务端强制推进到第 5 轮变 `FAILED` 时，主手终端机当场 `setCount(0)` + `removeByUid` 立即释放会话锁 + 系统消息「谈判破裂，军火商已离开。」（新增 `sys.broke` 中英 lang key）；未满 5 轮仍只 `markDirty()`。玩家发拒绝时终端机必然在主手（reject 以主手定位会话），无需超时路径的已销毁 uid 兜底；销毁后关屏 `PacketTerminalClose` 查表 null 安全 no-op。终态语义统一：成交 / 谈崩 / 超时三种终态全部销毁物品（四平台同步，各平台 `clean compileJava` 通过，`:common:test` 通过，forge L0-L3 门禁 7/7 PASS）。

- **终端机超时自毁（物品消失）**：超时未成交不仅释放谈判锁，**终端机物品本身也销毁**——终端机首次打开时服务端在其物品组件上打唯一 `terminal_uid`（`DataComponentType<String>`，四平台注册），会话与该 uid 绑定；倒计时归零时服务端从玩家背包（主栏+护甲+副手）销毁持有该 uid 的终端机并提示「终端机已超时自毁。」，改名/放箱子不影响定位；离线或放在容器里的终端机，下次打开时由「已销毁 uid 集合」兜底当场销毁（开屏返回 FAILED 状态而非悬挂）。`PacketTerminalOpen` 改为以服务端主手物品为权威并处理销毁路径，`onTerminalState` 先重置静态物品表防残留上一台数据。

- **终端机报价磨损改为随机 + 无耐久条物品磨损惩罚（v2.0.0）**：终端机 5 轮报价的磨损值不再按皮肤固定（MW 0.1138 / WW 0.4022 / FT 0.3074），改为**与开箱同款的服务端随机**——`TerminalSession.create` 会话创建时每轮 `rnd.nextFloat()`（0~1 均匀，服务端采样权威，`NegotiationModel` 无 offerSource 的兜底同规则）；聊天卡片磨损行改显该报价**实际**档位（`WearBands.tierIndex(offer.wearVal())`，删除废弃常量 `SKIN_WEAR_VAL` / `SKIN_WEAR_KEYS`）。配套：购买时若该轮实际给予的物品**没有耐久条**（`isDamageableItem()` 为假），磨损不再无意义——按 `WearPenalty`（common 纯函数，`ceil(磨损值 × 20)`，每 5% 磨损 = 1 武库点数，0~+20）在等级基础价上追加惩罚价：磨损越多，购买点数越多（FN 边缘 +0 ~ 战痕累累 +20）；有耐久条的物品维持原行为（磨损 → 扣耐久，不加价）。定价服务端权威（`PacketTerminalBuy`），客户端 `TerminalOfferItems` 同公式显示最终价，报价卡片 / 计数 / 接受按钮价格自动含惩罚，确认对话框新增「含磨损惩罚 +X」提示（新 lang 键 `csgobox.terminal.confirm.price.penalty` 中英）。四平台同步（common `WearPenalty` + 单测，各平台 `clean compileJava` 通过）。

- **终端机供给与宝箱统一（出厂即空箱）**：首次启动不再自动写入
  `config/csbox/terminal.json`（删除 `BoxDefaults.TERMINAL_DEFAULT_JSON` 与
  `writeDefaultTerminalIfMissing`，6 平台 12 处调用全部移除）——终端机与
  `csbox` 默认箱一样**全空**：创造栏终端条目保留但为空箱状态（打开为空
  谈判屏），自建 `terminal.json` 并声明 `"type": "terminal"` 后才绑定奖池；
  空文件视为合法未配置状态，损坏文件备份为 `terminal.json.corrupt-<时间戳>`
  后移出加载路径（不回写默认配置）。

- **终端机与宝箱共享逻辑封装**：`BoxDefinition.isTerminal()` 集中类型判定；
  `ModItems.boxItemFor()` 统一「定义 → 物品类」映射，创造栏单循环覆盖终端机 /
  动态箱子；`ItemCsgoBox.openScreen()`
  多态打开入口（终端机覆写为启动屏），右键事件不再按物品类先后分支；怪物掉落
  复用同一映射，终端定义配置掉落时掉出对应物品类。

- **军火商台词池扩充 + 每局随机台词**：谈判台词由固定 5 条剧本扩展为 12 条池（新增 7 条商人台词，如「略有磨损。有一两道划痕，但不耽误干活。」「眼光这么高？挺好。接下来这件才是黄金标准。」等），每局开局从池中随机抽取 5 条不重复组成当轮剧本——重开终端/新谈判台词有变化，5 轮报价结构不变；`NegotiationModel` 新增 `roundLine` 实例洗牌（Fisher-Yates 部分洗牌），`start()` 与新实例构造各洗一次（restore 恢复的会话沿用实例内台词顺序，历史台词不受影响）；中英 lang 新增 `line.5`~`line.11`。`:common:test` 更新（台词断言改为池成员校验 + 新增「5 轮台词唯一」用例）。

- **终端机 type 字段唯一判定 + 字段严格分离（v2.0.0）**：JSON `type` 字段成为物品注册的唯一判定机制——`"type": "terminal"` 注册 `ItemTerminal`，`"type": "csbox"`（或省略）注册普通 `ItemCsgoBox`；运行时 `BoxDefinition.isTerminal()` 同步改为读 `type`，不再按「id + key」派生。**终端机不再有 `key` 字段**（2.0.0 起终端机出厂即空箱、不再生成默认 `terminal.json`；自建配置须声明 `"type": "terminal"`，schema 验证器对终端机残留 `key` 报错，`/csbox info` 不再显示终端机的钥匙行）。旧版（v2.0.0 之前）配置自动迁移：注册前 `BoxDefaults.upgradeLegacyTerminalConfig` 为无 `type` 的 `terminal.json` 补 `"type": "terminal"` 并删除遗留 `key`；迁移未覆盖时 `terminal.json` 缺 `type` 会被拒绝加载并给出明确 LoadError——**杜绝静默退化成免钥匙免费开箱**。四平台同步（`BoxDefinition` 增 `type` 字段含 stream codec，各平台 `clean compileJava` 通过，`:common:test` 新增 5 个 type 分离用例全绿）。

#### 武库商与军火商（世界生成 / 村庄经济）

- **武库商小屋（世界生成结构）**：新增 `csgobox:arms_dealer_hut` 结构——军火商的野外据点：深板岩砖地基 + 红砖墙 + 深板岩石砖房顶小屋内置武库拆解台（深板岩柜台展示）+ 军火商村民（`arms_dealer` 职业 Lv.1，名字牌「军火商」，`PersistenceRequired` 防消失 + `Xp:1` 免疫 26.x `ResetProfession` 解雇，保证认领工作台前职业稳定）+ 商店宝箱（战利品表 `csgobox:chests/arms_dealer_hut`：武库点数/基础箱/铁钥匙/绿宝石/铁锭）+ 工作台/床/灯笼/铁栏杆窗。纯数据驱动（`common/src/main/resources/data/csgobox/{structure,worldgen,loot_table,tags}`，四平台共享、零 Java 改动）；structure_set（spacing 30 / separation 10）+ jigsaw 单模板生成，覆盖陆地群系（自定义 biome tag `#csgobox:has_structure/arms_dealer_hut`）；模板 NBT 由 `scripts/gen-arms-dealer-hut.py` 生成（NBT 不手改，脚本为唯一事实来源），villager/chest NBT 与 structure JSON 格式已对照 1.21.1 与 26.2 原版 jar 核验。小屋村民与交易升级机制不变（Lv.1 起，交易升级）。

- **武库商小屋结构改由玩家手建版（替换脚本版）**：`csgobox:arms_dealer_hut` 模板换为游戏内手工建造 + 结构方块导出的布局（8×7×9，深板岩砖地基 + 红砖墙 + 深板岩瓦屋顶 + 左右侧铁窗，前后墙不再嵌铁窗）；新增 `scripts/import-arms-dealer-hut.py` 作为导入唯一事实来源——从结构方块导出 NBT 生成模板时保留方块布局原样、去掉 `DataVersion`（1.21.1 与 26.x 均按原样加载）、村民实体规范化（删除写死的世界坐标 Brain 记忆 / Offers / 固定 UUID 与动态字段，补 `Xp:1` 免疫 26.x 解雇 + 名字牌 + `PersistenceRequired`）；`gen-arms-dealer-hut.py` 弃用保留（防呆注释防误跑覆盖）。

- **武库商小屋接入原版村庄道路**：新增 `arms_dealer_hut_{plains,desert,savanna,snowy,taiga}.nbt` 五群系副本——在用户手建版小屋东墙开口 `(7,1,6)` 处补 jigsaw 块（`name=target=minecraft:building_entrance`，`orientation=east_up` 对接街道常见 `west_up` 房屋接口，`pool=<群系>streets`，`joint=aligned`），并注册进 5 个原版村庄房屋池（`data/minecraft/worldgen/template_pool/village/<biome>/houses.json`，weight 6）——村庄自然生成时小屋从街道接口正常连接生成（含军火商村民与商店宝箱）；`scripts/add-village-jigsaw.py` 为唯一事实来源（基础模板 `arms_dealer_hut.nbt` 保持无 jigsaw 不变，独立 structure_set 野外生成不受影响）。

#### 批量开箱（1.0.6 屏蔽 → 本版恢复）

- **恢复批量开箱**（1.0.6 屏蔽 → 2.0.0 恢复）：移除 1.0.6 的两处屏蔽——客户端入口 `ClickEvent` 的 shift 硬编码 `false`（恢复 `mc.options.keyShift.isDown()`，Shift+右键进总览屏）与 `PacketCsgoBulkProgress` 的 `BULK_OPEN_ENABLED` 服务端开关；恢复服务端权威计数（箱/钥匙/`bulkOpenCount` 上限）→ 异步线程池计算 → 主线程扣减的完整链路；另修复恢复后暴露的边界缺陷：`finalizeBulkOpen` 复核时 `actualK` 未 clamp 到已计算结果数（异步窗口内库存增长会致 `results.subList` 越界、整批中止且重试必失败），现按 `Math.min(actualK, results.size())` 截断，剩余箱子下轮再开；1.21.1 / 26.1.2 / 26.2 三平台同步恢复（forge_26_1_2 实验模块一并同步）。

#### JEI 集成与多人同步

- **JEI 开箱概率分类 + 盒定义多人同步**：新增 JEI 集成（`v1_21_1` / `v26_1_2` / `v26_2` 三平台）——自定义「开箱概率」分类（recipeType `csgobox:box_open`），每个箱子一条配方：钥匙输入槽、箱子输出槽、物品池输出网格 20 格（4×5，超出画「…共 N 件」省略），左侧文本列显示掉落率、各级权重百分比（按 `grade.color()` 着色，最多 4 行 + 「…共 N 级」省略）与实体掉率行（实体名经 `EntityChineseMap`）；任意掉落物可反查「哪个箱子掉、单件概率多少」（tooltip「[等级] 权重 x/y · 单件 z%」）；分类图标用箱子物品栈（回退 `csgo_box`）。钥匙 `smithing_transform` 为原版数据驱动配方，JEI 已自动显示、无需代码适配。概率口径 = 服务端实际算法（common 新增纯函数 `BoxOdds`：`totalWeight` / `gradeChance` / `itemChance`，与 `OddsCalculator.pickGrade` / `GradeMap.pickRandom` 语义一致，`:common:test` 新增 7 用例全绿）。**盒定义多人同步**：新增 `PacketSyncBoxDefinitions`（playToClient 全量 `List<BoxDefinition>`，复用 `BoxDefinition.STREAM_CODEC`），玩家加入 / `/csbox reload` / 文件热重载后广播，客户端 `clear()`→`register()` 重灌注册表并触发 JEI 配方刷新（`BoxJeiSync` 静态桥，无 JEI 时零依赖）——纯多人客户端 JEI 数据完整可用，顺带修复此前 MP 客户端缺盒定义只能回退默认权重的问题。JEI 版本固定（19.44.0.401 / 29.22.0.73 / 30.20.0.154），`neoforge.mods.toml` 可选依赖（`mandatory=false`，side CLIENT）。`forge_26_1_2` 跳过：Modrinth 无 JEI 26.x Forge 构建。三平台 `clean compileJava` 通过。

#### KubeJS / Java 扩展

- **KubeJS/Java 扩展事件三件套（v2.0.0）**：新增 `BoxOpeningEvent`（开箱前、RNG/消耗之前，**可取消**——权限门槛 / 任务解锁 / 每日限量 / 活动箱直接脚本化，单开 count=1、批量按服务端授权批次触发一次，取消整批中止且不设冷却）、`TerminalBuyEvent`（终端机成交后通知：grade / price（含磨损惩罚）/ wearVal / item / round，覆盖「终端购买不触发 BoxOpenedEvent」的独立管线，支撑首次获得登记与武库点数经济记账）、`ArmoryRecycleEvent`（武库拆解台消耗物品前，**可取消**——物品黑名单刷点屏蔽，取消后输入保留、零产出）。三事件四平台同步（v1_21_1 / v26_1_2 / v26_2 走 NeoForge 事件总线 + `ICancellableEvent`，KubeJS 脚本 `event.cancel()` 原生可用；forge_26_1_2 走 Forge `MutableEvent` + 实例取消标志 + 自有 `BUS`），`docs/KUBEJS-EVENTS.md` 新增事件一览表、脚本示例与边界契约（RNG 后/发包前仍为禁区），并补充 `Java.loadClass` 只读访问配方（`BoxRegistry` / `BoxDefinition` / `CsgoBox.CONFIG` / `BoxJsonLoader.getLastLoadErrors`）。各平台 `compileJava` 通过、`:common:test` 通过、`check-animops-drift.sh` 无漂移。

#### 平台矩阵（新增 1.20.1，forge 线追平）

- **forge_1_20_1 实验模块（MinecraftForge 47.4.22 / MC 1.20.1 回移）**：新增第 6 个平台模块，将 2.0.0 线全部功能移植到 MinecraftForge 47.x（ForgeGradle 7.x + Java 17）：以 `forge_26_1_2` 为基准，复用 `common/` 全部纯 Java 逻辑；三大重写区域——Networking 改 `SimpleChannel`（14 个 packet）、Capability 走 `LazyOptional` + `AttachCapabilitiesEvent`、渲染层 `GuiGraphics` 直调（无 PIP 系统，`AnimRenderOps.renderItem3D` 降级 2D、`supports3D()` 返回 false）；DataComponent 存储回退为 ItemStack NBT，`StreamCodec`/`RegistryFriendlyByteBuf` 改 `FriendlyByteBuf` 手动序列化。不入 CI 矩阵与 3 平台镜像纪律/AnimRenderOps 漂移门禁，不入正式发行矩阵；JEI 集成暂未实现（与其他 forge 模块现状一致）。

- **forge_26_1_2 纳入同步开发（2.0.0 线）**：随 `v26_1_2` 基准同步终端机 / 军火商 / 村民等文件，手工适配 forge API（`ModItems` 补 `armory_point` / `terminal` 注册与创造栏条目、`ModBlocks` POI `Set` 包装、`CsboxConfig` 补 `BackgroundStyle` UI 段、`AnimRenderOps.renderItem3D` 适配 forge `Icon3DRenderState` 13 参 Euler 签名、`IconListTools` 移植 alpha 淡入版本、`ButtonPalette` 补 `CLOSE`、`GuiItemMove` 补 `Quat` 重载、`PacketTerminalBuy` 改 forge `CustomPayloadEvent` API、`Networking` 注册 terminal 包）；`build.gradle` 删除 2.0.0 排除清单；`clean compileJava` 通过，`test-forge-2612.sh` L0-L3 门禁 7/7 PASS，`PlatformSmokeTest` 基线守卫更新为 2.0.0 同步断言。

- **forge_26_2 追平 2.0.0 线**：以 `forge_26_1_2` 为基准整模块迁移（`scripts/port-forge-262.py` 包名 + Forge 26.1.2→26.2 API 映射 + 手工适配：`Options.hideGui` → `HudVisibility`、`setScreen` → `setScreenAndShow`、advancement 包迁移、PIP 渲染器保持 Forge 欧拉角方案），`build.gradle` 排除清单删除、`PlatformSmokeTest` 断言 2.0.0 物品；2026-08-18 全面审计：5 平台 `clean compileJava` 全通过、`test-forge-262.sh` 7/7 PASS、版本四同步 OK、资源一致性补齐（4 个物品定义从 `forge_26_1_2` 补入）。

- **forge_26_1_2 同步第二轮（Blur + 批量开箱管线对齐，仍 1.0.6 版本标签）**：
  Blur 软适配合入 forge 全部 6 屏（`CsboxScreen` 删 `extractBackground` override、
  背景 fill 移入 `renderBg` 走 `UiBackdrop.fill()` + `AnimRenderOps.fillGradient`；
  出货 / 确认 / 批量总览 / 批量结果 4 屏同管线；`CsboxProgressScreen`
  `extractBlurredBackground` 在 `ModList.isLoaded("blur")` 时走 vanilla 否则
  `AnimRenderOps.renderBlurredBackground`），顺带并入出货屏进入淡出 + `ItemDrag3D`
  拖拽与进度屏拒绝横幅；批量开箱对齐 v26：`PacketCsgoBulkProgress` 换
  `BoxStripGenerator`（`BulkOpenResult` 补 `fallback` 第 8 参、finalize 补回退分级
  修复循环，forge `PacketCsgoProgress` 新增 boxId 版 `resolveGrade`），
  `PacketBoxBulkResult` 按 `BULK_PER_PACKET=32` 分块、`MAX_PENDING_BULK` 64，
  客户端 `drainBulkChunks()` while 聚合全部 chunk；单开路径同步收口：
  `PacketCsgoProgress` 弃用手写 `itemList`+`AnimationStrip` 循环，改走
  `GradeMapCache.get(boxId)` 缓存池 + `BoxStripGenerator.generate` 统一抽条
  （并删除旧 Map 版 `resolveGrade`，仅留 boxId 版）；`/csbox` 命令按 v26
  收口对齐（`set`/`give`/独立 `errors`/`tutorial` 子命令移除，仅留裸命令帮助、
  `info` 含可选 box 参数并附加载错误列表、`reload` 含 `tutorial` 子命令、
  `nbt hand` 任意玩家可用，`BoxItemCodec` 补 `gson()` 访问器）；
  `clean compileJava` 通过，L0-L3 门禁 7/7 PASS。

- **ForgeGradle 固定 7.0.31（forge_1_20_1 构建加固）**：`forge_1_20_1/build.gradle` 插件声明由动态范围 `[7.0.17,8)` 固定为 `7.0.31`（与 `gradle.properties` 的 `forgegradle_version` 一致）——离线 / maven.minecraftforge.net 受限环境下，范围声明会解析到最新插件标记（如 7.0.35）而其实现构件未缓存、构建直接失败；同时明确 TACZ 不进 userdev 运行环境（生产 jar 的 mixin refmap 与 dev 官方映射名不匹配会崩），运行时验证走独立 `prod/` 目录装载正式 jar。

#### 渲染与视觉

- **AnimRenderOps 渲染门面（三平台渲染收口重构）**：每平台一份 `utils/AnimRenderOps.java` 作为**唯一渲染原语适配点**（文件头 `// era: legacy|decoupled` 标注时代，26.x 同代整文件镜像），6 屏（CsboxScreen / CsboxProgressScreen / CsboxBulkOverviewScreen / CsboxBulkResultScreen / CsboxLookItemScreen / CsboxConfirmScreen）+ 3 助手（IconListTools / GuiItemMove / ButtonPalette）的全部原始 draw 调用（`blitTextured` / `fill` / `fillGradient` / `scissor` / `flush` / `renderBlurredBackground` / `renderItem2D` / `renderItem3D`，共 13 个公开 op）收口到门面，全仓零原始 draw 调用残留（grep 审计）。关键点：legacy 门面内部强制 SRC_ALPHA blend、decoupled 走 RenderPipelines（自带 blend 状态，`setBlendNormal`/`flush` 空操作）；26.x `renderItem2D` per-item bounding box 居中、`renderItem3D` PIP 路径的 radians→degrees 转换内聚于门面；新增 UV+tint 雪碧图变体（CsLookItemScreen 工具栏，legacy 经 `RenderSystem.setShaderColor`、decoupled 传 blit 末参 tint）。同步清除 3 屏的帧首三连（`setShaderColor(1,1,1,1)`+`enableBlend`+`defaultBlendFunc`），1.21.1 残留 RenderSystem 仅深度开关与工具栏 tint 循环（有意保留）。跨平台签名一致性由 `scripts/check-animops-drift.sh` 守护（3 平台全 OK，CI `common-test` job 已接线），三平台 clean 编译验证通过。

- **Blur 模组背景模糊软适配**（`blur` 可选集成，不强制加载、无依赖声明）：主屏 / 出货屏 / 批量总览屏 / 批量结果屏 / 确认屏背景由不透明 `0xFF2a2a33` 改为半透明主题灰 `0x8C2a2a33`（新增 `backgroundStyle` 配置，`TRANSLUCENT` 默认 / `OPAQUE` 恢复旧观感；`common/OverlayColor#getBackgroundTranslucent()`），模糊世界透过背景显示；屏幕回归 vanilla 背景管线（26.x 删除 `CsboxScreen.extractBackground` override、全屏 fill 移入 `renderBg`，三平台共用一个 `gui/UiBackdrop#fill()` 取值助手），安装 Blur 模组后其淡入动画与模糊半径/渐变自动生效；进度屏 26.x `extractBlurredBackground` 在 `ModList.isLoaded("blur")` 时改走 vanilla 实现（Blur 动画生效），未装时维持"无视选项强制模糊"现状；终端机屏保持不透明（设计决策）。未装 Blur 时半透明背景遵循原版 `menuBackgroundBlurriness` 选项。设计文档：`docs/archive/superpowers/specs/2026-08-10-blur-mod-adaptation-design.md`

- **开箱屏背景模糊增强（`blurRadius` 配置）**：模组半透明屏（主屏 / 出货屏 / 批量总览 / 批量结果 / 确认屏 / 进度屏）打开期间，临时把原版 `menuBackgroundBlurriness` 提升到新配置 `blurRadius`（默认 `8`，原版默认 5；`0` = 不干预跟随原版），屏幕关闭后恢复原值——未装 Blur 模组时背景模糊感更强；安装 Blur 模组时仍由其自身半径接管（该路径用户在 Blur 配置里调）。实现为 `ScreenEvent.Opening` 客户端事件单点挂钩（四平台新增 `event/ScreenBlurBoost`，v26_2 经 `mirror.sh new` 镜像），`common/CsboxConfigDefaults` 新增 `BLUR_RADIUS` / MIN / MAX 常量，四平台 `clean compileJava` 通过、`:common:test` 152 用例全绿。

- **TACZ 第一人称检视（v1_21_1 / forge_1_20_1，可选集成）**：新增 `gui/FirstPersonInspectScreen` + `event/FirstPersonInspectHandler` 与 `compat/TaczInspectViewport`（接口 + Impl 双文件）——抽出 TACZ 枪械时可进入独立的第一人称检视屏，渲染 TACZ 真实枪械模型视口并播放检视动画；`CsLookItemScreen` 工具栏与 `CsgoBox` 注册接线，`ModList.isLoaded("tacz")` 门禁，未装 TACZ 或物品非枪械时静默降级为普通检视路径（不影响其它平台）。

#### 性能与命令

- **`BoxJsonLoader` 解析缓存**：JSON 按 SHA-256 内容指纹缓存解析结果，未变更文件跳过重复解析（`reload` / 首次启动多平台共享加载场景收益）；教程下载改后台线程执行，不再阻塞启动主线程

- **`/csbox` 命令收口**：`set` 调试子命令退役，`errors` / `tutorial` 并入 `info` / `reload`，帮助文本重写

### 更改
- **终端机报价与物品改为服务端采样**：5 轮 offer（皮肤 / 磨损 / 风格 / 编号 / 图案）+ 每轮实际给予物品 + 区域 10 槽位物品全部在会话创建时由服务端从箱子分级池一次性采样（原客户端 `TerminalOfferItems` 随机逻辑迁至 `TerminalSession.create`）；`TerminalOfferItems` 改静态查表、`TerminalOfferRegion` 删除本地随机池与逐轮缓存，客户端不再本地随机——重开一致性由服务端快照保证，客户端只负责渲染。
- **终端机供给与宝箱统一（出厂即空箱）**：首次启动不再自动写入
  `config/csbox/terminal.json`（删除 `BoxDefaults.TERMINAL_DEFAULT_JSON` 与
  `writeDefaultTerminalIfMissing`，6 平台 12 处调用全部移除）——终端机与
  `csbox` 默认箱一样**全空**：创造栏终端条目保留但为空箱状态（打开为空
  谈判屏），自建 `terminal.json` 并声明 `"type": "terminal"` 后才绑定奖池；
  空文件视为合法未配置状态，损坏文件备份为 `terminal.json.corrupt-<时间戳>`
  后移出加载路径（不回写默认配置）。
- **终端机与宝箱共享逻辑封装**：`BoxDefinition.isTerminal()` 集中类型判定；
  `ModItems.boxItemFor()` 统一「定义 → 物品类」映射，创造栏单循环覆盖终端机 /
  动态箱子；`ItemCsgoBox.openScreen()`
  多态打开入口（终端机覆写为启动屏），右键事件不再按物品类先后分支；怪物掉落
  复用同一映射，终端定义配置掉落时掉出对应物品类。
- **代码审查机制落地**：新增 `docs/CODE-REVIEW.md`（审查标准与流程，含 CS2-Box 专属 9 项审查清单）、`.github/PULL_REQUEST_TEMPLATE.md`（PR 提交自查模板）；CI 新增 `gametest.yml`（GameTest 集成测试，1.21.1 + 26.1.2，当前无用例时跳过）与 `pr-checks.yml`（PR 描述模板校验，脚本 `scripts/check-pr-description.sh`）；分支保护设置指南见 `docs/CI-PROTECTION.md`（required checks 需仓库 admin 手动执行，见该文档）
- **armory_point 贴图替换为原创金色硬币造型**（原素材存在版权风险，随 1.0.6 发布后玩家端自动生效）
- **开箱音效重编码**（`cs_open` / `cs_dita` / `cs_finish` 体积大幅缩减，文件更小、加载更快；音质待人工听感回归验证，验证记录见 docs/RUNTIME-UI-TESTING.md）
- **终端机会话锁与计时器四平台同步**：`TerminalSessionManager` / `TerminalSession` / `TerminalRoundData` / 4 个新 packet（Open/State/Reject/Close）+ `TerminalOfferItems` / `TerminalOfferRegion` / `TerminalScreen` / `PacketTerminalBuy` / `ModEvents` tick 挂接全部同步 v26_1_2 / v26_2 / v1_21_1 / forge_26_1_2（forge 走 `Networking` 注册与 `CustomPayloadEvent` 适配）；各平台 `clean compileJava` 通过，`:common:test` 通过（NegotiationModel 新增快照恢复 / 强制推进 / 倒计时过期用例），v26_1_2 `PlatformSmokeTest` 与 forge L0-L3 门禁 7/7 PASS。

### 修复
- **终端机购买步骤不再永久悬挂**：交易确认框进入「交易中」后若服务端回包始终不到（丢包 / 服务端异常），此前 ESC 与点击全被等待态吞掉、界面卡死——现在客户端 6 秒无回包自动关闭确认框并提示「无法联系军火商，请重新打开终端机。」（复用 `sys.unreachable` key，晚到的回包因 `requestId` / 对话框已关被丢弃）；服务端 `PacketTerminalOpen` 5 秒兜底已覆盖开屏，购买补上后开屏 / 购买两处都不再悬挂。
- **终端机购买不再受开箱冷却误伤**：`PacketTerminalBuy` 移除对开箱冷却 `isOpenBlockedStatic` 的校验（刚开完宝箱立刻买终端机不会被 INVALID 挡掉），购买成功也不再调用 `blockFurtherOpensStatic`（终端机成交后开宝箱不再被莫名冷却 10 tick）——终端机交易是经济系统而非开箱，不与开箱冷却共用。
- **终端机会话变更即时持久化**：拒绝推进 / 关屏状态钉住 / 点数不足提示此前只改内存态、未置 `dirty`——服务器重启后会话回滚到上一持久化点（拒绝的轮次复活、对话丢失），违反「重新打开与上次打开一致」；三处处理补 `TerminalSessionManager.markDirty()`（配合 1Hz tick 兜底写盘）。
- **关闭瞬间不再回卷已拒绝轮次**：玩家在拒绝动画（450ms）内关屏时，`PacketTerminalClose` 携带的是旧轮次，会把服务端已推进的会话「回卷」到被拒绝的报价——`syncClose` 前先比较轮次，`round < 服务端当前轮` 直接忽略，保证拒绝不可撤销。
- **持久化文件损坏不再崩服务端 tick**：`TerminalSessionManager.destroyTerminal` 对 `UUID.fromString` 加防御（损坏的 `terminal_state.bin` 中非法玩家 UUID 此前会让异常冒泡到 `ServerTickEvent` 崩服）。
- **终端机强制不可堆叠（四平台统一 1 个一组）**：v26_1_2 / forge_26_1_2 动态注册终端机时曾给 `Item.Properties` 预置 `stacksTo(16)`——26.x 中 `stacksTo` 写的是 `MAX_STACK_SIZE` 组件且初始化器链「先添加的后执行」，该 16 会覆盖 `ItemTerminal` 构造内的 `stacksTo(1)`，终端机可 16 个堆叠（破坏「每台独立 uid/锁」语义，打开一叠只打一个 uid、谈崩/成交整叠销毁）。修复并加固为**强制不可堆叠**：① 动态注册终端机分支不再传 `stacksTo`；② `ItemTerminal` 四平台 override `getDefaultInstance()` 强制盖 `MAX_STACK_SIZE=1`（任何创建途径的默认实例都不可堆叠）；③ 26.x 动态注册的 `DATA_COMPONENT_INITIALIZERS` 在注册表级对终端机 set `MAX_STACK_SIZE=1`（双保险）。普通箱保持 16 一组（批量开箱依赖堆叠，不受影响）。`ItemTerminal(Properties)` 构造补 javadoc 警告 26.x 组件链陷阱。
- 以上修复四平台同步（v26_1_2 / v26_2 / v1_21_1 / forge_26_1_2），各平台 `clean compileJava` 通过，`:common:test` 通过，forge L0-L3 门禁 7/7 PASS。

- **单开扣钥匙时机**：`PacketCsgoProgress.handleServer` 把 `tryConsumeKeys` 移到整条校验链（box_id / 权重 / 分级池 / 获胜索引 / 保底解析）全部通过之后——配置损坏或热重载竞态下不再出现「丢钥匙但没奖励」（此前钥匙先于最终校验被消耗）。批量同家族防御：`finalizeBulkOpen` 在整批结果全为空时直接中止、不消耗任何箱子与钥匙（坏配置不再整批吞物品）。
- **客户端钥匙判定覆盖全槽位**：`CsboxScreen` 单开点【开启】的钥匙检查与钥匙计数从「仅主物品栏」扩展到「主物品栏 + 护甲 + 副手」，并跳过箱子实例（与服务端 `tryConsumeKeys` 槽位覆盖和防误吞规则一致）——钥匙放在护甲/副手的玩家不再被客户端误判为「没有钥匙」而点不开箱子。
- **创造模式开箱不再消耗箱子**：单开 `box.shrink(1)` 与批量 `tryConsumeBoxes` 增加 `instabuild` 豁免，与钥匙/军械库点数在创造模式下的免费行为对齐。

- **终端机购买服务端数量校验**：`PacketTerminalBuy` 服务端授予物品前强制 `toGive.setCount(1)`——`isSameItemSameComponents` 不比较数量，伪造 `offerItem` 数量可「1 件价格买 64 件」；同时确认交易对话框进入「交易中」后 ESC 不再可关闭（此前 ESC 会关掉等待框，服务端已扣点给物而客户端静默丢弃结果、谈判停留在 PENDING）。
- **终端机屏幕关闭逻辑修正**：移除两个终端屏 `onClose` 中无条件的 `hideGui = false`（v26_2 为 `HudVisibility.show()`，屏幕从未隐藏 HUD，此前会破坏玩家 F1 隐藏 HUD 状态）；新增 `removed()` 清理静态 `OPEN_INSTANCE` 单例（被 `setScreen` 顶替/死亡时 MC 只调 `removed()`，此前残留脏引用会命中迟到的购买回包）；长按「接受/拒绝」胶囊后拖出胶囊再松手不再触发（`TerminalActionBar.mouseUp` 校验释放点仍在胶囊内）。
- 以上四处修复四平台同步（v26_1_2 / v26_2 / v1_21_1 / forge_26_1_2），各平台 `clean compileJava` 通过，`:common:test` 与 v26_1_2 `PlatformSmokeTest` 通过，forge L0-L3 门禁 7/7 PASS。


### 批量开箱 UI 打磨

对批量开箱（总览屏 / 流水揭晓屏）的一轮客户端 UI 打磨，六平台同步（v1_21_1 / v26_1_2 / v26_2 / forge_26_1_2 / forge_26_2 / forge_1_20_1）：

- **删除二次确认机制**：批量开箱不再经过独立的确认屏——总览屏点「开启」直接发送 `PacketCsgoBulkProgress` 并进入流水揭晓屏（`CsboxProgressScreen`）。扣减与库存复核仍由服务端权威执行，客户端少一步点击；确认屏 `CsboxConfirmScreen` 已从六平台删除，相关 `gui.csgobox.bulk.confirm_*` 文案与 `ScreenBlurBoost` 引用一并清理。
- **结果屏沉浸化**：揭晓屏打开期间隐藏 HUD（热键栏 / 准星，26.2 走 `HudVisibility`、其余 `options.hideGui`），并在 `onClose()` / `removed()` 双路径恢复——防死亡 / 重生（`setScreen` 只走 `removed()`）把 HUD 永久隐藏；同时每 tick 清空成就 / 配方 toast，避免其堆叠盖在揭晓屏上。
- **播放期按钮**：流水播放期间新增 **CLOSE** 按钮与 **SKIP** 并排（奖励已服务端发放，两者都不丢东西）；流水条目基线从 92% 屏高上移至 60%，按钮区上移至 80%，为下方内容留白。
- **3D 预览区重构**：`GuiRegion.preview` 缩小重排（宽 22%→18%、高上限 30%→24%、居中 42%→28%），并给 `Icon3DRenderState` 补 scissor 裁剪到预览边界——旋转模型不再溢出压到下方信息行，深色渲染目标背景不再盖住 UI。
- **总览屏布局**：信息行改为从预览区下缘动态起排（`preview.bottom() + 12`，45% 屏高下限），标题按缩放字号居中（`titleW = font.width(title) * scale`），六平台统一。
- **标题居中修正**：流水结果屏头部标题按缩放字号计算宽度后再居中（`titleScale` 1.4），消除长标题在缩放下的视觉偏移。
- **附带修复**：Forge 分支流水结果屏「收集」按钮原先渲染在 92% 但点击判定在 86%（hitbox 错位），现已统一为 92%；新增 `gui.csgobox.bulk.close` 中英文案。
- **「显示全部」网格可滚动**：结果屏「显示全部」视图重做——图标从 64px 上限缩至 44px、单元格间距加大（排版不再紧凑），网格限定在独立视口内（`scissor` 裁剪到「收集」按钮上方），**滚轮 / ↑↓ 方向键滚动浏览**全部合并条目（不再 64 项截断），右侧显示滚动条指示器，内容溢出时显示「滚轮 / ▲▼ 浏览」提示；新增 `gui.csgobox.bulk.scroll_hint` 文案、移除已废弃的 `gui.csgobox.bulk.more_items`。
- 验证：六平台 `clean compileJava` 通过、`:common:test` 全绿（含更新后的 `GuiRegionTest`）、`check-animops-drift.sh` 三 NeoForge 平台无漂移。

### 移除
- **终端机聊天区 ♞ 水印**（按玩家反馈，三平台 + forge 同步）：删除 `TerminalChatRegion.render()` 中象棋棋子字符（`U+265E`）水印绘制——该水印源自 `design/terminal-chat.html` 原型 `.watermark`（2.0.0 演示对齐 Task 5 落地），移除后聊天区保留点阵网格与标题条；`design/terminal-chat.html` 原型同步删除水印元素与样式，保持设计源与实现一致

## [归档] - 2026-08-09
### 平台归档（EOL）
- **v1_21_0 / v1_21_3 / v1_21_4 / v1_21_5 / v1_21_8 / v1_21_10 / v1_21_11 移出仓库**：仅玩家基数大的 1.21.1 / 26.1.2 / 26.2 三平台继续维护。7 个 EOL 模块的代码整体删除（最后状态保留在 tag `eol-legacy-21x-1.0.6`，需要时从该 tag 检出复活）；`settings.gradle` 的 `versionModules`、`gradle.properties` 的版本变量组、CI `build.yml` 矩阵（10 → 3 行）同步裁剪，`scripts/mirror.sh` 移除 legacy variant，legacy 专用迁移脚本（`merge-*.py` / `port-12111.py` / `port-focus.py` / `migrate-randomitem.py`）一并删除。

## [1.0.6] - 2026-08-08
### 概述
本版本完成 26.2 平台扩展、教程系统、动态 box item、开箱排行榜、10 平台矩阵（新增 v1_21_0）、GUI 设计系统（token + 容器化 + per-item 基线）、并发安全、磨损扣耐久、TACZ 检视视口与 CI 矩阵等全部开发批次。**批量开箱推迟至 1.0.7 发布**（代码已开发完成、本版本入口与服务端处理均屏蔽，详见下文 `[1.0.7]` 节）。下文按批次记录。

### 补记：forge_26_1_2 模块纳入 git 并发行（2026-08-12）
- **forge_26_1_2（MinecraftForge 26.1.2-64.1.0，Java 25）随 1.0.6 发行纳入 git 管理**。发行时先保持 1.0.6 特性基线（`forge_26_1_2/build.gradle` 对 common 源集/资源排除 1.0.7 线增量），**同日转入 1.0.7 同步开发线**：`build.gradle` 排除清单已删除，随 `v26_1_2` 基准同步终端机 / 军火商 / 村民 / Blur / 批量开箱恢复等增量（见上文 [2.0.0-beta] 节），`clean compileJava` 与 `test-forge-2612.sh` L0-L3 门禁 7/7 PASS；仍为实验模块，不入三平台正式发行矩阵与 CI。
- **资源修复**：补 5 个 1.0.6 基线物品模型定义（`assets/csgobox/items/{csgo_box,csgo_key0-3}.json`），修复模组物品（箱/钥匙/动态箱）紫黑棋盘格缺失模型；开箱屏箱子渲染改 PIP `Icon3DRenderState` 高清 3D 路径（`utils/GuiItemMove.java` 与 v26_1_2 `AnimRenderOps.renderItem3D` 对齐），消除放大像素化。
- **测试设施**：`docs/TESTING-FORGE-2612.md`（测试流程 + 发布门禁）与 `scripts/test-forge-2612.sh`（自动化门禁 L0-L3：clean 编译 / jar 产物校验 / 版本四同步 / 渲染门面漂移 / PlatformSmokeTest）；L4 经 mc_tools TestHelper 新增 forge-26.1.2 构建目标自动化 E2E（`test_csbox.sh` / `test_csbox_ext.py`）。发布门禁 L0-L3 7/7 PASS、L4 11P/0F/0W，详见 `docs/TEST-REPORT-FORGE-2612-2026-08-11.md`。
- **工程**：`settings.gradle` foojay-resolver-convention 0.9.0 → 1.0.0（修复 ForgeGradle 7 run 任务在 Gradle 9 的挂起）、`gradle.properties` 补 `net.minecraftforge.gradle.merge-source-sets=true`（dev 运行 mod 定位）、IDEA run 配置新增 `MC_Forge_26_1_2_*`（清理过时的 `MC_26_1_2/26_2_*Data` 配置）。

### 玩家更新摘要（forge 版 1.0.6，2026-08-12）
- 模组现可运行于 **MinecraftForge 26.1.2**（Java 25），1.0.6 全部功能与 NeoForge 多平台版本一致。
- **修复物品显示为紫黑棋盘格**：箱子 / 钥匙等模组物品补齐模型定义，不再出现"没有模型"的紫黑贴图。
- **修复开箱屏箱子"像素贴图化"**：箱子渲染改为高清 3D（PIP）路径，放大查看不再模糊、有立体感。
- 本版本随带的玩法功能：教程文档自动下载与更新、动态箱子 JSON（`config/csbox/*.json`）、开箱排行榜、按磨损值扣耐久、JSON 加载错误红色提示等。
- **安装**：将 `csgobox-forge-26.1.2-1.0.6.jar` 放入 `mods/` 文件夹，需要 MinecraftForge 26.1.2（Java 25）。
- **本版分发 jar 已含同步并入的新增玩法**（批量开箱恢复、终端机、武库拆解台 / 武库点数、Blur 软兼容、`/csbox nbt hand`），玩家向更新日志见 `docs/archive/PLAYER-CHANGELOG-FORGE-1.0.6.md`。

### 上线前补充：TACZ 检视视口 / v1_21_0 平台 / 审美测试脚本
### 新增
- **TACZ 检视视口（v1_21_1 / forge_1_20_1 平台，可选集成）**：开箱检视屏（CsLookItemScreen）抽中 TACZ（永恒枪械工坊：零）枪械时，中央展示区默认走自家可拖拽 3D 渲染路径（`AnimRenderOps.renderItem3D` → `renderGunModel3D`）；点击底部工具栏"手套"按钮（index 1）按需进入 TACZ 第一人称检视视口并播放检视动画/官方检视音效（已激活时再次点击重播，关闭屏幕自动退出）。"检视武器"按钮（index 0）为默认选中项：打开界面即处于自家拖拽预览并默认高亮，点击可切回/退出 TACZ 视口。不再默认自动进入 TACZ 固定视角视口，避免与拖拽预览冲突。TACZ 为 compileOnly 软依赖：未安装 TACZ、或抽出物品不是 TACZ 枪械时保持原 2D/普通 3D 展示、手套点击无响应；构建前需运行 `scripts/download-tacz.sh`（v1_21_1）或 `scripts/download-tacz-1201.sh`（forge_1_20_1）下载 TACZ jar（不入库，CI 自动下载）。
- **审美测试脚本 `clean` 子命令**（`scripts/test_animation_aesthetics.py`）。一键清理测试产物：默认只删 `shots/*.png` 保留 `report.md`，`--report` 连同报告一起删；`--dry-run` 预览不删、`--yes` 免确认；目录不存在或无匹配文件幂等返回 0，单文件删除失败汇总返回 1。删除前打印清单 + 确认提示防误删。
- **v1_21_0 平台模块（第 10 个平台，MC 1.21.0 / NeoForge 21.0.167 稳定版）。** NeoForge 稳定线矩阵补全：1.21.0 是 1.21.1 的直接前身（补丁级 API 差异），从 `v1_21_1/` 完整镜像并包名重命名（42 java 文件零适配），`settings.gradle` 的 `versionModules` 与 `gradle.properties` 新增 10 个 `*_21_0` 变量，CI 矩阵新增 1.21.0 (Java 21) 行。`compileJava -Pactive_versions=1.21.0` 验证 BUILD SUCCESSFUL。

### 批次一：26.2 平台扩展 + 教程系统
### 新增

#### 多平台 / 26.2 beta 支持
- **v26_2 平台模块(第三个版本模块)。** 通过 `settings.gradle` 动态 include(`active_versions=26.2` 时启用),从 `v26_1_2/` 完整复制并包名重命名(`v26_1_2 → v26_2`,`Platform26 → Platform26V2`,独立 `IPlatform` 实现 `mcVersion()` 返回 `"26.2"`)。资源文件 `META-INF/neoforge.mods.toml`、`pack.mcmeta`、`assets/csgobox/items/*.json`、`data/csgobox/recipe/*.json`、`data/csgobox/advancement/*.json` 一并迁移。Gradle `settings.gradle` 与 `gradle.properties` 新增 8 个 `*_26_2` 变量。
- **26.2 decoupled API 破坏性变更适配** (`commit 4c9a004`,38 → 0 compile error)。`PictureInPictureRenderer` 构造器不再接收 `MultiBufferSource`(新签名为 `renderToTexture(state, poseStack, SubmitNodeCollector)`,`featureRenderDispatcher.renderAllFeatures()` 由父类负责触发);`Minecraft.setScreen(Screen)` → `Minecraft.setScreenAndShow(Screen)`;advancement `CriterionTrigger` 从抽象类改为 interface,`SimpleCriterionTrigger.trigger` 改为 protected(`Predicate<TriggerInstance>` 强制类型转换);`GameRenderer.getLighting()` → `lighting()`;`Options.hideGui` 字段整体移除(运行时回归阶段用户确认 HUD-overlay 降级可接受)。
- **`v26_2/gui/pip/Icon3DRenderer.java` 完全重写** (106 → 99 LOC)。3D 旋转保留:`scale(1,-1,-1)` + `Axis.{XP,YP,ZP}.rotationDegrees` 驱动 `rotXDeg/rotYDeg/rotZDeg`。运行时回归验证 `CsboxScreen` 与 `CsLookItemScreen` 的鼠标拖拽 3D 旋转均工作正常。
- **`common/` 业务代码共享层**。首批 A 类文件(无 MC 依赖)迁移:`common/utils/ColorTools.java` + `common/utils/OverlayColor.java`,git 识别为 rename(`v1_21_1 → common`),8 个 caller 的 import 同步更新。后续阶段 1 完整 B 类迁移(见 `multiloader-execution-spec.md`)将 `BoxDefinition / BoxRegistry / GradeGroup / CsboxConfig` 等业务核心统一到 `common/`,本版本暂保留 3 平台各一份。
- **真实 NeoForge 26.2 版本号 pin** 到 `gradle.properties`:`neo_version_26_2=26.2.0.7-beta`(26.2 当前最新,跳过 0.4/0.5)、`neogradle_version_26_2=7.1.38`(与 v26_1_2 同)、`neoform_release=26.2-1`、`loader_version_range_26_2=[11,)`、`pack_format_26_2=81`(按 Mojang 惯例 +1 每小版本)。
- **三模块 build 矩阵**。`./gradlew :v1_21_1:compileJava` + `:v26_1_2:compileJava` + `:v26_2:compileJava` 全部 BUILD SUCCESSFUL;`:v26_2:jar` 产出 `csgobox-26.2-1.0.6.jar`(pack_format=81)。
- **`.planning/` 规划制品**。`multiloader-refactor-plan.md`、`multiloader-execution-spec.md`、`phase0-audit.md`、`csbox-gui-26.1.2-fix-guide.md`、`runtime-verification-checklist.md` 等 5 篇主题文档 + `PROJECT.md / REQUIREMENTS.md / ROADMAP.md / STATE.md` 状态卡 + `intel/` 子目录 19 个 classifications + 3 张 synthesis(`SYNTHESIS/context/constraints`),由 `/gsd-ingest-docs` 自动 ingest 后保留。

#### 教程系统(教程 JSON 自动下载 + 版本管理 + 跨平台回收站)
- **网络下载教程文档**。教程 markdown 改为从网络拉取,不再硬编码在 JAR 里。新增 `box/TutorialSources.java`(读取 `config/csbox/_tutorial_sources.json` 源列表,默认指向 `https://gitee.com/hou-xiangling/CS2-Box/raw/main/docs/tutorials/`,玩家可手动创建该 JSON 加镜像 / 调超时)+ `box/TutorialFetcher.java`(Java 11+ `HttpClient`,`HttpClient.Redirect.ALWAYS` 自动跟随 302,5s 连接 / 8s 单请求超时,异常全部 catch 不冒泡)。`BoxJsonLoader.loadAll()` 在创建 `config/csbox/` 后调用 `BoxDefaults.writeTutorialIfMissing()`。
- **教程文档自带版本号**。文件名嵌入 mod 版本,例如 `_tutorial_v1.0.6.md` / `_tutorial_v1.0.6_zh_cn.md`,源仓库路径 `gitee.com/hou-xiangling/CS2-Box/docs/tutorials/` 已上传对应文件。下次 mod 升级时,玩家机器上的 `_tutorial_v1.0.6*.md` 会被自动清理并下载新版。
- **跨平台回收站 + 安全过滤**。`BoxDefaults.moveStaleTutorials()` 三重安全:(1) 优先调用 `java.awt.Desktop.moveToTrash()` 走系统原生回收站(Windows Recycle Bin / macOS Finder Trash / Linux XDG Trash);(2) 无 GUI(headless server)或 `java.desktop` 缺失时降级到 `config/csbox/.trash/` 子文件夹,文件名冲突自动加毫秒时间戳前缀;(3) 严格正则白名单 `^_tutorial_v.*\.md$`,绝不触碰 `notes.md` 等用户文件、`_tutorial_sources.json` 配置、旧版无版本号 `_tutorial.md` 等。跨分区移动自动 `Files.move` → `Files.copy + Files.delete` 降级。
- **离线安全**。整个 `writeTutorialIfMissing` 体被 `try { ... } catch (Exception e)` 包裹,任何意外(网络异常、HttpClient 构造失败、磁盘写入失败)只记 WARN 日志,游戏正常启动运行。
- **教程文档内容**(中英双版本,源仓库 `docs/tutorials/`)。涵盖字段说明(顶层字段 / entity / 物品对象 / 等级 / 钥匙 / 校验规则 / 故障排查)、JSON 示例(自定义名 / 附魔 / 玩家头颅)、锻造台 `csgo_key3` 唯一获取路径说明。

#### JSON 加载错误玩家可见纠错
- **`box/LoadError.java`** 记录单条 JSON 加载失败:`Path file / String boxId / String reason / int line / int column / Throwable cause`,自带 `toChatMessage()` 返回红色 `Component`(行/列已知时显示 `"第 N 行第 M 列"`)。
- **`box/BoxJsonLoader.java` 错误收集**:`LAST_LOAD_ERRORS` 静态列表,`loadAll()` 开头清空,`loadFromFile()` 把所有异常分支(`JsonSyntaxException` / `Identifier.parse` 失败 / 空箱子跳过)收集为 `LoadError` 而非只写日志。Gson 2.13+ 不再提供 `JsonSyntaxException.getLocation()`,用正则 `at line (\d+) column (\d+)` 从错误消息里抓取行/列。新增公开 API `getLastLoadErrors() / hasLoadErrors()`。
- **`event/LoadErrorAnnouncer.java`** 在 `PlayerEvent.PlayerLoggedInEvent` 触发,根据 `ErrorChatAudience` 配置(`OP_ONLY` 默认 / `EVERYONE`)向玩家推送加载错误。v26.x 用 `sp.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)`,v1_21_1 用 `sp.hasPermissions(2)`。
- **`config/CsboxConfig.java` 新增** `ErrorChatAudience` 枚举 + `jsonErrorAudienceValue`(`defineEnum` 落到 `CONFIG_SPEC`,玩家可在 `config/csgobox.toml` 改)。
- **`command/CsboxCommand.java` 新增** `/csbox errors` 子命令,OP 权限,显示当前所有加载错误(无错误时显示绿色 "当前无箱子加载错误")。

### 决定
- **B 类 6 文件不迁 `common/`(显式选择)。** `BoxDefinition / BoxRegistry / GradeGroup / CsboxConfig / CsboxPlayerData / EntityChineseMap` 全部 `import net.minecraft.*` 或 `import net.neoforged.*`,违反 `.planning/intel/constraints.md` CONSTRAINT-001。它们保留在每个平台模块的副本中(共 3 份)。若未来要做 B 类重构,需要新增平台抽象接口(`IIdentifier / IItemStack / IComponent / IModConfig`)或在 common 中允许数据包装类携带 MC 引用,工作量为 6-10 小时。
- **教程分发仓库选择 Gitee(用户私有仓库)而非 GitHub**。原因:国内访问速度 + 用户主仓库路径 `gitee.com/hou-xiangling/CS2-Box`。教程 markdown 文件单独存放于 `docs/tutorials/` 子目录,与 mod 源码解耦。玩家可在 `config/csbox/_tutorial_sources.json` 里加 GitHub / 自建 CDN 作为镜像。
- **回收站优先 OS 原生**(`Desktop.moveToTrash()`)。原因:玩家可在熟悉的 OS UI(Finder Trash / Windows Recycle Bin / Linux 文件管理器)恢复,跨平台 API 自 Java 9 起稳定;headless server 与极简 JVM 自然降级到 `.trash/` 文件夹。
- **教程文件名带版本号**(例 `_tutorial_v1.0.6.md`)。原因:教程内容可能随版本更新而调整(mod 字段、命令、配方可能变更),带版本号保证玩家读到的文档与 mod 行为匹配;升级时旧版本自动移到回收站。

### 修复
- **`TutorialFetcher` HttpClient 默认不跟随 302 重定向。** Gitee raw URL 返回 HTTP 302(走 ADAS 网关),Java HttpClient 默认行为是失败。修复:构造时显式 `.followRedirects(HttpClient.Redirect.ALWAYS)`。
- **`BoxJsonLoader` 把教程源文件当箱子加载。** `tutorial_sources.json` 文件名不以 `_` 开头时会被 loader 当箱子解析并报 "All items failed to parse"。修复:文件名前加 `_` 前缀(`_tutorial_sources.json`),自动被 loader 跳过(`Files.newDirectoryStream` 跳过 `_` 开头文件)。
- **教程源配置 JSON 自动写入 config/csbox/ 产生冗余 clutter。** 第一版会在首次启动自动写 `_tutorial_sources.json`,玩家认为是无用文件。修复:改为"只在玩家手动创建时读取,默认情况下不写盘",99% 玩家看到干净 `config/csbox/`。
- **删除老 `_tutorial.md` 等旧版无版本号文件。** Gitee 仓库旧版文件已删除;`/tmp/cs2-tutorials-v2` worktree 用 `git mv` 重命名为带版本号文件名,提交 `e29200f` 推送到 gitee。

### 移除
- **教程硬编码常量。** `BoxDefaults.TUTORIAL_CONTENT_EN` / `TUTORIAL_CONTENT_ZH`(原约 200 行 Java 嵌入 markdown)整段删除,改为运行时从 Gitee 拉取。
- **HUD-overlay 隐 GUI 功能在 26.2 不可用**(NeoForge 26.2 移除 `Options.hideGui` 字段)。开箱时 hotbar/血条仍可见,用户确认接受此降级,延后到 26.2 stable + 出现等价 API 时再补。
- **测试用 JSON 文件清理。** `runs/client/config/csbox/test_*.json`(LoadError 功能验证时临时写入的)从 3 平台 `runs/` 全部删除。

### 更改
- **配置可见性默认值**:`jsonErrorAudience` 默认 `OP_ONLY`(非 OP 玩家登录时收不到加载错误推送)。OP 自身执行 `/csbox errors` 不受此配置影响(命令本身已 OP-only)。
- **配置文件命名**:`config/csgobox.toml`(1.0.5 后续调整后保持此名)。所有玩家配置文件路径不变。
- **PIP 3D 旋转在 26.2 的实现**:`v26_2/gui/pip/Icon3DRenderer.java` 因 `PictureInPictureRenderer` API 变动完全重写,3D 鼠标拖拽行为与 v26_1_2 视觉一致。

### 备注
- **构建产物**:
  - `csgobox-1.21.1-1.0.6.jar`(MC 1.21.1 + NeoForge 21.1.115)
  - `csgobox-26.1.2-1.0.6.jar`(MC 26.1.2 + NeoForge 26.1.2.76)
  - `csgobox-26.2-1.0.6.jar`(MC 26.2 + NeoForge 26.2.0.7-beta,**注意 26.2 仍 beta,生产环境慎用**)
- **教程文档源**:`gitee.com/hou-xiangling/CS2-Box/docs/tutorials/`,公开仓库,无需认证。玩家想自托管可 fork 该仓库后改 `_tutorial_sources.json`。
- **SSH 密钥**(`~/.ssh/id_ed25519_gitee`,用户机器本地)用于教程维护者推送更新到 Gitee,与 mod 运行时下载无关(下载走 HTTPS 公开访问)。
- **运行时回归**:v1_21_1 / v26_1_2 / v26_2 三平台客户端均已验证箱子加载、开箱动画、PIP 3D 旋转、成就触发、`/csbox reload`、`/csbox errors`、教程下载/版本升级迁移/回收站恢复。

### 未完成
- 一旦 26.2 发布 stable release(去掉 `-beta` 后缀),需要重新刷 `neo_version_26_2` 并验证 `mc_version_range_26_2` 是否需要向前兼容 beta。
- 阶段 1 完整 B 类迁移:common 业务代码(B 类文件保留平台层重复)、P1-1 容器化布局、P1-3 per-item 视觉基线、P2-2 三档设计 token(均显式延期)。
- 教程系统可考虑增量:`/csbox tutorial refresh` 命令手动刷新;`.trash/` 自动清理(保留最近 N 份或 N 天内);启动时打印回收站内容提示。

### 批次二：动态 box item
### 新增
- **动态 box item 注册**（方案 A 实施）。`FMLCommonSetupEvent.enqueueWork` 阶段扫描 `config/csbox/*.json`，对每个 `<filename>.json` 自动注册一个 item ID `csgobox:<filename>`（`ItemCsgoBox` 子类，`getDefaultInstance` 预置 `box_id` = 自身 id）。效果：原版 vanilla `/give @p csgobox:weapon_supply_box 5` 直接生效，**无需 components 语法**。3 平台镜像。
  - 已存在的 item id 跳过（避免与基础 `csgobox:csgo_box` 冲突）
  - `_tutorial*.json` / `_tutorial_sources.json` 等 `_` 前缀文件跳过（loader 惯例）
  - 文件名不是合法 ResourceLocation path 时 log warn 后跳过
  - 服务端日志：`[csgo-dynamic-items] registered N dynamic box item(s) from config/csbox/ (M skipped as already registered)`
- **Known limitation：模型文件缺失**。动态 item 没有对应的 `assets/csgobox/models/item/<name>.json`，**功能完全正常**（开箱、RNG、`/give` 全部走通），仅在背包栏的图标显示紫黑缺纹理。临时解法：玩家手动在 assets 里添加同名模型文件；根治解法留待后续支持 IClientItemExtensions 覆盖（已在 JavaDoc 中标注 TODO）。
- v26.x 适配：26.x 的 `EventBusSubscriber` 注解已移除 `bus` 参数（默认走 MOD 总线），`@EventBusSubscriber(modid = MODID, bus = ..., value = Dist.CLIENT)` 改为 `@EventBusSubscriber(modid = MODID, value = Dist.CLIENT)`。

### 更改
- **批量开箱推迟至 1.0.7**：入口（shift+右键）与服务端 `PacketCsgoBulkProgress.handleServer` 整体屏蔽，shift+右键恢复原单开行为；功能代码完整保留（10 平台镜像），1.0.7 解除屏蔽即用。详见下文 `[1.0.7]` 节。

### 新增（开箱排行榜 / scoreboard）
- **`/csbox scoreboard` 子命令（OP 权限）**。完全复用原版 `/scoreboard objectives` 系统，模仿死亡榜的玩法机制。3 平台镜像（`v1_21_1` / `v26_1_2` / `v26_2`）。
  - `/csbox scoreboard` — 显示当前 objective 状态（已开启 / 未开启 + 显示位置）
  - `/csbox scoreboard on` — 添加 objective `csbox_opened`（criteria `DUMMY`，显示名 `CS2 Boxes Opened` / `CS2 开箱数`），默认 `setdisplay list`，并把当前所有在线玩家的开箱数（`csgobox:opened_boxes` 自定义统计）同步进 objective
  - `/csbox scoreboard off` — 移除 objective
  - `/csbox scoreboard list|sidebar|belowName` — 切换显示位置（与原版死亡榜的 setdisplay 槽位一致）
- **数据源**：`1.0.5` 已注册的 `Stats.CUSTOM.csgobox.opened_boxes` 统计。开箱时 `sp.awardStat(OPENED_BOXES_STAT, K)` 累加，玩家每次开箱后 `CsboxCommand.syncOpenedBoxesToScoreboard` 把当前 stat 值写入 scoreboard 的对应 Score（DUMMY 准则手动同步）。
- **范围外（明确未做）**：不自动重置排行榜（兼容原版 `/scoreboard players reset * csbox_opened`）；不自动 `setdisplay`（避免与其他 mod 撞 sidebar，玩家/OP 用 `/csbox scoreboard on` 后手动调 setdisplay 子命令切换）；不重写原版 scoreboard API（直接调用 `MinecraftServer.getScoreboard()`）。
- **新增 11 个 i18n key**（中英双版本）：`commands.csgobox.help.line.scoreboard` + `commands.csgobox.scoreboard.{objective_display_name,status_off,status_on,already_on,on_success,off_not_found,off_success,display_not_set,display_changed}`。

### 范围外（明确未做）
- 26.2 的 `Options.hideGui` 已知缺失（沿用 v1.0.6 现状，HUD 降级可接受）。
- `OPEN_BLOCKED_UNTIL_TICK` map 清理（`.planning/codebase/CONCERNS.md:58` deferred 项，本 PR 不修）。
- 通用 v1_21_1 / v26_1_2 / v26_2 的代码生成/模板抽取（保持镜像风格）。

### 备注
- 3 平台独立编译通过（`./gradlew :v1_21_1:compileJava` / `:v26_1_2:compileJava` / `:v26_2:compileJava` 各自 BUILD SUCCESSFUL）。无法在同一次 Gradle 启动中多版本并行（NeoGradle userdev IDEA 扩展冲突，是项目历史限制）。

### 修复（动态 box item + 启动崩溃）
- **`v1_21_1` / `v26_1_2` 启动崩溃（`Registry is already frozen`）**。原 `registerDynamicBoxItems(FMLCommonSetupEvent event)` 走 `enqueueWork`，而 1.21.1 / 26.1.2 的 enqueueWork 时机晚于 item registry freeze，导致 `new ItemCsgoBox()` 构造时 `MappedRegistry.createIntrusiveHolder` 抛 `IllegalStateException`，integrated server 进不去 world。**修复**：把 `registerDynamicBoxItems` 改签名接收 `RegisterEvent`，内部用 `event.register(Registries.ITEM, itemId, () -> new ItemCsgoBox(...))` deferred supplier —— Item 实例在 registry finalize 阶段构造，时机早于 freeze。`v26_2` 早先已采用此写法（`RegisterEvent` 路线），本次把 v1.21.1 / v26.1.2 镜像对齐。3 平台都加了 `if (!event.getRegistryKey().equals(Registries.ITEM))` 守卫（因为 listener 注册时未做 key 过滤）。
- **`v26_2` `Components not bound yet` warning**。原 `BoxJsonLoader.loadAll()` 在 `FMLCommonSetupEvent.enqueueWork` 中调 `BoxItemCodec.parseItem` → `new ItemStack(item, count)`，但此时 Item 的 `bindComponents` 还没跑（datapack reload 之后才跑），`Item.builtInRegistryHolder().components()` 抛 NPE 被 swallow，导致 `weapon_supply_box` 整箱解析失败。**修复**：把 `loadAll()` 从 `FMLCommonSetupEvent` 移到 `ServerStartingEvent`，此时 registry 已 freeze 且所有 `bindComponents` 都已运行。3 平台同步改。
- **SLF4J 日志补完**：`v1_21_1` 的 `BoxItemCodec.parseItem` 之前用 `LOGGER.warn("...{}", elem, e.getMessage())`（format 只有一个 `{}`），SLF4J 实际丢弃第二个 `e.getMessage()` 参数，operator 看不到真因。改为 `LOGGER.warn("...{}", elem, e)` Throwable variant。`v26_1_2` / `v26_2` 早先已修。
- **运行时回归**：3 平台 `runClient` 全部 BUILD SUCCESSFUL + integrated server 正常进 world + 玩家加入/退出 + 成就触发 + box JSON 加载（`weapon_supply_box.json` → `Loaded box from JSON ... Scanned 1 JSON file(s); loaded 1, skipped 0 ... CS2 Box server started with 1 box definitions`）+ 0 个 `Registry is already frozen` / `Components not bound yet` 错误。

### 批次三：9 平台矩阵 + GUI 设计系统
### 新增
- **9 平台版本矩阵**：`settings.gradle` + `gradle.properties` 扩展到 `v1_21_3/4/5/8/10/11`，全部 9 模块 clean compileJava 验证通过。
- **`/csbox tutorial refresh`** 子命令：强制重下当前版本教程（覆盖已存在），`BoxDefaults.refreshTutorials` 与启动路径共用 TutorialSources/TutorialFetcher。
- **教程系统收敛到 common**：9 平台 `BoxDefaults.java` 副本整体删除，`refreshTutorials` 上移 `common/box/BoxDefaults.java`（B 类迁移 #1/6 收尾）。
- **旧版本教程直接删除**：取代 OS 回收站 + `.trash/` 两级回收机制（含 `canUseOsTrash` / `moveToOsTrash` / `moveToFallbackTrash` / `pruneFallbackTrash` / `tryMoveOrCopy` / `uniqueFallbackPath` 全部移除）。`deleteStaleTutorials` 按 `^_tutorial_v.*\.md$` 白名单直接 `Files.delete`，单文件失败仅 warn 不中断。
- **26.2 HUD 隐藏恢复**：`HudVisibility` 工具类（`Minecraft.gui.hud.toggle()/isHidden()` set 语义包装），开箱动画屏自动隐藏 hotbar/血条，消除 1.0.6 遗留降级。
- **三档设计 token**（P2-2）：`common/utils/OverlayColor` 扩展 surface/panel/divider/panelHover/panelPressed/panelDisabled；`ButtonPalette.DISABLED`。
- **容器化布局**（P1-1）：`common/utils/GuiRegion` 命名区域（title/preview/list/actions/actionPair），CsboxScreen 落地（批量开箱屏随 1.0.7 一起落地）。
- **per-item 视觉基线**（P1-3）：`IconListTools.renderGuiItem` 用 `ItemModelResolver` + `getModelBoundingBox()` 测量模型范围并居中（26.x + 1.21.8/10/11）。
- **GitHub Actions matrix**（`.github/workflows/build.yml`）：9 版本顺序构建 + common 测试 + jar 产物上传。
- **`docs/RELEASE.md`**：发布流程、质量门（含增量缓存假象警告）。
- **`EntityChineseMap` 迁 common**：String key 纯数据版，9 平台副本删除（B 类迁移 #1/6）。

### 修复
- **`OPEN_BLOCKED_UNTIL_TICK` 并发安全**：HashMap → ConcurrentHashMap + `tickOpenBlockMap` 每 100 tick 清理（9 平台）。
- **v1_21_11 从未真正编译通过**（clean 编译 80 错误）：1.21.11 的 GuiGraphics 已是 decoupled API（Matrix3x2fStack/RenderPipeline/无 RenderSystem），以 v26_1_2 为蓝本完整适配。
- **动态 box item 紫黑纹理**：`DataComponents.ITEM_MODEL` 复用 `csgobox:csgo_box` 模型（8 平台）；1.21.5+ 补 `items/*.json` 定义（这些版本此前静态 item 模型也损坏）。
- **GRADE_COLORS 第 3-5 档同色**：按 CS:GO 官方 quality 色系修正（industrial 0xFF5E98D9 / consumer 0xFFB0C3D9）。
- **记分板彻底原版化**：移除 `/csbox scoreboard` 子命令（on/off/list/sidebar/belowName/status）与全部配套代码（`scoreboardStatus/On/Off/SetDisplay/currentDisplaySlotName/syncOpenedBoxesToScoreboard` + 11 个 i18n key）。记分板改由玩家用原版指令管理：`/scoreboard objectives add <名> minecraft:custom:csgobox:opened_box`（自定义统计 `csgobox:opened_box` 已注册，原版自动实时读取 stat 值，不再需要模组手动写分）；旧存档的 `csbox_opened`（DUMMY）objective 需先 `remove` 再按新方式重建。

### 备注
- 26.2 仍为 beta（最新 26.2.0.40-beta），保持 26.2.0.7-beta 不升级。
- B 类迁移剩余 5 文件（BoxDefinition/GradeGroup/CsboxConfig/CsboxPlayerData/BoxRegistry）依赖 ItemStack/ModConfigSpec/Component/StreamCodec，common 编译环境无 MC classpath，需平台抽象接口（IItemStack/IComponent/IModConfig），ROADMAP 1.1B 判定 6-10h 工程，保留平台层。
- 1.21.1~1.21.5 无 ItemModelResolver API，IconListTools 保持原锚定绘制。

### 批次四：磨损扣耐久

### 新增
- **按磨损值损耗耐久**（`damageItemByWear` 配置，`[advanced]`，默认开启）：抽出的物品若有耐久属性，按 CS:GO 磨损值百分比扣耐久（`round(磨损值 × 最大耐久)`，钳制 `[0, max-1]`，永不碎裂）。磨损值由服务端权威生成（开箱动画路径）；查看界面有耐久物品显示实际扣损率，无耐久物品维持随机磨损率展示。10 平台全部 clean compileJava 通过。

## [2.0.0] - 历史计划快照（原 1.0.7 计划）

> 以下计划已全部实现，实现记录见上方 [2.0.0-beta]；本节保留为历史计划快照。

> 批量开箱原计划随 1.0.6 发布，现推迟至本版本。功能代码已在 1.0.6 开发完成并经 10 平台镜像，1.0.6 发布时入口（shift+右键）与服务端处理（`PacketCsgoBulkProgress.handleServer`）已整体屏蔽，shift+右键恢复原单开行为；本版本解除屏蔽后直接可用。

### 新增（武库点数）
- **武库点数物品 `csgobox:armory_point`**：绿色十字徽章图标（16×16，无色区域透明）；作为可配置物品出现在动态箱子 JSON 掉落体系中（管理员在 `config/csbox/*.json` 的 grades 权重表添加即掉落）；creative tab 展示。
- **兑换配方**：3×3 全填 64 武库点数 → 1 铁钥匙（`csgo_key0`，`armory_point_exchange.json`），武库点数成为钥匙经济的中转货币。
- **x10 平台注册**：`v1_21_0..v26_2` 全部注册（legacy `ITEMS.register` / 1.21.3+ `setId` / new `registerItem` 三形态定点合入，`scripts/port-armory-point.py` 幂等脚本）；`v26_1_2 PlatformSmokeTest` 新增 `ITEM_ARMORY_POINT` 反射断言。

### 新增（批量开箱）
- **批量开箱触发**：`ClickEvent.onRightClick` 检测 `mc.options.keyShift.isDown()`，shift 状态开 `CsboxBulkOverviewScreen` 总览屏，否则走原 `CsboxScreen` 单开流程（无 regression）。10 平台镜像。
- **总览屏 `CsboxBulkOverviewScreen`**：实时计算 `min(背包内同名箱数, 钥匙数)`，按稀有度配色（蓝/绿/红）显示「箱子数 / 钥匙数 / 本次可开」+ 「开启」+ 「返回」按钮。开启按钮在 K=0 时禁用。
- **2D 底部上升流水式面板 `CsboxBulkResultScreen`**：底部上升的 CS:GO 风格 ticker feed，每 4 tick 推入一条新中奖物品（图标 + 稀有度颜色 + 名称 + 数量 + 序号），淡入 10% / 稳定 70% / 淡出 20%；最多同时显示 8 条；全部出完且最后一条过 100 tick lifetime 后显示「收集」按钮；「全部显示」视图按物品合并展示 2D 网格。
- **新增数据包**（10 平台各 1 份）：
  - `PacketCsgoBulkProgress(requestId)`（C→S）：批量开箱请求。StreamCodec 仅 `long`。
  - `PacketBoxBulkResult(requestId, items, grades)`（S→C）：boxes 2..K 的简洁结果（无动画数据）。max 1024 条/包。
- **服务端异步预计算管线**：
  - `CsgoBox.BULK_COMPUTE_POOL`：2 个 daemon 线程的 `ExecutorService`（`csgobox-bulk-compute-N`）。
  - `BulkBoxContext`（record）快照 `weights` + `gradeMap` 供后台线程只读消费。
  - `BulkOpenResult`（record）单次结果。Box 1 含完整 50 项动画 + serverSeed；其余仅 `(item, grade)`。
  - `PacketCsgoBulkProgress.handleServer` 主线程：校验 / 快照 / 预消耗 K 箱 + K 钥匙（沿用 `tryConsumeKeys(player, box, count)` 新签名）/ `CompletableFuture.supplyAsync` 提交后台 → 完成后 `sp.level().getServer().execute(...)` 切回主线程收尾。
  - 主线程收尾：发 `PacketBoxOpenResult`（box1 全量 50 项动画）+ 发 `PacketBoxBulkResult`（boxes 2..K）+ `inventory.add` 循环（vanilla 自动 merge 同类 stack，满则 `sp.drop` 兜底）+ `awardStat(OPENED_BOXES_STAT, K)` + `OpenedBoxTrigger.trigger() × K`。
- **服务端辅助 API 抽取**（10 平台镜像）：
  - `PacketCsgoProgress.tryConsumeKeys(player, box, count)`：原 `tryConsumeKeys(player, box)` 抽出为支持 `count` 参数（单开调用 `count=1`）。
  - `PacketCsgoProgress.tryConsumeBoxes(player, box, count)`：新增，遍历玩家全背包消耗 N 个同名箱（含主手）。
  - `PacketCsgoProgress.isOpenBlockedStatic / blockFurtherOpensStatic`：原 `private` 提升为 package-private 静态方法供 bulk handler 复用。
- **客户端 `CsboxProgressScreen` 路由**：主动画播完分支检测 `PacketBoxBulkResult.consumeMatching(requestId)`；命中 → 开 `CsboxBulkResultScreen(全部 items + grades)`；未命中（单开路径）→ 沿用原 `CsLookItemScreen` 行为。完全向后兼容。
- **`bulkOpenCount` 配置**（`[advanced]`，0=无上限，默认 0）：服务端权威截断，客户端总览屏镜像 clamp。
- **ConfirmationScreen 二次确认**：总览屏「全部开启」先跳确认屏（展示消耗量），确认后才发 `PacketCsgoBulkProgress`。
- **新增 9 个 i18n key**（中英双版本）：`gui.csgobox.bulk.{title,box_name,box_count,key_count,key_count_no_key,openable_count,cannot_open,confirm,collect,waterfall_empty}`。

### 备注
- `BULK_COMPUTE_POOL` 硬编码 2 daemon 线程（hot path 上 99% 玩家 1 个 bulk 请求，2 线程足够 2 个并发操作员）。
- 性能：576 个箱子（36 主背包 × 16 stack 上限）单次异步预计 ~300ms 后台（不卡主线程），主线程收尾发 2 个包 + `inventory.add` × K（vanilla `SimpleContainer.add` 自动合并同类 stack 至 `Math.min(maxStack, count+addCount)`，满后 `sp.drop` 走 vanilla `ItemEntity` 自然 merge）。
- 风险：玩家在 async 计算中退出 / 死亡 → 主线程收尾时检查 `sp.isRemoved() || !sp.isAlive()` 直接丢弃结果；cooldown `OPEN_BLOCKED_UNTIL_TICK`（10 tick）防双发。

## [1.0.5] - 2026-06-29

### 新增
- **成就系统（`全新的开始`）。** 在原版进度面板中加入 `CS2 Box` 标签页，第一个成就「全新的开始」(`A Fresh Start`) 在玩家首次主动开启任意 CS:GO 箱子时解锁，与原版成就一致：弹出 toast，聊天栏显示 `wikkd has completed the advancement [CS2 Box] 全新的开始`，不发放任何奖励。Mob 掉落的箱子不算"开箱"，需玩家右键主动开启。数据通过 Minecraft 原生 `CriteriaTriggers` 持久化，无需新增 Capability，存档迁移无影响。后续若扩展更多成就，沿用 `csgobox:advancement/root.json` 节点下追加 JSON 即可。
- **隐藏紫色挑战「导购」(`Shopkeeper`)。** 玩家累计主动开启 200 个 CS:GO 箱子时解锁；图标为绿宝石，框色为紫色（`frame: "challenge"`），满足条件前在进度面板中不显示该节点（`hidden: true`）。数据走 Minecraft 原生统计系统 `csgobox:opened_boxes`（`Stats.CUSTOM`），无需新增 Capability，`TriggerInstance` 新增 `count` 字段实现"任意 vs 阈值"二合一（`csgobox:opened_box` 同一个 trigger 类同时驱动两个成就）。奖励与原版成就一致 —— 无。
- **配置开关 `enableAchievements`（默认 `true`）。** 在 `config/csgobox-common.toml` 的 `[advanced]` 段新增 `enableAchievements: boolean = true`，玩家可手动关闭整个成就系统。关闭期间 `csgobox:opened_boxes` 统计仍累加（保留进度），`OpenedBoxTrigger.trigger` 跳过调用；重新开启后，后续开箱即恢复触发，统计进度不丢。

### 修复
- **`CsboxConfig` 字段初始化修复。** 早先 v1.0.5 (commit 862ab1f) 中的 `CsboxConfig` 类采用 `init()` 延迟填充模式，但 `init()` 整个代码库中从未被调用，导致所有配置驱动的字段在运行时读取为 0/false/null：生物 CS:GO box 掉落、调试日志、默认 box 自动加载、物品名称预览、音效（打开/tick/揭晓）全部失效；`switch (CONFIG.animationSpeed)` 在首次动画 tick 抛出 `NullPointerException`，任何玩家开箱即崩溃。按 `AGENTS.md` 第 21 行约定，将 `.get()` 内联到构造器中，删除死代码 `init()`。该问题在 `.planning/v1.0.5-REVIEW.md` 中被记录为 CR-001/CR-002/CR-003。

### 移除
- **完全移除 Cloth Config 依赖。** 模组不再依赖 `me.shedaniel.cloth:cloth-config-neoforge`。配置现通过 NeoForge 原生 `ModConfigSpec` API 持久化，存储为 `config/csgobox-common.toml`。

### 新增
- **`csgobox:csgo_key3` 的锻造台升级路径。** 玩家在锻造台中使用 `minecraft:netherite_upgrade_smithing_template` 和一个下界合金锭，将钻石钥匙 (`csgobox:csgo_key2`) 升级为下界合金钥匙。
  - 配方文件：`data/csgobox/recipe/csgo_key3_smithing.json`
  - **v1.0.5 修正**：此配方现为下界合金钥匙的唯一获取方式。原工作台 3x 下界合金锭合成配方（`data/csgobox/recipe/csgo_key3.json`）已移除。

### 更改
- 配置文件路径从 `config/csgobox.toml` 迁移至 `config/csgobox-common.toml`。现有玩家需手动删除旧文件以避免混淆，数值不会自动迁移。
- **v1.0.5 后续**：配置文件路径从 `config/csgobox-common.toml` 改回 `config/csgobox.toml`，与 1.0.4 之前的命名一致。现有玩家需手动将旧文件重命名（或删除以重置为默认值），数值不会自动迁移。
- 扁平化 `CONFIG` 字段访问。Java 调用方现使用 `CONFIG.fieldName` 而非 `CONFIG.section.fieldName`。TOML 端仍按 `[general]`、`[advanced]`、`[sound]`、`[animation]` 分组。

### 备注
- 构建产物为 `csgobox-1.0.5.jar`。
- 字段语义和默认值较 v1.0.4 无变化。
- 实际 tag `v1.0.5` 指向当前 commit。原 `release: v1.0.5` 提交 (862ab1f) 由于缺少 `CsboxConfig.java` 无法从 tag 干净编译，未被打 tag。

## [1.0.4] - 2026-06-19

### 新增
- 默认生成的箱子 JSON 现包含英文 `_tutorial` 对象。文档涵盖文件名映射、钥匙、掉落率、随机权重、实体格式、等级列表、物品对象、`components`、旧版 `tag` 及推荐工作流程。
- 在 `PacketBoxOpenResult` 中添加服务端授权的动画物品数据，使客户端动画条与最终奖励使用同一服务端选中的结果。
- 为预览和开箱结果数据包添加请求 ID 匹配，防止过期客户端响应被错误屏幕消费。

### 修复
- 修复了集成服务器游戏中客户端 GUI 从错误线程打开的问题。箱子界面现仅为本地客户端玩家打开，并调度到客户端线程。
- 修复了 `RenderFontTool` 在屏幕字体临时为 null 时崩溃的问题，改用 `Minecraft.getInstance().font` 回退。
- 修复了服务端拒绝开箱请求（如短冷却、钥匙缺失、空箱或物品无效）时动画永远等待的问题。服务端现发送匹配的空白结果，客户端可正常退出。
- 修复了中奖物品位于动画条开头附近时动画速度行为异常的问题。现从动画窗口后期选取中奖索引，使动画开始快、接近奖励时减速。
- 修复了空箱警告文字被 3D 箱子模型遮挡的问题，改为在模型上方使用前景叠加层绘制警告。

### 更改
- 开箱冷却改为短效防双击保护，而非完整动画时长，因此用 ESC 取消动画不会阻塞下次手动测试。
- 在边界处复制可变 `ItemStack` 和集合数据，防止意外修改原始配置数据。
- `RandomItem` 对 null 和空输入进行了防御性处理，并使用 long 类型总权重以避免溢出。
- `CsboxProgressScreen` 现直接使用帧间渲染插值因子，而非将速度混入插值量。

### 备注
- 现有 JSON 文件不会被覆盖。`_tutorial` 对象仅在模组在空的 `config/csbox` 目录中自动生成新默认 JSON 时出现。
- 当前 Gradle 模组版本为 `1.0.4`，预期发布 jar 为 `csgobox-1.0.4.jar`。

## [1.0.2] - 2026-06-01

### 新增
- **NeoForge 1.21.1 移植** — 从 Forge 1.20.1（ChloePrime/CS2-Box）完整迁移至 NeoForge 21.1.115+
- **`/csbox` 命令系统** — 游戏内箱子管理命令：
  - `/csbox list` — 列出所有已注册箱子及等级概要
  - `/csbox info <box>` — 显示特定箱子的详细配置
  - `/csbox add <box> <grade> hand <count>` — 将手持物品添加到箱子的等级池
  - `/csbox give <box> [count] [player]` — 向玩家给予箱子物品
  - `/csbox reload` — 从 KubeJS 脚本重新加载箱子定义
  - 全面的 TAB 补全支持（箱子 ID 和等级 ID）
- **箱子 JSON 加载器（`BoxJsonLoader`）** — 运行时从 `config/csbox/*.json` 加载箱子配置，同时支持 `components`（DataComponent）和旧版 `tag`（NBT）物品格式
- **实体掉落率系统** — 通过 JSON 配置中的 `entity_drop_rates` 覆盖单个实体掉落率；抢夺附魔加成（每级 ×0.5，上限 100%）
- **KubeJS 集成** — 基于脚本的箱子创建 API：
  - `BoxBuilderJS` / `GradeBuilderJS` — 箱子与等级的流式构建器
  - `CsboxRegistryEventJS` — 注册自定义箱子的 KubeJS 事件
  - `DefaultBoxes.js` — 内置默认箱子定义
  - `KubeJsPlugin` — 兼容 KubeJS 2101.x 的插件入口点
- **箱子注册表 API** — `BoxDefinition`、`GradeGroup`、`BoxRegistry` — 不可变数据模型，采用安全运行时修改的"读-重建-替换"模式
- **`PacketBoxOpenResult`** — 专用服务端→客户端数据包，保证开箱后数据传递，解决 UI 渲染竞态条件
- **中文（zh_cn）翻译** — 完整的本地化，包括命令消息和界面字符串

### 修复
- **等级映射反转** — JSON 配置中的等级（grade5 = 最稀有，grade1 = 普通）在显示时被错误映射：AWP/下界合金装备显示为"grade 1"（蓝色），垃圾物品却显示为"grade 5"（金色）。已在 `ItemCsgoBox.getItemGroup()` 和 `RandomItem.randomItemsGrade()` 中修复。
- **客户端-服务端数据同步** — 解决了服务端数据可能在屏幕创建前到达导致 UI 渲染失败的问题。专用数据包确保显示前 100% 送达。
- **物品栈污染** — 配置中的 `ItemStack` 实例现于存储/修改前调用 `.copy()`，防止原始配置数据被破坏。
- **JSON 实体列表解析** — 纯实体 ID 数组（如 `["minecraft:zombie"]`）时崩溃。现同时支持交替的 `[id, rate]` 格式和纯 `[id]` 格式（回退至全局掉落率）。

### 更改
- **移除废弃类** — `CsgoBoxCraftMenu`、`CsgoBoxCraftScreen`、`RecModMenus`、`RecModScreens`、`ItemOpenBox`、`PacketUpdateMode`、`ItemNBT`
- **移除合成配方/模型** — `csgo_box_craft` 配方、模型和纹理已移除
- **更新依赖** — NeoForge 21.1.115、Cloth Config 15.0.130、KubeJS 2101.7.2-build.368、Rhino 2101.2.7-build.82
- **Gradle toolchain** — 需 JDK 21（通过 `org.gradle.java.home`）
- **StreamCodec** — 字段超过 6 个的类使用手动 `StreamCodec.of()` encode/decode（NeoForge 1.21.1 要求）

### 环境要求
- Minecraft 1.21.1
- NeoForge 21.1.115+
- Java 21

